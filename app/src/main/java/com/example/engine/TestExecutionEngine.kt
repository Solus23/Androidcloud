package com.example.engine

import com.example.apk.ApkManager
import com.example.automation.EmergencyStopController
import com.example.automation.NexusAccessibilityService
import com.example.automation.ScreenCaptureService
import com.example.core.AutonomyPolicy
import com.example.core.SessionState
import com.example.core.StepActionType
import com.example.core.StepOutcome
import com.example.core.TestPlanParser
import com.example.core.TestStep
import com.example.data.local.ReportEntity
import com.example.data.local.SessionEntity
import com.example.data.local.StepResultEntity
import com.example.data.repository.NexusRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class ExecutionLiveState(
    val isRunning: Boolean = false,
    val activeSessionId: String? = null,
    val currentPackage: String? = null,
    val currentStepIndex: Int = 0,
    val totalSteps: Int = 0,
    val currentActionLabel: String = "",
    val progress: Float = 0f
)

/**
 * Sequential pre-approved autonomous test runner enforcing autonomy policy bounds
 * (approved target package only, max action count, max duration, offline Emergency Stop).
 */
class TestExecutionEngine(
    private val repository: NexusRepository,
    private val apkManager: ApkManager
) {
    private val _liveState = MutableStateFlow(ExecutionLiveState())
    val liveState: StateFlow<ExecutionLiveState> = _liveState.asStateFlow()

    @Volatile
    private var activeJob: Job? = null

    init {
        EmergencyStopController.registerListener {
            activeJob?.cancel()
            NexusAccessibilityService.clearApprovedTarget()
        }
    }

    suspend fun runApprovedSession(
        session: SessionEntity,
        policy: AutonomyPolicy
    ): Result<ReportEntity> = withContext(Dispatchers.Default) {
        val currentState = runCatching { SessionState.valueOf(session.state) }.getOrNull()
        if (currentState !in setOf(SessionState.APPROVED, SessionState.QUEUED, SessionState.READY)) {
            return@withContext Result.failure(
                IllegalStateException("Session must be explicitly APPROVED by the user before execution (current: $currentState)")
            )
        }
        val plan = TestPlanParser.parse(session.testPlanJson)
            .getOrElse { return@withContext Result.failure(it) }

        if (plan.targetPackage != session.packageName) {
            return@withContext Result.failure(
                SecurityException("Test plan target (${plan.targetPackage}) does not match approved session package (${session.packageName})")
            )
        }

        val maxActions = minOf(session.maxActionCount, policy.maxActionCount)
        val maxDurationMs = minOf(session.maxDurationSec, policy.maxSessionDurationSec) * 1000L
        val stepsToRun = plan.steps.take(maxActions)

        repository.dao.clearStepResults(session.sessionId)
        repository.transitionSessionState(session.sessionId, SessionState.RUNNING, isLocalUserAction = true)
        repository.logAudit("TEST_STARTED", "engine", "Started ${stepsToRun.size} step(s) on ${session.packageName}", session.sessionId)
        NexusAccessibilityService.setApprovedTarget(session.packageName)

        val deadline = System.currentTimeMillis() + maxDurationMs
        val recordedSteps = mutableListOf<StepResultEntity>()
        var cancelledByUser = false
        val stopEpochStart = EmergencyStopController.stopEpoch.value

        _liveState.value = ExecutionLiveState(
            isRunning = true,
            activeSessionId = session.sessionId,
            currentPackage = session.packageName,
            currentStepIndex = 0,
            totalSteps = stepsToRun.size,
            currentActionLabel = "Initializing policy gate…",
            progress = 0f
        )

        try {
            coroutineScope {
                activeJob = coroutineContext[Job]
                for ((index, step) in stepsToRun.withIndex()) {
                    if (EmergencyStopController.stopEpoch.value != stopEpochStart) {
                        cancelledByUser = true
                        recordedSteps.add(makeStoppedResult(session.sessionId, step, index + 1, "Emergency Stop activated"))
                        break
                    }
                    if (System.currentTimeMillis() >= deadline) {
                        recordedSteps.add(
                            StepResultEntity(
                                sessionId = session.sessionId,
                                stepId = step.stepId,
                                stepOrder = index + 1,
                                action = step.action.name,
                                targetDescription = step.targetDescription,
                                expectedResult = step.expectedResult,
                                outcome = StepOutcome.TIMEOUT.name,
                                detail = "Session max duration exceeded (${maxDurationMs / 1000}s)",
                                durationMs = 0L,
                                screenshotPath = null,
                                accessibilityAudit = null,
                                executedAt = System.currentTimeMillis()
                            )
                        )
                        break
                    }

                    _liveState.value = ExecutionLiveState(
                        isRunning = true,
                        activeSessionId = session.sessionId,
                        currentPackage = session.packageName,
                        currentStepIndex = index + 1,
                        totalSteps = stepsToRun.size,
                        currentActionLabel = "${step.action.name}: ${step.targetDescription.ifBlank { session.packageName }}",
                        progress = index.toFloat() / stepsToRun.size.coerceAtLeast(1)
                    )

                    val stepStart = System.currentTimeMillis()
                    val result = withTimeoutOrNull(step.timeoutMs) {
                        executeSingleStep(session, step, index + 1, policy)
                    } ?: StepResultEntity(
                        sessionId = session.sessionId,
                        stepId = step.stepId,
                        stepOrder = index + 1,
                        action = step.action.name,
                        targetDescription = step.targetDescription,
                        expectedResult = step.expectedResult,
                        outcome = StepOutcome.TIMEOUT.name,
                        detail = "Step timed out after ${step.timeoutMs}ms",
                        durationMs = System.currentTimeMillis() - stepStart,
                        screenshotPath = null,
                        accessibilityAudit = null,
                        executedAt = System.currentTimeMillis()
                    )

                    repository.dao.insertStepResult(result)
                    recordedSteps.add(result)

                    if (step.action == StepActionType.STOP) break
                    if (step.stopOnFailure && result.outcome == StepOutcome.FAILED.name) break

                    _liveState.value = _liveState.value.copy(
                        progress = (index + 1).toFloat() / stepsToRun.size.coerceAtLeast(1)
                    )
                    delay(350L)
                }
            }
        } catch (ce: CancellationException) {
            cancelledByUser = true
            repository.logAudit("TEST_STOPPED", "user", "Test run interrupted by Emergency Stop", session.sessionId)
        } finally {
            NexusAccessibilityService.clearApprovedTarget()
            activeJob = null
            _liveState.value = ExecutionLiveState(isRunning = false)
        }

        val finalState = resolveFinalSessionState(cancelledByUser, recordedSteps)
        repository.transitionSessionState(session.sessionId, finalState, isLocalUserAction = true)

        val refreshedSession = repository.dao.getSession(session.sessionId) ?: session
        val telemetry = repository.telemetryProvider.collectTelemetry()
        val perms = repository.telemetryProvider.collectPermissions()
        val diagnostics = repository.dao.getDiagnosticsForSession(session.sessionId)

        val report = ReportGenerator.generateReport(
            session = refreshedSession,
            telemetry = telemetry,
            steps = repository.dao.getStepResults(session.sessionId),
            diagnostics = diagnostics,
            accessibilityConnected = perms.accessibilityEnabled,
            mediaProjectionActive = perms.mediaProjectionActive
        )
        repository.dao.upsertReport(report)
        repository.logAudit(
            "REPORT_GENERATED",
            "engine",
            "Report ${report.reportId}: ${report.passedSteps} passed, ${report.failedSteps} failed, ${report.skippedSteps} skipped",
            session.sessionId
        )

        Result.success(report)
    }

    private suspend fun executeSingleStep(
        session: SessionEntity,
        step: TestStep,
        order: Int,
        policy: AutonomyPolicy
    ): StepResultEntity {
        val start = System.currentTimeMillis()
        val a11y = NexusAccessibilityService.instance
        val capture = ScreenCaptureService.instance

        var outcome: StepOutcome = StepOutcome.SKIPPED
        var detail = ""
        var screenshotPath: String? = null
        var auditStr: String? = null

        when (step.action) {
            StepActionType.LAUNCH_APP -> {
                val res = apkManager.launchTargetApp(session.packageName)
                if (res.isSuccess) {
                    outcome = StepOutcome.PASSED
                    detail = res.getOrDefault("Launched ${session.packageName}")
                    if (a11y != null) {
                        a11y.awaitUiSettled(quietWindowMs = 600L, maxWaitMs = 4000L)
                    } else {
                        delay(1200L)
                    }
                } else {
                    outcome = StepOutcome.FAILED
                    detail = res.exceptionOrNull()?.message ?: "Failed to launch target app"
                    repository.logDiagnostic("LAUNCH", "ERROR", detail, session.sessionId)
                }
            }
            StepActionType.WAIT -> {
                val waitMs = step.inputData.toLongOrNull()?.coerceIn(100L, 15_000L) ?: 1000L
                delay(waitMs)
                outcome = StepOutcome.PASSED
                detail = "Waited ${waitMs}ms"
            }
            StepActionType.TAP -> {
                if (!policy.allowAccessibilityInput) {
                    outcome = StepOutcome.SKIPPED
                    detail = "Blocked by Autonomy Policy (allowAccessibilityInput=false)"
                } else if (a11y == null) {
                    outcome = StepOutcome.SKIPPED
                    detail = "AccessibilityService is not enabled"
                } else {
                    val res = a11y.tapElementByDescription(step.targetDescription)
                    outcome = if (res.isSuccess) StepOutcome.PASSED else StepOutcome.FAILED
                    detail = res.getOrElse { it.message ?: "Tap failed" }
                    if (res.isSuccess) a11y.awaitUiSettled(quietWindowMs = 450L, maxWaitMs = 2500L)
                }
            }
            StepActionType.SCROLL -> {
                if (a11y == null) {
                    outcome = StepOutcome.SKIPPED
                    detail = "AccessibilityService is not enabled"
                } else {
                    val dir = step.inputData.ifBlank { "DOWN" }
                    val res = a11y.scroll(dir)
                    outcome = if (res.isSuccess) StepOutcome.PASSED else StepOutcome.FAILED
                    detail = res.getOrElse { it.message ?: "Scroll failed" }
                }
            }
            StepActionType.INPUT_TEXT -> {
                if (!policy.allowAccessibilityInput) {
                    outcome = StepOutcome.SKIPPED
                    detail = "Blocked by Autonomy Policy (allowAccessibilityInput=false)"
                } else if (a11y == null) {
                    outcome = StepOutcome.SKIPPED
                    detail = "AccessibilityService is not enabled"
                } else {
                    val res = a11y.inputText(step.targetDescription, step.inputData)
                    outcome = if (res.isSuccess) StepOutcome.PASSED else StepOutcome.FAILED
                    detail = res.getOrElse { it.message ?: "Text input failed" }
                }
            }
            StepActionType.BACK -> {
                if (a11y == null) {
                    outcome = StepOutcome.SKIPPED
                    detail = "AccessibilityService is not enabled"
                } else {
                    val ok = a11y.navigateBack()
                    outcome = if (ok) StepOutcome.PASSED else StepOutcome.FAILED
                    detail = if (ok) "Performed GLOBAL_ACTION_BACK" else "Back action rejected"
                }
            }
            StepActionType.CAPTURE_SCREEN -> {
                if (!policy.allowScreenCapture) {
                    outcome = StepOutcome.SKIPPED
                    detail = "Blocked by Autonomy Policy (allowScreenCapture=false)"
                } else if (capture == null) {
                    outcome = StepOutcome.SKIPPED
                    detail = "MediaProjection screen capture is not active"
                } else {
                    val shot = capture.captureCheckpoint(session.sessionId, step.stepId)
                    if (shot != null) {
                        screenshotPath = shot.filePath
                        outcome = StepOutcome.PASSED
                        detail = if (shot.warning != null) {
                            "WARNING: ${shot.warning}"
                        } else {
                            "Captured ${shot.width}x${shot.height} PNG (luminance=${shot.meanLuminance})"
                        }
                        if (shot.warning != null) {
                            repository.logDiagnostic("VISUAL", "WARNING", shot.warning, session.sessionId)
                        }
                    } else {
                        outcome = StepOutcome.FAILED
                        detail = "No frame available from MediaProjection ImageReader"
                    }
                }
            }
            StepActionType.VERIFY_TEXT -> {
                if (a11y == null) {
                    outcome = StepOutcome.SKIPPED
                    detail = "AccessibilityService is not enabled"
                } else {
                    val found = a11y.findTextOrDesc(step.inputData.ifBlank { step.targetDescription })
                    outcome = if (found) StepOutcome.PASSED else StepOutcome.FAILED
                    detail = if (found) "Verified visible text/label" else "Expected text/label not found"
                }
            }
            StepActionType.VERIFY_ELEMENT -> {
                if (a11y == null) {
                    outcome = StepOutcome.SKIPPED
                    detail = "AccessibilityService is not enabled"
                } else {
                    val found = a11y.findTextOrDesc(step.targetDescription)
                    outcome = if (found) StepOutcome.PASSED else StepOutcome.FAILED
                    detail = if (found) "Verified accessible element '${step.targetDescription}'" else "Element '${step.targetDescription}' missing"
                }
            }
            StepActionType.CHECK_ACCESSIBILITY_NODE -> {
                if (a11y == null) {
                    outcome = StepOutcome.SKIPPED
                    detail = "AccessibilityService is not enabled"
                } else {
                    val summary = a11y.inspectCurrentHierarchy()
                    if (summary != null) {
                        auditStr = summary.toSummaryString()
                        outcome = StepOutcome.PASSED
                        detail = "Audited ${summary.totalNodes} nodes (${summary.interactiveNodes} interactive, ${summary.missingContentDescriptions} missing descriptions, ${summary.offscreenOrClippedNodes} clipped)"
                        if (summary.missingContentDescriptions > 0 || summary.offscreenOrClippedNodes > 0) {
                            repository.logDiagnostic("ACCESSIBILITY", "WARNING", auditStr, session.sessionId)
                        }
                    } else {
                        outcome = StepOutcome.FAILED
                        detail = "Target package '${session.packageName}' was not active in the foreground"
                    }
                }
            }
            StepActionType.STOP -> {
                outcome = StepOutcome.PASSED
                detail = "Reached explicit STOP step"
            }
        }

        // Optional checkpoint screenshot attached to any step
        if (step.captureScreenshot && screenshotPath == null && policy.allowScreenCapture && capture != null) {
            val shot = capture.captureCheckpoint(session.sessionId, "${step.stepId}_cp")
            if (shot != null) {
                screenshotPath = shot.filePath
                if (shot.warning != null) {
                    repository.logDiagnostic("VISUAL", "WARNING", shot.warning, session.sessionId)
                }
            }
        }

        return StepResultEntity(
            sessionId = session.sessionId,
            stepId = step.stepId,
            stepOrder = order,
            action = step.action.name,
            targetDescription = step.targetDescription,
            expectedResult = step.expectedResult,
            outcome = outcome.name,
            detail = detail,
            durationMs = System.currentTimeMillis() - start,
            screenshotPath = screenshotPath,
            accessibilityAudit = auditStr,
            executedAt = System.currentTimeMillis()
        )
    }

    private fun makeStoppedResult(sessionId: String, step: TestStep, order: Int, reason: String) =
        StepResultEntity(
            sessionId = sessionId,
            stepId = step.stepId,
            stepOrder = order,
            action = step.action.name,
            targetDescription = step.targetDescription,
            expectedResult = step.expectedResult,
            outcome = StepOutcome.STOPPED.name,
            detail = reason,
            durationMs = 0L,
            screenshotPath = null,
            accessibilityAudit = null,
            executedAt = System.currentTimeMillis()
        )

    companion object {
        fun resolveFinalSessionState(
            cancelledByUser: Boolean,
            recordedSteps: List<StepResultEntity>
        ): SessionState = when {
            cancelledByUser || recordedSteps.any { it.outcome == StepOutcome.STOPPED.name } ->
                SessionState.CANCELLED
            recordedSteps.any { it.outcome == StepOutcome.FAILED.name || it.outcome == StepOutcome.TIMEOUT.name } ->
                SessionState.FAILED
            recordedSteps.none { it.outcome == StepOutcome.PASSED.name } && recordedSteps.isNotEmpty() ->
                SessionState.FAILED
            else -> SessionState.COMPLETED
        }
    }
}
