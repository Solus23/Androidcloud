package com.example.data.repository

import com.example.core.DeviceTelemetryProvider
import com.example.core.KeystoreSecureStore
import com.example.core.PairingState
import com.example.core.SessionState
import com.example.core.TestPlanParser
import com.example.data.local.ApkEntity
import com.example.data.local.AuditEntity
import com.example.data.local.DiagnosticEntity
import com.example.data.local.NexusDao
import com.example.data.local.NexusSettings
import com.example.data.local.PreferencesRepository
import com.example.data.local.ReportEntity
import com.example.data.local.SessionEntity
import com.example.data.local.StepResultEntity
import com.example.data.remote.ApprovalDecisionRequest
import com.example.data.remote.CommandAckRequest
import com.example.data.remote.CommandResultRequest
import com.example.data.remote.DevicePairRequest
import com.example.data.remote.DeviceRegisterRequest
import com.example.data.remote.HeartbeatRequest
import com.example.data.remote.NexusRestClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.UUID

class NexusRepository(
    val dao: NexusDao,
    val prefs: PreferencesRepository,
    val secureStore: KeystoreSecureStore,
    val telemetryProvider: DeviceTelemetryProvider
) {
    val settings: Flow<NexusSettings> = prefs.settings
    val apks: Flow<List<ApkEntity>> = dao.observeApks()
    val sessions: Flow<List<SessionEntity>> = dao.observeSessions()
    val diagnostics: Flow<List<DiagnosticEntity>> = dao.observeDiagnostics()
    val reports: Flow<List<ReportEntity>> = dao.observeReports()
    val auditEvents: Flow<List<AuditEntity>> = dao.observeAuditEvents()

    fun observeStepResults(sessionId: String): Flow<List<StepResultEntity>> =
        dao.observeStepResults(sessionId)

    suspend fun logAudit(eventType: String, actor: String, summary: String, sessionId: String? = null) {
        dao.insertAudit(
            AuditEntity(
                eventType = eventType,
                actor = actor,
                summary = summary,
                sessionId = sessionId,
                timestamp = System.currentTimeMillis()
            )
        )
    }

    suspend fun logDiagnostic(
        category: String,
        severity: String,
        message: String,
        sessionId: String? = null,
        metadataJson: String = "{}"
    ) {
        dao.insertDiagnostic(
            DiagnosticEntity(
                sessionId = sessionId,
                category = category,
                severity = severity,
                message = message,
                metadataJson = metadataJson,
                recordedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun pairWithBackend(baseUrl: String, pairingCode: String, displayName: String): Result<String> {
        val cleanUrl = baseUrl.trim().trimEnd('/')
        val cleanCode = pairingCode.trim()
        if (cleanCode.length < 4) {
            return Result.failure(IllegalArgumentException("Pairing code must be at least 4 characters"))
        }

        val api = NexusRestClient.build(cleanUrl) { secureStore.getAccessToken() }
            .getOrElse { return Result.failure(it) }

        prefs.setBackendUrl(cleanUrl)
        if (displayName.isNotBlank()) prefs.setDeviceDisplayName(displayName.trim())
        prefs.setPairingState(PairingState.PAIRING)

        val deviceId = secureStore.getOrCreateDeviceId()
        val telemetry = telemetryProvider.collectTelemetry(displayName)

        return runCatching {
            // Best-effort register followed by authenticated pairing code exchange
            runCatching {
                api.registerDevice(
                    DeviceRegisterRequest(
                        deviceId = deviceId,
                        deviceName = telemetry.deviceName,
                        model = telemetry.model,
                        androidVersion = telemetry.androidVersion,
                        supportedAbis = telemetry.supportedAbis
                    )
                )
            }
            val resp = api.pairDevice(
                DevicePairRequest(
                    deviceId = deviceId,
                    pairingCode = cleanCode,
                    deviceName = telemetry.deviceName,
                    model = telemetry.model,
                    androidVersion = telemetry.androidVersion,
                    supportedAbis = telemetry.supportedAbis,
                    nonce = secureStore.generateNonce()
                )
            )
            if (!resp.isSuccessful) {
                prefs.setPairingState(PairingState.AUTH_ERROR)
                error("Pairing failed (HTTP ${resp.code()})")
            }
            val body = resp.body() ?: error("Empty pairing response from backend")
            secureStore.savePairingBundle(body.deviceId, body.accessToken, body.refreshToken)
            prefs.setPairingState(PairingState.PAIRED)
            prefs.setLastSync(System.currentTimeMillis())
            logAudit("DEVICE_PAIRED", "device", "Paired device ${telemetry.model} with $cleanUrl")
            "Paired as ${body.deviceId}"
        }.onFailure { err ->
            prefs.setPairingState(PairingState.AUTH_ERROR)
            logDiagnostic("PAIRING", "ERROR", err.message ?: "Pairing error")
        }
    }

    suspend fun testConnectionAndSync(activeSessionId: String? = null): Result<String> {
        val current = prefs.settings.first()
        if (current.backendBaseUrl.isBlank()) {
            return Result.failure(IllegalStateException("Configure an HTTPS backend URL first"))
        }
        val api = NexusRestClient.build(current.backendBaseUrl) { secureStore.getAccessToken() }
            .getOrElse { return Result.failure(it) }

        val deviceId = secureStore.getOrCreateDeviceId()
        val telemetry = telemetryProvider.collectTelemetry(current.deviceDisplayName)
        val perms = telemetryProvider.collectPermissions()

        return runCatching {
            val statusResp = api.getDeviceStatus()
            if (statusResp.code() == 401 || statusResp.code() == 403) {
                prefs.setPairingState(PairingState.AUTH_ERROR)
                error("Authentication rejected (HTTP ${statusResp.code()}). Re-pair device.")
            }
            if (!statusResp.isSuccessful) {
                error("Backend status check failed (HTTP ${statusResp.code()})")
            }

            api.sendHeartbeat(
                HeartbeatRequest(
                    deviceId = deviceId,
                    batteryPercent = telemetry.batteryPercent,
                    isCharging = telemetry.isCharging,
                    ramAvailableMb = telemetry.ramAvailableMb,
                    networkTransport = telemetry.networkTransport,
                    accessibilityEnabled = perms.accessibilityEnabled,
                    canInstallPackages = perms.canRequestPackageInstalls,
                    mediaProjectionActive = perms.mediaProjectionActive,
                    activeSessionId = activeSessionId
                )
            )

            val polledCount = pollAndQueueIncomingCommands(api, deviceId)
            val now = System.currentTimeMillis()
            prefs.setLastSync(now)
            if (secureStore.hasCredentials()) {
                prefs.setPairingState(PairingState.PAIRED)
            }
            logAudit("HEARTBEAT_SYNC", "device", "Synced heartbeat & polled $polledCount commands")
            "Synced · $polledCount new command(s)"
        }.onFailure { err ->
            logDiagnostic("SYNC", "WARNING", err.message ?: "Heartbeat failed")
        }
    }

    private suspend fun pollAndQueueIncomingCommands(
        api: com.example.data.remote.NexusApiService,
        deviceId: String
    ): Int {
        val resp = api.pollCommands(deviceId)
        if (!resp.isSuccessful) return 0
        val commands = resp.body().orEmpty()
        var accepted = 0
        for (cmd in commands) {
            runCatching {
                api.acknowledgeCommand(cmd.commandId, CommandAckRequest(deviceId))
                if (cmd.type.equals("TEST_SESSION", ignoreCase = true) ||
                    cmd.type.equals("REQUEST_APPROVAL", ignoreCase = true) ||
                    cmd.type.equals("SESSION_APPROVAL_REQUEST", ignoreCase = true)
                ) {
                    val sessionId = cmd.sessionId ?: "sess-${UUID.randomUUID().toString().take(8)}"
                    val pkg = cmd.packageName.orEmpty().ifBlank { "unknown.package" }
                    val planJson = cmd.testPlanJson?.takeIf { it.isNotBlank() }
                        ?: TestPlanParser.toJson(TestPlanParser.createStarterPlan(pkg))
                    val commitTag = buildString {
                        if (!cmd.repo.isNullOrBlank()) append(cmd.repo)
                        if (!cmd.commitSha.isNullOrBlank()) {
                            if (isNotEmpty()) append(" @ ")
                            append(cmd.commitSha.take(7))
                        }
                        if (cmd.prNumber != null) append(" (PR #${cmd.prNumber})")
                    }
                    val objectives = buildString {
                        append(cmd.testObjectives ?: "Agent-requested real-device verification")
                        if (commitTag.isNotBlank()) append(" [$commitTag]")
                    }
                    dao.upsertSession(
                        SessionEntity(
                            sessionId = sessionId,
                            agentId = cmd.agentId ?: "external-agent",
                            agentProvider = cmd.agentProvider ?: "REST",
                            agentDisplayName = cmd.agentDisplayName ?: "External AI Agent",
                            apkId = cmd.apkId,
                            apkName = cmd.apkName ?: "$pkg.apk",
                            packageName = pkg,
                            apkVersion = cmd.apkVersion ?: "unknown",
                            apkSha256 = cmd.apkSha256.orEmpty(),
                            state = SessionState.PENDING_APPROVAL.name,
                            testObjectives = objectives,
                            requestedOperations = cmd.requestedOperations?.joinToString(", ") ?: "INSTALL, LAUNCH, A11Y_CHECK, SCREENSHOT",
                            requiredPermissions = cmd.requiredPermissions?.joinToString(", ") ?: "Accessibility, MediaProjection",
                            dataCollectionScope = cmd.dataCollectionScope ?: "Step outcomes, screenshots, permitted diagnostics",
                            maxDurationSec = cmd.maxDurationSec ?: 300,
                            maxActionCount = cmd.maxActionCount ?: 40,
                            testPlanJson = planJson,
                            approvalNote = null,
                            expiresAt = cmd.expiresAt ?: (System.currentTimeMillis() + 3600_000L),
                            createdAt = System.currentTimeMillis(),
                            startedAt = null,
                            completedAt = null
                        )
                    )
                    val detail = if (commitTag.isNotBlank()) {
                        "Queued pending approval for $pkg ($commitTag)"
                    } else {
                        "Queued pending approval for $pkg"
                    }
                    logAudit("SESSION_RECEIVED", cmd.agentDisplayName ?: "agent", detail, sessionId)
                    accepted++
                }
            }
        }
        return accepted
    }

    suspend fun unpairDevice(notifyBackend: Boolean): Result<String> {
        val current = prefs.settings.first()
        val deviceId = secureStore.getOrCreateDeviceId()
        if (notifyBackend && current.backendBaseUrl.isNotBlank() && secureStore.hasCredentials()) {
            NexusRestClient.build(current.backendBaseUrl) { secureStore.getAccessToken() }
                .getOrNull()?.let { api ->
                    runCatching { api.removeDevice(deviceId) }
                }
        }
        secureStore.wipeCredentials()
        prefs.setPairingState(PairingState.UNPAIRED)
        prefs.setLastSync(0L)
        logAudit("DEVICE_UNPAIRED", "device", "Wiped Keystore auth tokens and unpaired device")
        return Result.success("Device unpaired and Keystore credentials wiped")
    }

    suspend fun rotateLocalChallengeAndNotify(): Result<String> {
        val nonce = secureStore.generateNonce()
        logAudit("CREDENTIAL_ROTATE", "device", "Generated fresh Keystore rotation challenge (${nonce.take(8)}…)")
        return Result.success("Fresh rotation nonce generated. Complete rotation from your paired backend if required.")
    }

    /**
     * Strictly user-initiated approval or rejection. Never callable from remote agent commands.
     */
    suspend fun decideSessionApproval(sessionId: String, approve: Boolean, note: String?): Result<Unit> {
        val entity = dao.getSession(sessionId) ?: return Result.failure(IllegalArgumentException("Session not found"))
        val currentState = SessionState.valueOf(entity.state)
        val targetState = if (approve) SessionState.APPROVED else SessionState.REJECTED
        if (!currentState.canTransitionTo(targetState, isLocalUserAction = true)) {
            return Result.failure(IllegalStateException("Cannot transition from $currentState to $targetState"))
        }
        dao.updateSessionState(sessionId, targetState.name, note)
        logAudit(
            if (approve) "SESSION_APPROVED" else "SESSION_REJECTED",
            "user",
            "${if (approve) "Approved" else "Rejected"} session for ${entity.packageName}",
            sessionId
        )

        // Best-effort sync decision to backend if paired
        val currentSettings = prefs.settings.first()
        if (currentSettings.backendBaseUrl.isNotBlank() && secureStore.hasCredentials()) {
            NexusRestClient.build(currentSettings.backendBaseUrl) { secureStore.getAccessToken() }
                .getOrNull()?.let { api ->
                    runCatching {
                        api.submitApproval(
                            sessionId,
                            ApprovalDecisionRequest(
                                deviceId = secureStore.getOrCreateDeviceId(),
                                approved = approve,
                                note = note
                            )
                        )
                    }
                }
        }
        return Result.success(Unit)
    }

    suspend fun transitionSessionState(
        sessionId: String,
        target: SessionState,
        isLocalUserAction: Boolean = false,
        note: String? = null
    ): Boolean {
        val entity = dao.getSession(sessionId) ?: return false
        val current = runCatching { SessionState.valueOf(entity.state) }.getOrNull() ?: return false
        if (!current.canTransitionTo(target, isLocalUserAction)) return false
        when (target) {
            SessionState.RUNNING -> dao.markSessionStarted(sessionId, target.name, System.currentTimeMillis())
            SessionState.COMPLETED, SessionState.FAILED, SessionState.CANCELLED, SessionState.EXPIRED ->
                dao.markSessionCompleted(sessionId, target.name, System.currentTimeMillis())
            else -> dao.updateSessionState(sessionId, target.name, note)
        }
        return true
    }

    suspend fun createLocalSession(
        apk: ApkEntity?,
        packageName: String,
        objectives: String,
        planJson: String,
        agentName: String = "Local Operator"
    ): SessionEntity {
        val policy = prefs.settings.first().policy
        val id = "sess-${UUID.randomUUID().toString().take(8)}"
        val session = SessionEntity(
            sessionId = id,
            agentId = "local-device-operator",
            agentProvider = "LOCAL",
            agentDisplayName = agentName,
            apkId = apk?.apkId,
            apkName = apk?.displayName ?: "$packageName (Installed)",
            packageName = packageName.trim(),
            apkVersion = apk?.versionName ?: "installed",
            apkSha256 = apk?.sha256 ?: "installed-package",
            state = SessionState.PENDING_APPROVAL.name,
            testObjectives = objectives.ifBlank { "Smoke launch, Accessibility audit, and screen capture" },
            requestedOperations = "LAUNCH, A11Y_NODE_AUDIT, SCROLL, CAPTURE_SCREEN",
            requiredPermissions = "Accessibility, MediaProjection",
            dataCollectionScope = "Step outcomes, UI accessibility hierarchy summary, screenshots",
            maxDurationSec = policy.maxSessionDurationSec,
            maxActionCount = policy.maxActionCount,
            testPlanJson = planJson,
            approvalNote = null,
            expiresAt = System.currentTimeMillis() + 3600_000L,
            createdAt = System.currentTimeMillis(),
            startedAt = null,
            completedAt = null
        )
        dao.upsertSession(session)
        logAudit("SESSION_CREATED", "local", "Created test session for $packageName (pending approval)", id)
        return session
    }

    suspend fun uploadReportToBackend(report: ReportEntity): Result<String> {
        val current = prefs.settings.first()
        if (current.backendBaseUrl.isBlank() || !secureStore.hasCredentials()) {
            return Result.failure(IllegalStateException("Pair with an HTTPS backend before uploading reports"))
        }
        val api = NexusRestClient.build(current.backendBaseUrl) { secureStore.getAccessToken() }
            .getOrElse { return Result.failure(it) }
        return runCatching {
            val body = report.reportJson.toRequestBody("application/json".toMediaType())
            val resp = api.uploadReport(report.sessionId, body)
            if (!resp.isSuccessful) error("Upload failed (HTTP ${resp.code()})")
            dao.markReportUploaded(report.reportId, true)
            runCatching {
                api.submitCommandResult(
                    commandId = report.sessionId,
                    body = CommandResultRequest(
                        deviceId = secureStore.getOrCreateDeviceId(),
                        status = report.status,
                        message = "Report ${report.reportId} uploaded",
                        sessionId = report.sessionId
                    )
                )
            }
            logAudit("REPORT_UPLOADED", "device", "Uploaded report ${report.reportId} to backend", report.sessionId)
            "Report uploaded to backend"
        }
    }

    suspend fun uploadScreenshotsToBackend(sessionId: String, screenshotPaths: List<String>): Result<Int> {
        val current = prefs.settings.first()
        if (current.backendBaseUrl.isBlank() || !secureStore.hasCredentials()) {
            return Result.success(0)
        }
        val api = NexusRestClient.build(current.backendBaseUrl) { secureStore.getAccessToken() }
            .getOrElse { return Result.failure(it) }
        var uploaded = 0
        for (rawPath in screenshotPaths.distinct()) {
            val file = File(rawPath)
            if (!file.exists() || !file.canRead()) continue
            val mediaType = if (file.extension.equals("webp", ignoreCase = true)) {
                "image/webp".toMediaType()
            } else {
                "image/png".toMediaType()
            }
            val part = MultipartBody.Part.createFormData(
                "file",
                file.name,
                file.asRequestBody(mediaType)
            )
            val resp = runCatching { api.uploadScreenshot(sessionId, part) }.getOrNull()
            if (resp != null && resp.isSuccessful) uploaded++
        }
        if (uploaded > 0) {
            logAudit("SCREENSHOTS_UPLOADED", "device", "Uploaded $uploaded screenshot(s) to backend", sessionId)
        }
        return Result.success(uploaded)
    }
}
