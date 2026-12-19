package com.example.ui

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.NexusApplication
import com.example.apk.InstallCallbackEvent
import com.example.apk.PackageInstallStatusReceiver
import com.example.automation.EmergencyStopController
import com.example.automation.ScreenCaptureService
import com.example.core.AutonomyPolicy
import com.example.core.DeviceTelemetry
import com.example.core.InstallState
import com.example.core.PermissionSnapshot
import com.example.core.SessionState
import com.example.core.TestPlanParser
import com.example.data.cloud.CloudDevice
import com.example.data.cloud.CloudReport
import com.example.data.cloud.CloudSession
import com.example.data.cloud.NexusCloudRepository
import com.example.data.local.ApkEntity
import com.example.data.local.AuditEntity
import com.example.data.local.DiagnosticEntity
import com.example.data.local.NexusSettings
import com.example.data.local.ReportEntity
import com.example.data.local.SessionEntity
import com.example.engine.ExecutionLiveState
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface CloudSyncState {
    data object Syncing : CloudSyncState
    data class Live(val devices: Int, val sessions: Int, val reports: Int) : CloudSyncState
    data class Error(val message: String) : CloudSyncState
}

class NexusViewModel(
    private val app: NexusApplication,
    private val cloudRepo: NexusCloudRepository,
    val currentUserId: String
) : ViewModel() {

    private val repo = app.repository
    private val apkManager = app.apkManager
    private val engine = app.executionEngine

    val settings: StateFlow<NexusSettings> = repo.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), NexusSettings())

    val apks: StateFlow<List<ApkEntity>> = repo.apks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val sessions: StateFlow<List<SessionEntity>> = repo.sessions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val diagnostics: StateFlow<List<DiagnosticEntity>> = repo.diagnostics
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val reports: StateFlow<List<ReportEntity>> = repo.reports
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val auditEvents: StateFlow<List<AuditEntity>> = repo.auditEvents
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val executionLive: StateFlow<ExecutionLiveState> = engine.liveState
    val installEvent: StateFlow<InstallCallbackEvent?> = PackageInstallStatusReceiver.lastEvent

    private val _telemetry = MutableStateFlow(app.telemetryProvider.collectTelemetry())
    val telemetry: StateFlow<DeviceTelemetry> = _telemetry.asStateFlow()

    private val _permissions = MutableStateFlow(app.telemetryProvider.collectPermissions())
    val permissions: StateFlow<PermissionSnapshot> = _permissions.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _downloadProgress = MutableStateFlow<Float?>(null)
    val downloadProgress: StateFlow<Float?> = _downloadProgress.asStateFlow()

    private val _deviceId = MutableStateFlow(app.secureStore.getOrCreateDeviceId())
    val deviceId: StateFlow<String> = _deviceId.asStateFlow()

    private val _credentialFingerprint = MutableStateFlow(app.secureStore.getCredentialFingerprint())
    val credentialFingerprint: StateFlow<String> = _credentialFingerprint.asStateFlow()

    private val _snackbar = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbar = _snackbar.asSharedFlow()

    private val _selectedSessionId = MutableStateFlow<String?>(null)
    val selectedSessionId: StateFlow<String?> = _selectedSessionId.asStateFlow()

    private val _cloudSyncState = MutableStateFlow<CloudSyncState>(CloudSyncState.Syncing)
    val cloudSyncState: StateFlow<CloudSyncState> = _cloudSyncState.asStateFlow()

    private val _cloudDevicesCount = MutableStateFlow(0)
    private val _cloudSessionsCount = MutableStateFlow(0)
    private val _cloudReportsCount = MutableStateFlow(0)

    init {
        startCloudListeners()
        // Initial device heartbeat push on authenticated start
        viewModelScope.launch { pushCloudHeartbeat() }

        viewModelScope.launch {
            PackageInstallStatusReceiver.lastEvent.collect { evt ->
                if (evt != null) {
                    val existing = repo.dao.getApk(evt.apkId)
                    if (existing != null) {
                        val updated = existing.copy(
                            installState = if (evt.success) InstallState.INSTALLED.name else InstallState.INSTALL_FAILED.name
                        )
                        repo.dao.upsertApk(updated)
                        cloudRepo.syncApkMetadata(currentUserId, updated)
                    }
                    repo.logAudit(
                        if (evt.success) "APK_INSTALLED" else "APK_INSTALL_FAILED",
                        "PackageInstaller",
                        evt.message
                    )
                    emitMessage(evt.message)
                    PackageInstallStatusReceiver.clearLastEvent()
                }
            }
        }
        viewModelScope.launch {
            ScreenCaptureService.isCapturingFlow.collect {
                refreshDeviceSnapshot()
            }
        }
    }

    private fun startCloudListeners() {
        viewModelScope.launch {
            cloudRepo.observeCloudDevices(currentUserId)
                .map<List<CloudDevice>, CloudSyncState> { list ->
                    _cloudDevicesCount.value = list.size
                    CloudSyncState.Live(_cloudDevicesCount.value, _cloudSessionsCount.value, _cloudReportsCount.value)
                }
                .catch { error -> emitCloudError("devices", error) }
                .collect { _cloudSyncState.value = it }
        }

        viewModelScope.launch {
            cloudRepo.observeCloudSessions(currentUserId)
                .map<List<CloudSession>, List<CloudSession>> { it }
                .catch { error -> emitCloudError("sessions", error) }
                .collect { remoteList ->
                    _cloudSessionsCount.value = remoteList.size
                    _cloudSyncState.value = CloudSyncState.Live(
                        _cloudDevicesCount.value,
                        _cloudSessionsCount.value,
                        _cloudReportsCount.value
                    )
                    // Pull any remote PENDING_APPROVAL sessions into local queue (never auto-approve!)
                    for (remote in remoteList) {
                        val local = repo.dao.getSession(remote.sessionId)
                        if (local == null) {
                            val safeState = if (remote.state == SessionState.APPROVED.name) {
                                SessionState.PENDING_APPROVAL.name
                            } else {
                                remote.state
                            }
                            repo.dao.upsertSession(
                                SessionEntity(
                                    sessionId = remote.sessionId,
                                    agentId = remote.agentId.ifBlank { "cloud-agent" },
                                    agentProvider = remote.agentProvider,
                                    agentDisplayName = remote.agentDisplayName.ifBlank { "Cloud Agent" },
                                    apkId = null,
                                    apkName = remote.apkName.ifBlank { "${remote.packageName}.apk" },
                                    packageName = remote.packageName,
                                    apkVersion = remote.apkVersion.ifBlank { "1.0" },
                                    apkSha256 = remote.apkSha256,
                                    state = safeState,
                                    testObjectives = remote.testObjectives,
                                    requestedOperations = remote.requestedOperations,
                                    requiredPermissions = remote.requiredPermissions,
                                    dataCollectionScope = remote.dataCollectionScope,
                                    maxDurationSec = remote.maxDurationSec.toInt(),
                                    maxActionCount = remote.maxActionCount.toInt(),
                                    testPlanJson = remote.testPlanJson.ifBlank {
                                        TestPlanParser.toJson(TestPlanParser.createStarterPlan(remote.packageName))
                                    },
                                    approvalNote = remote.approvalNote,
                                    expiresAt = System.currentTimeMillis() + 3600_000L,
                                    createdAt = System.currentTimeMillis(),
                                    startedAt = null,
                                    completedAt = null
                                )
                            )
                        }
                    }
                }
        }

        viewModelScope.launch {
            cloudRepo.observeCloudReports(currentUserId)
                .map<List<CloudReport>, List<CloudReport>> { it }
                .catch { error -> emitCloudError("reports", error) }
                .collect { list ->
                    _cloudReportsCount.value = list.size
                    _cloudSyncState.value = CloudSyncState.Live(
                        _cloudDevicesCount.value,
                        _cloudSessionsCount.value,
                        _cloudReportsCount.value
                    )
                }
        }
    }

    private fun emitCloudError(streamName: String, error: Throwable) {
        val fsError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (fsError == null && error is CancellationException) throw error
        val root = fsError ?: error
        Log.w("NexusVM", "Cloud sync error ($streamName)", root)
        _cloudSyncState.value = CloudSyncState.Error(root.message ?: "Cloud sync unavailable")
    }

    private suspend fun pushCloudHeartbeat(): Result<Unit> {
        val currentLabel = settings.value.deviceDisplayName
        val t = app.telemetryProvider.collectTelemetry(currentLabel)
        val p = app.telemetryProvider.collectPermissions()
        _telemetry.value = t
        _permissions.value = p
        val devId = app.secureStore.getOrCreateDeviceId()
        return cloudRepo.upsertDeviceHeartbeat(
            userId = currentUserId,
            deviceId = devId,
            telemetry = t,
            perms = p,
            activeSessionId = executionLive.value.activeSessionId
        )
    }

    fun observeStepResults(sessionId: String) = repo.observeStepResults(sessionId)

    fun selectSession(sessionId: String?) {
        _selectedSessionId.value = sessionId
    }

    fun refreshDeviceSnapshot() {
        val currentLabel = settings.value.deviceDisplayName
        _telemetry.value = app.telemetryProvider.collectTelemetry(currentLabel)
        _permissions.value = app.telemetryProvider.collectPermissions()
        _credentialFingerprint.value = app.secureStore.getCredentialFingerprint()
        _deviceId.value = app.secureStore.getOrCreateDeviceId()
    }

    fun emitMessage(msg: String) {
        _snackbar.tryEmit(msg)
    }

    fun toggleDarkTheme(enabled: Boolean) {
        viewModelScope.launch { repo.prefs.setDarkTheme(enabled) }
    }

    fun savePolicy(policy: AutonomyPolicy) {
        viewModelScope.launch {
            repo.prefs.savePolicy(policy)
            repo.logAudit("POLICY_UPDATED", "user", "Updated autonomy limits: ${policy.maxSessionDurationSec}s, ${policy.maxActionCount} actions, ${policy.maxApkSizeMb}MB")
            emitMessage("Autonomy policy saved")
        }
    }

    fun pairDevice(baseUrl: String, pairingCode: String, deviceName: String) {
        viewModelScope.launch {
            _isBusy.value = true
            val res = repo.pairWithBackend(baseUrl, pairingCode, deviceName)
            _isBusy.value = false
            refreshDeviceSnapshot()
            pushCloudHeartbeat()
            res.onSuccess { emitMessage(it) }
                .onFailure { emitMessage(it.message ?: "Pairing failed") }
        }
    }

    fun syncNow() {
        viewModelScope.launch {
            _isBusy.value = true
            refreshDeviceSnapshot()
            val cloudRes = pushCloudHeartbeat()
            val hasCustomRest = repo.prefs.settings.first().backendBaseUrl.isNotBlank()
            val restMsg = if (hasCustomRest) {
                repo.testConnectionAndSync(executionLive.value.activeSessionId)
                    .getOrElse { "REST: ${it.message}" }
            } else null
            _isBusy.value = false

            if (cloudRes.isSuccess) {
                repo.prefs.setLastSync(System.currentTimeMillis())
                repo.logAudit("CLOUD_HEARTBEAT", "device", "Synced device heartbeat to NEXUS Firestore cloud")
                emitMessage(if (restMsg != null) "Cloud synced · $restMsg" else "Synced heartbeat to NEXUS Cloud")
            } else {
                emitMessage("Cloud sync failed: ${cloudRes.exceptionOrNull()?.message ?: "unknown"}")
            }
        }
    }

    fun rotateCredentials() {
        viewModelScope.launch {
            val res = repo.rotateLocalChallengeAndNotify()
            res.onSuccess { emitMessage(it) }
        }
    }

    fun unpairDevice() {
        viewModelScope.launch {
            _isBusy.value = true
            val res = repo.unpairDevice(notifyBackend = true)
            _isBusy.value = false
            refreshDeviceSnapshot()
            res.onSuccess { emitMessage(it) }
        }
    }

    fun triggerEmergencyStop() {
        EmergencyStopController.triggerEmergencyStop("Emergency Stop pressed on device")
        val stopIntent = Intent(app, ScreenCaptureService::class.java).apply {
            action = ScreenCaptureService.ACTION_STOP_CAPTURE
        }
        runCatching { app.startService(stopIntent) }
        viewModelScope.launch {
            val activeId = executionLive.value.activeSessionId
            if (activeId != null) {
                repo.transitionSessionState(activeId, SessionState.CANCELLED, isLocalUserAction = true, note = "Emergency Stop")
                repo.dao.getSession(activeId)?.let { cloudRepo.syncSession(currentUserId, it) }
            }
            repo.logAudit("EMERGENCY_STOP", "user", "Halted all automation & screen capture immediately", activeId)
            pushCloudHeartbeat()
            emitMessage("Emergency Stop executed — all automation halted")
        }
    }

    fun stopScreenCapture() {
        val stopIntent = Intent(app, ScreenCaptureService::class.java).apply {
            action = ScreenCaptureService.ACTION_STOP_CAPTURE
        }
        runCatching { app.startService(stopIntent) }
        viewModelScope.launch {
            repo.logAudit("CAPTURE_STOPPED", "user", "Stopped MediaProjection capture")
            pushCloudHeartbeat()
            emitMessage("Screen capture stopped")
        }
    }

    fun importLocalApk(uri: Uri, expectedSha256: String? = null) {
        viewModelScope.launch {
            _isBusy.value = true
            val name = resolveDisplayName(uri)
            val maxMb = repo.prefs.settings.first().policy.maxApkSizeMb
            val res = apkManager.importLocalApk(uri, name, expectedSha256, maxMb)
            _isBusy.value = false
            res.onSuccess { apk ->
                repo.dao.upsertApk(apk)
                cloudRepo.syncApkMetadata(currentUserId, apk)
                val statusLabel = if (apk.hashVerified) "verified" else "HASH MISMATCH"
                repo.logAudit("APK_IMPORTED", "local", "Imported ${apk.packageName} v${apk.versionName} ($statusLabel)")
                emitMessage(
                    if (apk.hashVerified) "Imported & synced ${apk.packageName}"
                    else "WARNING: SHA-256 mismatch for ${apk.packageName}"
                )
            }.onFailure {
                emitMessage(it.message ?: "APK import failed")
            }
        }
    }

    fun downloadRemoteApk(url: String, displayName: String, expectedSha256: String?) {
        viewModelScope.launch {
            _isBusy.value = true
            _downloadProgress.value = 0f
            val maxMb = repo.prefs.settings.first().policy.maxApkSizeMb
            val res = apkManager.downloadApkFromUrl(
                downloadUrl = url,
                displayName = displayName,
                expectedSha256 = expectedSha256,
                maxSizeMb = maxMb,
                tokenProvider = { app.secureStore.getAccessToken() },
                onProgress = { _downloadProgress.value = it }
            )
            _downloadProgress.value = null
            _isBusy.value = false
            res.onSuccess { apk ->
                repo.dao.upsertApk(apk)
                cloudRepo.syncApkMetadata(currentUserId, apk)
                repo.logAudit("APK_DOWNLOADED", "backend", "Downloaded ${apk.packageName} v${apk.versionName}")
                emitMessage("Downloaded & synced ${apk.packageName}")
            }.onFailure {
                emitMessage(it.message ?: "APK download failed")
            }
        }
    }

    fun installApk(apk: ApkEntity) {
        viewModelScope.launch {
            val res = apkManager.startSystemInstall(apk)
            res.onSuccess { msg ->
                val updated = apk.copy(installState = InstallState.PENDING_USER_CONFIRM.name)
                repo.dao.upsertApk(updated)
                cloudRepo.syncApkMetadata(currentUserId, updated)
                emitMessage(msg)
            }.onFailure { emitMessage(it.message ?: "Unable to start system installer") }
        }
    }

    fun launchPackage(packageName: String) {
        val res = apkManager.launchTargetApp(packageName)
        res.onSuccess { emitMessage(it) }
            .onFailure { emitMessage(it.message ?: "Failed to launch app") }
    }

    fun uninstallTargetPackage(packageName: String) {
        val res = apkManager.requestTargetUninstall(packageName)
        res.onFailure { emitMessage(it.message ?: "Uninstall cancelled") }
    }

    fun deleteApkRecord(apk: ApkEntity) {
        viewModelScope.launch {
            apkManager.deleteStoredApkFile(apk.localFilePath)
            repo.dao.deleteApk(apk.apkId)
            repo.logAudit("APK_CLEANUP", "user", "Removed stored APK ${apk.packageName}")
            emitMessage("Removed APK artifact")
        }
    }

    fun approveOrRejectSession(sessionId: String, approve: Boolean, note: String? = null) {
        viewModelScope.launch {
            val res = repo.decideSessionApproval(sessionId, approve, note)
            res.onSuccess {
                repo.dao.getSession(sessionId)?.let { cloudRepo.syncSession(currentUserId, it) }
                emitMessage(if (approve) "Session approved & synced" else "Session rejected & synced")
            }.onFailure {
                emitMessage(it.message ?: "Unable to update session approval")
            }
        }
    }

    fun cancelSession(sessionId: String) {
        viewModelScope.launch {
            if (executionLive.value.activeSessionId == sessionId) {
                triggerEmergencyStop()
            } else {
                val ok = repo.transitionSessionState(sessionId, SessionState.CANCELLED, isLocalUserAction = true)
                if (ok) {
                    repo.dao.getSession(sessionId)?.let { cloudRepo.syncSession(currentUserId, it) }
                    repo.logAudit("SESSION_CANCELLED", "user", "Cancelled session $sessionId", sessionId)
                    emitMessage("Session cancelled")
                }
            }
        }
    }

    fun createLocalTestSession(
        apk: ApkEntity?,
        packageName: String,
        objectives: String,
        customPlanJson: String?
    ) {
        viewModelScope.launch {
            val pkg = packageName.trim()
            if (pkg.isBlank()) {
                emitMessage("Enter a target package name")
                return@launch
            }
            val planJson = if (!customPlanJson.isNullOrBlank()) {
                val parsed = TestPlanParser.parse(customPlanJson)
                if (parsed.isFailure) {
                    emitMessage("Invalid test plan JSON: ${parsed.exceptionOrNull()?.message}")
                    return@launch
                }
                customPlanJson
            } else {
                TestPlanParser.toJson(TestPlanParser.createStarterPlan(pkg))
            }
            val created = repo.createLocalSession(apk, pkg, objectives, planJson)
            cloudRepo.syncSession(currentUserId, created)
            _selectedSessionId.value = created.sessionId
            emitMessage("Created pending session & synced to cloud")
        }
    }

    fun startApprovedSession(session: SessionEntity) {
        if (executionLive.value.isRunning) {
            emitMessage("Another test session is already running")
            return
        }
        viewModelScope.launch {
            val policy = repo.prefs.settings.first().policy
            val res = engine.runApprovedSession(session, policy)
            repo.dao.getSession(session.sessionId)?.let { cloudRepo.syncSession(currentUserId, it) }
            res.onSuccess { report ->
                val uploadRes = cloudRepo.uploadReport(currentUserId, report)
                if (uploadRes.isSuccess) {
                    repo.dao.markReportUploaded(report.reportId, true)
                }
                val currentSettings = repo.prefs.settings.first()
                var backendNote = ""
                if (currentSettings.backendBaseUrl.isNotBlank() && app.secureStore.hasCredentials()) {
                    val shotPaths = repo.dao.getStepResults(session.sessionId)
                        .mapNotNull { it.screenshotPath }
                        .distinct()
                    val shotCount = repo.uploadScreenshotsToBackend(session.sessionId, shotPaths).getOrDefault(0)
                    val restReportOk = repo.uploadReportToBackend(report).isSuccess
                    if (restReportOk) {
                        backendNote = " · REST + $shotCount shot(s) synced"
                    }
                }
                emitMessage("Complete: ${report.passedSteps} passed, ${report.failedSteps} failed, ${report.skippedSteps} skipped (synced$backendNote)")
            }.onFailure { err ->
                emitMessage(err.message ?: "Test execution failed")
            }
        }
    }

    fun uploadReport(report: ReportEntity) {
        viewModelScope.launch {
            _isBusy.value = true
            val cloudRes = cloudRepo.uploadReport(currentUserId, report)
            if (cloudRes.isSuccess) {
                repo.dao.markReportUploaded(report.reportId, true)
                // Optionally mirror to custom REST backend if configured
                if (repo.prefs.settings.first().backendBaseUrl.isNotBlank()) {
                    repo.uploadReportToBackend(report)
                }
                repo.logAudit("REPORT_UPLOADED", "device", "Uploaded report ${report.reportId} to NEXUS Cloud", report.sessionId)
                emitMessage("Report synced to NEXUS Cloud")
            } else {
                emitMessage(cloudRes.exceptionOrNull()?.message ?: "Cloud report upload failed")
            }
            _isBusy.value = false
        }
    }

    private fun resolveDisplayName(uri: Uri): String {
        return runCatching {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull() ?: "imported.apk"
    }
}
