package com.example.data.cloud

import android.content.Context
import com.example.R
import com.example.core.DeviceTelemetry
import com.example.core.PermissionSnapshot
import com.example.data.local.ApkEntity
import com.example.data.local.ReportEntity
import com.example.data.local.SessionEntity
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

/**
 * Real-time Firebase Firestore cloud repository strictly scoped under `/users/{uid}/...`
 * using the provisioned named enterprise database ID (`R.string.firestore_database_id`).
 */
class NexusCloudRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(expectedUid: String): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("Sign in with Google to sync with NEXUS Cloud.")
        check(uid == expectedUid) { "Active account changed; refusing cross-user cloud operation." }
        return uid
    }

    fun observeCloudDevices(userId: String): Flow<List<CloudDevice>> {
        val path = "users/$userId/devices"
        return db.collection("users").document(userId).collection("devices")
            .snapshots()
            .map { it.toObjects(CloudDevice::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
            .catch { error -> logFlowError(error, OperationType.LIST, path, userId); throw error }
    }

    fun observeCloudSessions(userId: String): Flow<List<CloudSession>> {
        val path = "users/$userId/sessions"
        return db.collection("users").document(userId).collection("sessions")
            .snapshots()
            .map { it.toObjects(CloudSession::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
            .catch { error -> logFlowError(error, OperationType.LIST, path, userId); throw error }
    }

    fun observeCloudReports(userId: String): Flow<List<CloudReport>> {
        val path = "users/$userId/reports"
        return db.collection("users").document(userId).collection("reports")
            .snapshots()
            .map { it.toObjects(CloudReport::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
            .catch { error -> logFlowError(error, OperationType.LIST, path, userId); throw error }
    }

    suspend fun upsertDeviceHeartbeat(
        userId: String,
        deviceId: String,
        telemetry: DeviceTelemetry,
        perms: PermissionSnapshot,
        activeSessionId: String?
    ): Result<Unit> {
        val docPath = "users/$userId/devices/$deviceId"
        return try {
            val uid = requireUserId(userId)
            val safeId = sanitizeDocId(deviceId)
            val ref = db.collection("users").document(uid).collection("devices").document(safeId)
            val existing = ref.get().await()

            if (!existing.exists()) {
                val createPayload = mutableMapOf<String, Any>(
                    "userId" to uid,
                    "deviceId" to safeId,
                    "deviceName" to telemetry.deviceName.take(120).ifBlank { telemetry.model },
                    "model" to telemetry.model.take(120).ifBlank { "Android" },
                    "androidVersion" to telemetry.androidVersion.take(40).ifBlank { "15" },
                    "sdkInt" to telemetry.sdkInt.coerceIn(21, 60),
                    "supportedAbis" to telemetry.supportedAbis.take(8),
                    "batteryPercent" to telemetry.batteryPercent.coerceIn(-1, 100),
                    "charging" to telemetry.isCharging,
                    "ramAvailableMb" to telemetry.ramAvailableMb.coerceIn(0L, 200_000L),
                    "networkTransport" to telemetry.networkTransport.take(40),
                    "accessibilityEnabled" to perms.accessibilityEnabled,
                    "canInstallPackages" to perms.canRequestPackageInstalls,
                    "mediaProjectionActive" to perms.mediaProjectionActive,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (!activeSessionId.isNullOrBlank()) {
                    createPayload["activeSessionId"] = sanitizeDocId(activeSessionId)
                }
                ref.set(createPayload).await()
            } else {
                val updatePayload = mutableMapOf<String, Any>(
                    "deviceName" to telemetry.deviceName.take(120).ifBlank { telemetry.model },
                    "androidVersion" to telemetry.androidVersion.take(40).ifBlank { "15" },
                    "sdkInt" to telemetry.sdkInt.coerceIn(21, 60),
                    "supportedAbis" to telemetry.supportedAbis.take(8),
                    "batteryPercent" to telemetry.batteryPercent.coerceIn(-1, 100),
                    "charging" to telemetry.isCharging,
                    "ramAvailableMb" to telemetry.ramAvailableMb.coerceIn(0L, 200_000L),
                    "networkTransport" to telemetry.networkTransport.take(40),
                    "accessibilityEnabled" to perms.accessibilityEnabled,
                    "canInstallPackages" to perms.canRequestPackageInstalls,
                    "mediaProjectionActive" to perms.mediaProjectionActive,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (!activeSessionId.isNullOrBlank()) {
                    updatePayload["activeSessionId"] = sanitizeDocId(activeSessionId)
                }
                ref.update(updatePayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun syncSession(userId: String, session: SessionEntity): Result<Unit> {
        val safeId = sanitizeDocId(session.sessionId)
        val docPath = "users/$userId/sessions/$safeId"
        return try {
            val uid = requireUserId(userId)
            val ref = db.collection("users").document(uid).collection("sessions").document(safeId)
            val existing = ref.get().await()
            if (!existing.exists()) {
                val payload = mutableMapOf<String, Any>(
                    "userId" to uid,
                    "sessionId" to safeId,
                    "agentId" to session.agentId.take(128),
                    "agentProvider" to session.agentProvider.take(40).ifBlank { "LOCAL" },
                    "agentDisplayName" to session.agentDisplayName.take(120),
                    "packageName" to session.packageName.take(200).ifBlank { "unknown.package" },
                    "apkName" to session.apkName.take(200),
                    "apkVersion" to session.apkVersion.take(80),
                    "apkSha256" to session.apkSha256.take(128),
                    "state" to session.state,
                    "testObjectives" to session.testObjectives.take(1000),
                    "requestedOperations" to session.requestedOperations.take(400),
                    "requiredPermissions" to session.requiredPermissions.take(400),
                    "dataCollectionScope" to session.dataCollectionScope.take(500),
                    "maxDurationSec" to session.maxDurationSec.coerceIn(10, 3600),
                    "maxActionCount" to session.maxActionCount.coerceIn(1, 500),
                    "testPlanJson" to session.testPlanJson.take(30_000),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                session.approvalNote?.takeIf { it.isNotBlank() }?.let {
                    payload["approvalNote"] = it.take(500)
                }
                ref.set(payload).await()
            } else {
                val existingState = existing.getString("state").orEmpty()
                if (existingState !in TERMINAL_STATES) {
                    val updatePayload = mutableMapOf<String, Any>(
                        "state" to session.state,
                        "testObjectives" to session.testObjectives.take(1000),
                        "testPlanJson" to session.testPlanJson.take(30_000),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    session.approvalNote?.takeIf { it.isNotBlank() }?.let {
                        updatePayload["approvalNote"] = it.take(500)
                    }
                    ref.update(updatePayload).await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun syncApkMetadata(userId: String, apk: ApkEntity): Result<Unit> {
        val safeId = sanitizeDocId(apk.apkId)
        val docPath = "users/$userId/apks/$safeId"
        return try {
            val uid = requireUserId(userId)
            val ref = db.collection("users").document(uid).collection("apks").document(safeId)
            val existing = ref.get().await()
            if (!existing.exists()) {
                ref.set(
                    mapOf(
                        "userId" to uid,
                        "apkId" to safeId,
                        "displayName" to apk.displayName.take(200),
                        "packageName" to apk.packageName.take(200).ifBlank { "unknown.package" },
                        "versionName" to apk.versionName.take(80),
                        "versionCode" to apk.versionCode.coerceAtLeast(0L),
                        "sizeBytes" to apk.sizeBytes.coerceIn(0L, 600_000_000L),
                        "sha256" to apk.sha256.take(128).ifBlank { "uncomputed" },
                        "hashVerified" to apk.hashVerified,
                        "signerSha256" to apk.signerSha256.take(128),
                        "abiCompatible" to apk.abiCompatible,
                        "source" to apk.source.take(40),
                        "installState" to apk.installState.take(40),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                ref.update(
                    mapOf(
                        "installState" to apk.installState.take(40),
                        "hashVerified" to apk.hashVerified,
                        "abiCompatible" to apk.abiCompatible,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun uploadReport(userId: String, report: ReportEntity): Result<Unit> {
        val safeId = sanitizeDocId(report.reportId)
        val docPath = "users/$userId/reports/$safeId"
        return try {
            val uid = requireUserId(userId)
            val ref = db.collection("users").document(uid).collection("reports").document(safeId)
            val existing = ref.get().await()
            if (existing.exists()) return Result.success(Unit) // Reports are immutable once synced
            ref.set(
                mapOf(
                    "userId" to uid,
                    "reportId" to safeId,
                    "sessionId" to sanitizeDocId(report.sessionId),
                    "packageName" to report.packageName.take(200).ifBlank { "unknown.package" },
                    "status" to report.status.take(60).ifBlank { "COMPLETED" },
                    "totalSteps" to report.totalSteps.coerceIn(0, 1000),
                    "passedSteps" to report.passedSteps.coerceIn(0, 1000),
                    "failedSteps" to report.failedSteps.coerceIn(0, 1000),
                    "skippedSteps" to report.skippedSteps.coerceIn(0, 1000),
                    "screenshotCount" to report.screenshotCount.coerceIn(0, 500),
                    "reportJson" to report.reportJson.take(250_000),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    private fun logFlowError(error: Throwable, op: OperationType, path: String, expectedUid: String) {
        val fsError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (fsError == null && error is CancellationException) return
        val loggable = fsError ?: (error as? Exception) ?: return
        if (auth.currentUser?.uid == expectedUid) {
            handleFirestoreError(loggable, op, path)
        }
    }

    private fun sanitizeDocId(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "-").take(128).ifBlank { "id" }

    companion object {
        private val TERMINAL_STATES = setOf("REJECTED", "COMPLETED", "FAILED", "CANCELLED", "EXPIRED")
    }
}
