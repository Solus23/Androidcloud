package com.example

import com.example.core.DeviceTelemetry
import com.example.core.SessionState
import com.example.core.TestPlanParser
import com.example.data.local.SessionEntity
import com.example.data.local.StepResultEntity
import com.example.data.remote.NexusRestClient
import com.example.engine.ReportGenerator
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NexusCoreUnitTest {

    @Test
    fun remoteAgentCannotSelfApproveSession() {
        val pending = SessionState.PENDING_APPROVAL
        assertFalse(pending.canTransitionTo(SessionState.APPROVED, isLocalUserAction = false))
        assertFalse(pending.canTransitionTo(SessionState.REJECTED, isLocalUserAction = false))
        assertTrue(pending.canTransitionTo(SessionState.APPROVED, isLocalUserAction = true))
        assertTrue(pending.canTransitionTo(SessionState.REJECTED, isLocalUserAction = true))
    }

    @Test
    fun terminalSessionsCannotReopen() {
        assertFalse(SessionState.COMPLETED.canTransitionTo(SessionState.RUNNING, isLocalUserAction = true))
        assertFalse(SessionState.REJECTED.canTransitionTo(SessionState.APPROVED, isLocalUserAction = true))
        assertFalse(SessionState.CANCELLED.canTransitionTo(SessionState.RUNNING, isLocalUserAction = true))
    }

    @Test
    fun starterTestPlanRoundTripsCleanly() {
        val starter = TestPlanParser.createStarterPlan("com.demo.app")
        val json = TestPlanParser.toJson(starter)
        val parsed = TestPlanParser.parse(json).getOrThrow()
        assertEquals("com.demo.app", parsed.targetPackage)
        assertEquals(starter.steps.size, parsed.steps.size)
        assertEquals(starter.steps.first().action, parsed.steps.first().action)
    }

    @Test
    fun testPlanRejectsUnsupportedActions() {
        val badJson = """
            {
              "plan_version": "1.0",
              "name": "Bad",
              "target_package": "com.demo.app",
              "steps": [{ "step_id": "s1", "action": "EXEC_SHELL_ROOT", "target_description": "bad" }]
            }
        """.trimIndent()
        assertTrue(TestPlanParser.parse(badJson).isFailure)
    }

    @Test
    fun restClientEnforcesHttpsOnly() {
        assertTrue(NexusRestClient.validateHttpsBaseUrl("http://insecure.example.com").isFailure)
        assertTrue(NexusRestClient.validateHttpsBaseUrl("ftp://bad.example.com").isFailure)
        assertTrue(NexusRestClient.validateHttpsBaseUrl("").isFailure)
        val ok = NexusRestClient.validateHttpsBaseUrl("https://nexus.example.workers.dev").getOrThrow()
        assertEquals("https://nexus.example.workers.dev/", ok)
    }

    @Test
    fun reportGeneratorCountsOutcomesAndIncludesLimitations() {
        val session = SessionEntity(
            sessionId = "sess-test1",
            agentId = "gemini-1",
            agentProvider = "GEMINI",
            agentDisplayName = "Gemini Agent",
            apkId = "apk-1",
            apkName = "sample.apk",
            packageName = "com.demo.app",
            apkVersion = "1.2.3",
            apkSha256 = "abc123",
            state = SessionState.COMPLETED.name,
            testObjectives = "Smoke test",
            requestedOperations = "LAUNCH, A11Y",
            requiredPermissions = "Accessibility",
            dataCollectionScope = "Steps",
            maxDurationSec = 120,
            maxActionCount = 10,
            testPlanJson = "{}",
            approvalNote = "Approved",
            expiresAt = 2_000_000L,
            createdAt = 1_000L,
            startedAt = 2_000L,
            completedAt = 5_000L
        )
        val telemetry = DeviceTelemetry(
            manufacturer = "Samsung",
            model = "SM-A146B",
            deviceName = "Galaxy A14 5G",
            androidVersion = "15",
            sdkInt = 35,
            supportedAbis = listOf("arm64-v8a"),
            batteryPercent = 82,
            isCharging = false,
            ramTotalMb = 4096,
            ramAvailableMb = 1850,
            isNetworkConnected = true,
            networkTransport = "Wi-Fi"
        )
        val steps = listOf(
            StepResultEntity(1, "sess-test1", "s1", 1, "LAUNCH_APP", "com.demo.app", "Opens", "PASSED", "OK", 1200, null, null, 2500),
            StepResultEntity(2, "sess-test1", "s2", 2, "TAP", "Missing", "Taps", "FAILED", "Not found", 400, null, null, 3100),
            StepResultEntity(3, "sess-test1", "s3", 3, "CAPTURE_SCREEN", "Shot", "PNG", "SKIPPED", "No consent", 10, null, null, 3200)
        )
        val report = ReportGenerator.generateReport(
            session = session,
            telemetry = telemetry,
            steps = steps,
            diagnostics = emptyList(),
            accessibilityConnected = false,
            mediaProjectionActive = false
        )
        assertEquals(1, report.passedSteps)
        assertEquals(1, report.failedSteps)
        assertEquals(1, report.skippedSteps)
        assertEquals("completed_with_failures", report.status)
        val parsed = JSONObject(report.reportJson)
        assertEquals("1.0", parsed.getString("report_version"))
        assertTrue(parsed.getJSONArray("limitations").length() >= 3)
    }
}
