package com.example.engine

import com.example.core.DeviceTelemetry
import com.example.data.local.DiagnosticEntity
import com.example.data.local.ReportEntity
import com.example.data.local.SessionEntity
import com.example.data.local.StepResultEntity
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/**
 * Generates authentic structured JSON reports matching NEXUS DeviceLab schema v1.0.
 * Never fabricates passed steps or hides platform restrictions.
 */
object ReportGenerator {

    private fun isoUtc(epochMs: Long?): String {
        if (epochMs == null || epochMs <= 0L) return ""
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date(epochMs))
    }

    fun generateReport(
        session: SessionEntity,
        telemetry: DeviceTelemetry,
        steps: List<StepResultEntity>,
        diagnostics: List<DiagnosticEntity>,
        accessibilityConnected: Boolean,
        mediaProjectionActive: Boolean
    ): ReportEntity {
        val passed = steps.count { it.outcome == "PASSED" }
        val failed = steps.count { it.outcome == "FAILED" || it.outcome == "TIMEOUT" }
        val skipped = steps.count { it.outcome == "SKIPPED" || it.outcome == "STOPPED" }
        val screenshots = steps.mapNotNull { it.screenshotPath }.distinct()

        val status = when {
            steps.any { it.outcome == "STOPPED" } -> "cancelled"
            failed > 0 -> "completed_with_failures"
            passed > 0 -> "completed"
            else -> "failed"
        }

        val limitations = buildList {
            add("Unprivileged Android app cannot read system-wide logcat or other apps' private storage.")
            if (!accessibilityConnected) {
                add("AccessibilityService was not enabled during execution; UI node checks/gestures were skipped or unavailable.")
            }
            if (!mediaProjectionActive && screenshots.isEmpty()) {
                add("MediaProjection consent was inactive; visual screenshots were not captured.")
            }
            add("Custom OpenGL/game canvases and FLAG_SECURE screens cannot be inspected via Accessibility or MediaProjection.")
        }

        val stepsArray = JSONArray().apply {
            steps.forEach { s ->
                put(
                    JSONObject().apply {
                        put("step_id", s.stepId)
                        put("order", s.stepOrder)
                        put("action", s.action)
                        put("target_description", s.targetDescription)
                        put("expected_result", s.expectedResult)
                        put("outcome", s.outcome)
                        put("detail", s.detail)
                        put("duration_ms", s.durationMs)
                        if (!s.screenshotPath.isNullOrBlank()) put("screenshot_path", s.screenshotPath)
                        if (!s.accessibilityAudit.isNullOrBlank()) put("accessibility_audit", s.accessibilityAudit)
                        put("executed_at", isoUtc(s.executedAt))
                    }
                )
            }
        }

        val diagArray = JSONArray().apply {
            diagnostics.forEach { d ->
                put(
                    JSONObject().apply {
                        put("category", d.category)
                        put("severity", d.severity)
                        put("message", d.message)
                        put("recorded_at", isoUtc(d.recordedAt))
                    }
                )
            }
        }

        val json = JSONObject().apply {
            put("report_version", "1.0")
            put("session_id", session.sessionId)
            put("agent", JSONObject().apply {
                put("agent_id", session.agentId)
                put("provider", session.agentProvider)
                put("display_name", session.agentDisplayName)
            })
            put("device", JSONObject().apply {
                put("manufacturer", telemetry.manufacturer)
                put("model", telemetry.model)
                put("android_version", telemetry.androidVersion)
                put("sdk_int", telemetry.sdkInt)
                put("supported_abis", JSONArray(telemetry.supportedAbis))
                put("battery_percent", telemetry.batteryPercent)
                put("ram_available_mb", telemetry.ramAvailableMb)
                put("network_transport", telemetry.networkTransport)
            })
            put("apk", JSONObject().apply {
                put("package_name", session.packageName)
                put("version", session.apkVersion)
                put("sha256", session.apkSha256)
            })
            put("summary", JSONObject().apply {
                put("status", status)
                put("total_steps", steps.size)
                put("passed", passed)
                put("failed", failed)
                put("skipped", skipped)
            })
            put("steps", stepsArray)
            put("screenshots", JSONArray(screenshots))
            put("diagnostics", diagArray)
            put("limitations", JSONArray(limitations))
            put("started_at", isoUtc(session.startedAt))
            put("completed_at", isoUtc(session.completedAt ?: System.currentTimeMillis()))
        }.toString(2)

        return ReportEntity(
            reportId = "rep-${UUID.randomUUID().toString().take(8)}",
            sessionId = session.sessionId,
            packageName = session.packageName,
            status = status,
            totalSteps = steps.size,
            passedSteps = passed,
            failedSteps = failed,
            skippedSteps = skipped,
            screenshotCount = screenshots.size,
            reportJson = json,
            uploadedToBackend = false,
            generatedAt = System.currentTimeMillis()
        )
    }
}
