package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface NexusDao {
    // APKs
    @Query("SELECT * FROM apks ORDER BY createdAt DESC")
    fun observeApks(): Flow<List<ApkEntity>>

    @Query("SELECT * FROM apks WHERE apkId = :apkId LIMIT 1")
    suspend fun getApk(apkId: String): ApkEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertApk(apk: ApkEntity)

    @Query("DELETE FROM apks WHERE apkId = :apkId")
    suspend fun deleteApk(apkId: String)

    // Sessions
    @Query("SELECT * FROM sessions ORDER BY createdAt DESC")
    fun observeSessions(): Flow<List<SessionEntity>>

    @Query("SELECT * FROM sessions WHERE sessionId = :sessionId LIMIT 1")
    suspend fun getSession(sessionId: String): SessionEntity?

    @Query("SELECT * FROM sessions WHERE sessionId = :sessionId LIMIT 1")
    fun observeSession(sessionId: String): Flow<SessionEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSession(session: SessionEntity)

    @Query("UPDATE sessions SET state = :newState, approvalNote = :note WHERE sessionId = :sessionId")
    suspend fun updateSessionState(sessionId: String, newState: String, note: String? = null)

    @Query("UPDATE sessions SET state = :newState, startedAt = :startedAt WHERE sessionId = :sessionId")
    suspend fun markSessionStarted(sessionId: String, newState: String, startedAt: Long)

    @Query("UPDATE sessions SET state = :newState, completedAt = :completedAt WHERE sessionId = :sessionId")
    suspend fun markSessionCompleted(sessionId: String, newState: String, completedAt: Long)

    // Step results
    @Query("SELECT * FROM step_results WHERE sessionId = :sessionId ORDER BY stepOrder ASC")
    fun observeStepResults(sessionId: String): Flow<List<StepResultEntity>>

    @Query("SELECT * FROM step_results WHERE sessionId = :sessionId ORDER BY stepOrder ASC")
    suspend fun getStepResults(sessionId: String): List<StepResultEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStepResult(step: StepResultEntity)

    @Query("DELETE FROM step_results WHERE sessionId = :sessionId")
    suspend fun clearStepResults(sessionId: String)

    // Diagnostics
    @Query("SELECT * FROM diagnostics ORDER BY recordedAt DESC LIMIT 200")
    fun observeDiagnostics(): Flow<List<DiagnosticEntity>>

    @Query("SELECT * FROM diagnostics WHERE sessionId = :sessionId ORDER BY recordedAt ASC")
    suspend fun getDiagnosticsForSession(sessionId: String): List<DiagnosticEntity>

    @Insert
    suspend fun insertDiagnostic(event: DiagnosticEntity)

    // Reports
    @Query("SELECT * FROM reports ORDER BY generatedAt DESC")
    fun observeReports(): Flow<List<ReportEntity>>

    @Query("SELECT * FROM reports WHERE reportId = :reportId LIMIT 1")
    suspend fun getReport(reportId: String): ReportEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReport(report: ReportEntity)

    @Query("UPDATE reports SET uploadedToBackend = :uploaded WHERE reportId = :reportId")
    suspend fun markReportUploaded(reportId: String, uploaded: Boolean)

    // Audit trail
    @Query("SELECT * FROM audit_events ORDER BY timestamp DESC LIMIT 120")
    fun observeAuditEvents(): Flow<List<AuditEntity>>

    @Insert
    suspend fun insertAudit(event: AuditEntity)
}
