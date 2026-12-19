package com.example.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * All 12 lifecycle states for NEXUS DeviceLab test sessions with strict transition enforcement.
 * Remote agents can NEVER transition a session directly to APPROVED — only local user action can.
 */
enum class SessionState {
    CREATED,
    PENDING_APPROVAL,
    APPROVED,
    REJECTED,
    QUEUED,
    INSTALLING,
    READY,
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELLED,
    EXPIRED;

    fun canTransitionTo(target: SessionState, isLocalUserAction: Boolean): Boolean {
        if (target == APPROVED && !isLocalUserAction) return false
        if (target == REJECTED && !isLocalUserAction) return false
        return when (this) {
            CREATED -> target in setOf(PENDING_APPROVAL, CANCELLED, EXPIRED)
            PENDING_APPROVAL -> target in setOf(APPROVED, REJECTED, CANCELLED, EXPIRED)
            APPROVED -> target in setOf(QUEUED, INSTALLING, READY, RUNNING, CANCELLED, EXPIRED, FAILED)
            QUEUED -> target in setOf(INSTALLING, READY, RUNNING, CANCELLED, EXPIRED, FAILED)
            INSTALLING -> target in setOf(READY, FAILED, CANCELLED, EXPIRED)
            READY -> target in setOf(RUNNING, CANCELLED, EXPIRED, FAILED)
            RUNNING -> target in setOf(COMPLETED, FAILED, CANCELLED, EXPIRED)
            REJECTED, COMPLETED, FAILED, CANCELLED, EXPIRED -> false
        }
    }

    val isTerminal: Boolean
        get() = this in setOf(REJECTED, COMPLETED, FAILED, CANCELLED, EXPIRED)

    val isActive: Boolean
        get() = this in setOf(APPROVED, QUEUED, INSTALLING, READY, RUNNING)
}

enum class StepActionType {
    LAUNCH_APP,
    WAIT,
    TAP,
    SCROLL,
    INPUT_TEXT,
    BACK,
    CAPTURE_SCREEN,
    VERIFY_TEXT,
    VERIFY_ELEMENT,
    CHECK_ACCESSIBILITY_NODE,
    STOP;

    companion object {
        fun fromWire(value: String): StepActionType? =
            entries.firstOrNull { it.name.equals(value.trim(), ignoreCase = true) }
    }
}

enum class StepOutcome {
    PASSED,
    FAILED,
    SKIPPED,
    TIMEOUT,
    STOPPED
}

enum class PairingState {
    UNPAIRED,
    PAIRING,
    PAIRED,
    AUTH_ERROR
}

enum class ApkSource {
    BACKEND,
    LOCAL_SAF
}

enum class InstallState {
    NOT_INSTALLED,
    PENDING_USER_CONFIRM,
    INSTALLED,
    INSTALL_FAILED,
    UNINSTALLED
}

data class AutonomyPolicy(
    val maxSessionDurationSec: Int = 300,
    val maxActionCount: Int = 40,
    val maxApkSizeMb: Int = 150,
    val allowAccessibilityInput: Boolean = true,
    val allowScreenCapture: Boolean = true,
    val requireInstallConfirmation: Boolean = true,
    val autoCleanupAfterSession: Boolean = false
)

data class TestStep(
    val stepId: String,
    val action: StepActionType,
    val targetDescription: String,
    val inputData: String = "",
    val expectedResult: String = "",
    val timeoutMs: Long = 10_000L,
    val maxRetries: Int = 1,
    val captureScreenshot: Boolean = false,
    val stopOnFailure: Boolean = false
)

data class TestPlan(
    val planVersion: String = "1.0",
    val name: String,
    val targetPackage: String,
    val steps: List<TestStep>
)

