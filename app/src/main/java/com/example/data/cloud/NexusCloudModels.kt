package com.example.data.cloud

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class CloudDevice(
    @DocumentId val id: String = "",
    val userId: String = "",
    val deviceId: String = "",
    val deviceName: String = "",
    val model: String = "",
    val androidVersion: String = "",
    val sdkInt: Long = 0L,
    val supportedAbis: List<String> = emptyList(),
    val batteryPercent: Long = -1L,
    val charging: Boolean = false,
    val ramAvailableMb: Long = 0L,
    val networkTransport: String = "None",
    val accessibilityEnabled: Boolean = false,
    val canInstallPackages: Boolean = false,
    val mediaProjectionActive: Boolean = false,
    val activeSessionId: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudSession(
    @DocumentId val id: String = "",
    val userId: String = "",
    val sessionId: String = "",
    val agentId: String = "",
    val agentProvider: String = "LOCAL",
    val agentDisplayName: String = "",
    val packageName: String = "",
    val apkName: String = "",
    val apkVersion: String = "",
    val apkSha256: String = "",
    val state: String = "PENDING_APPROVAL",
    val testObjectives: String = "",
    val requestedOperations: String = "",
    val requiredPermissions: String = "",
    val dataCollectionScope: String = "",
    val maxDurationSec: Long = 300L,
    val maxActionCount: Long = 40L,
    val testPlanJson: String = "",
    val approvalNote: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudApk(
    @DocumentId val id: String = "",
    val userId: String = "",
    val apkId: String = "",
    val displayName: String = "",
    val packageName: String = "",
    val versionName: String = "",
    val versionCode: Long = 0L,
    val sizeBytes: Long = 0L,
    val sha256: String = "",
    val hashVerified: Boolean = false,
    val signerSha256: String = "",
    val abiCompatible: Boolean = false,
    val source: String = "LOCAL_SAF",
    val installState: String = "NOT_INSTALLED",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudReport(
    @DocumentId val id: String = "",
    val userId: String = "",
    val reportId: String = "",
    val sessionId: String = "",
    val packageName: String = "",
    val status: String = "",
    val totalSteps: Long = 0L,
    val passedSteps: Long = 0L,
    val failedSteps: Long = 0L,
    val skippedSteps: Long = 0L,
    val screenshotCount: Long = 0L,
    val reportJson: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
