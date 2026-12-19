package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "apks")
data class ApkEntity(
    @PrimaryKey val apkId: String,
    val displayName: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val sizeBytes: Long,
    val sha256: String,
    val expectedSha256: String?,
    val hashVerified: Boolean,
    val signerSha256: String,
    val supportedAbisJson: String,
    val abiCompatible: Boolean,
    val requestedPermissionsJson: String,
    val source: String,
    val localFilePath: String,
    val installState: String,
    val uploadingAgent: String,
    val createdAt: Long
)

@Entity(tableName = "sessions")
data class SessionEntity(
    @PrimaryKey val sessionId: String,
    val agentId: String,
    val agentProvider: String,
    val agentDisplayName: String,
    val apkId: String?,
    val apkName: String,
    val packageName: String,
    val apkVersion: String,
    val apkSha256: String,
    val state: String,
    val testObjectives: String,
    val requestedOperations: String,
    val requiredPermissions: String,
    val dataCollectionScope: String,
    val maxDurationSec: Int,
    val maxActionCount: Int,
    val testPlanJson: String,
    val approvalNote: String?,
    val expiresAt: Long,
    val createdAt: Long,
    val startedAt: Long?,
    val completedAt: Long?
)

@Entity(tableName = "step_results")
data class StepResultEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: String,
    val stepId: String,
    val stepOrder: Int,
    val action: String,
    val targetDescription: String,
    val expectedResult: String,
    val outcome: String,
    val detail: String,
    val durationMs: Long,
    val screenshotPath: String?,
    val accessibilityAudit: String?,
    val executedAt: Long
)

@Entity(tableName = "diagnostics")
data class DiagnosticEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: String?,
    val category: String,
    val severity: String,
    val message: String,
    val metadataJson: String,
    val recordedAt: Long
)

@Entity(tableName = "reports")
data class ReportEntity(
    @PrimaryKey val reportId: String,
    val sessionId: String,
    val packageName: String,
    val status: String,
    val totalSteps: Int,
    val passedSteps: Int,
    val failedSteps: Int,
    val skippedSteps: Int,
    val screenshotCount: Int,
    val reportJson: String,
    val uploadedToBackend: Boolean,
    val generatedAt: Long
)

@Entity(tableName = "audit_events")
data class AuditEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val eventType: String,
    val actor: String,
    val summary: String,
    val sessionId: String?,
    val timestamp: Long
)