object TestPlanParser {
    fun parse(jsonText: String): Result<TestPlan> = runCatching {
        val root = JSONObject(jsonText)
        val version = root.optString("plan_version", "1.0")
        val name = root.optString("name", "Test Plan").ifBlank { "Test Plan" }
        val targetPackage = root.optString("target_package", "").trim()
        require(targetPackage.isNotBlank()) { "target_package is required" }
        val stepsArr = root.optJSONArray("steps") ?: JSONArray()
        require(stepsArr.length() > 0) { "Test plan must contain at least one step" }

        val steps = buildList {
            for (i in 0 until stepsArr.length()) {
                val obj = stepsArr.getJSONObject(i)
                val rawAction = obj.optString("action", "")
                val action = StepActionType.fromWire(rawAction)
                    ?: error("Unsupported action type: $rawAction at index $i")
                add(
                    TestStep(
                        stepId = obj.optString("step_id", "step_${i + 1}"),
                        action = action,
                        targetDescription = obj.optString("target_description", obj.optString("target", "")),
                        inputData = obj.optString("input_data", ""),
                        expectedResult = obj.optString("expected_result", ""),
                        timeoutMs = obj.optLong("timeout_ms", 10_000L).coerceIn(1_000L, 60_000L),
                        maxRetries = obj.optInt("max_retries", 1).coerceIn(0, 3),
                        captureScreenshot = obj.optBoolean("capture_screenshot", false),
                        stopOnFailure = obj.optBoolean("stop_on_failure", false)
                    )
                )
            }
        }
        TestPlan(version, name, targetPackage, steps)
    }

    fun toJson(plan: TestPlan): String {
        val stepsArr = JSONArray()
        plan.steps.forEach { step ->
            stepsArr.put(
                JSONObject().apply {
                    put("step_id", step.stepId)
                    put("action", step.action.name)
                    put("target_description", step.targetDescription)
                    if (step.inputData.isNotEmpty()) put("input_data", step.inputData)
                    if (step.expectedResult.isNotEmpty()) put("expected_result", step.expectedResult)
                    put("timeout_ms", step.timeoutMs)
                    put("max_retries", step.maxRetries)
                    put("capture_screenshot", step.captureScreenshot)
                    put("stop_on_failure", step.stopOnFailure)
                }
            )
        }
        return JSONObject().apply {
            put("plan_version", plan.planVersion)
            put("name", plan.name)
            put("target_package", plan.targetPackage)
            put("steps", stepsArr)
        }.toString(2)
    }

    fun createStarterPlan(targetPackage: String): TestPlan = TestPlan(
        planVersion = "1.0",
        name = "Smoke & Accessibility Audit",
        targetPackage = targetPackage,
        steps = listOf(
            TestStep(
                stepId = "step_1",
                action = StepActionType.LAUNCH_APP,
                targetDescription = targetPackage,
                expectedResult = "Target launch activity opens",
                timeoutMs = 10_000L,
                captureScreenshot = true
            ),
            TestStep(
                stepId = "step_2",
                action = StepActionType.WAIT,
                targetDescription = "Initial render settle",
                inputData = "1500",
                expectedResult = "UI stabilizes",
                timeoutMs = 5_000L
            ),
            TestStep(
                stepId = "step_3",
                action = StepActionType.CHECK_ACCESSIBILITY_NODE,
                targetDescription = "Audit root accessible hierarchy",
                expectedResult = "Interactive controls inspectable",
                timeoutMs = 8_000L,
                captureScreenshot = true
            ),
            TestStep(
                stepId = "step_4",
                action = StepActionType.SCROLL,
                targetDescription = "Scroll forward",
                inputData = "DOWN",
                expectedResult = "Scrollable container moves or reports end",
                timeoutMs = 6_000L
            ),
            TestStep(
                stepId = "step_5",
                action = StepActionType.CAPTURE_SCREEN,
                targetDescription = "Final checkpoint capture",
                expectedResult = "Screenshot captured if MediaProjection active",
                timeoutMs = 6_000L,
                captureScreenshot = true
            )
        )
    )
}

data class DeviceTelemetry(
    val manufacturer: String,
    val model: String,
    val deviceName: String,
    val androidVersion: String,
    val sdkInt: Int,
    val supportedAbis: List<String>,
    val batteryPercent: Int,
    val isCharging: Boolean,
    val ramTotalMb: Long,
    val ramAvailableMb: Long,
    val isNetworkConnected: Boolean,
    val networkTransport: String
)

data class PermissionSnapshot(
    val accessibilityEnabled: Boolean,
    val canRequestPackageInstalls: Boolean,
    val notificationsGranted: Boolean,
    val mediaProjectionActive: Boolean
)
