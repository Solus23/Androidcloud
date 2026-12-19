package com.example.integrations

/**
 * Provider-neutral integration artifacts exported from NEXUS DeviceLab Companion
 * so external AI agents (Gemini, Arena.ai, Claude, Cursor, custom MCP/REST clients)
 * share one unified `/api/v1/` testing contract.
 */
object AgentIntegrationSpecs {

    fun openApiYaml(baseUrl: String): String {
        val server = baseUrl.ifBlank { "https://your-nexus-worker.workers.dev" }.trimEnd('/')
        return """
openapi: 3.1.0
info:
  title: NEXUS DeviceLab Universal REST API
  version: 1.0.0
  description: Universal remote real-device Android testing API for Galaxy A14 5G companion.
servers:
  - url: $server/api/v1
security:
  - bearerAuth: []
components:
  securitySchemes:
    bearerAuth:
      type: http
      scheme: bearer
paths:
  /devices/register:
    post:
      summary: Register physical Android device
  /devices/pair:
    post:
      summary: Pair device using one-time pairing code
  /devices/status:
    get:
      summary: Get device connection & readiness status
  /devices/heartbeat:
    post:
      summary: Submit device telemetry heartbeat
  /devices/{device_id}:
    delete:
      summary: Remove device and revoke credentials
  /apks/upload:
    post:
      summary: Upload APK artifact with SHA-256 metadata
  /apks/{apk_id}:
    get:
      summary: Retrieve APK metadata and signature info
  /apks/{apk_id}/status:
    get:
      summary: Check APK verification & compatibility status
  /sessions:
    post:
      summary: Create test session (enters PENDING_APPROVAL; agents cannot self-approve)
  /sessions/{session_id}:
    get:
      summary: Retrieve test session details
  /sessions/{session_id}/approval:
    get:
      summary: Poll user approval status
    post:
      summary: Device-authenticated user approval/rejection decision
  /sessions/{session_id}/start:
    post:
      summary: Queue approved session for device execution
  /sessions/{session_id}/status:
    get:
      summary: Poll live test execution progress
  /sessions/{session_id}/stop:
    post:
      summary: Request immediate test cancellation
  /sessions/{session_id}/screenshots:
    get:
      summary: Retrieve captured screenshot URLs
  /sessions/{session_id}/diagnostics:
    get:
      summary: Retrieve permitted Android diagnostics
  /sessions/{session_id}/report:
    get:
      summary: Retrieve structured JSON report v1.0
  /devices/{device_id}/commands:
    get:
      summary: Poll queued device commands
  /commands/{command_id}/acknowledge:
    post:
      summary: Acknowledge received command
  /commands/{command_id}/result:
    post:
      summary: Submit command execution result
        """.trimIndent()
    }

    val mcpToolCatalogJson: String = """
{
  "transport": "streamable-http",
  "endpoint": "/mcp",
  "auth": "Authorization: Bearer <agent_token>",
  "tools": [
    "nexus_get_device_status",
    "nexus_register_device",
    "nexus_submit_apk",
    "nexus_inspect_apk",
    "nexus_create_test_session",
    "nexus_get_approval_status",
    "nexus_start_test",
    "nexus_get_test_status",
    "nexus_get_screenshot",
    "nexus_get_diagnostics",
    "nexus_get_test_report",
    "nexus_stop_test"
  ],
  "notes": [
    "Long-running tests are asynchronous: create session -> poll approval -> start -> poll status -> fetch report.",
    "Agents can never approve their own sessions."
  ]
}
    """.trimIndent()

    val geminiFunctionDeclarationsJson: String = """
[
  { "name": "nexus_get_device_status", "description": "Check Galaxy A14 5G connection, battery, ABIs, and permissions." },
  { "name": "nexus_submit_apk", "description": "Upload a built APK with SHA-256 checksum for inspection." },
  { "name": "nexus_inspect_apk", "description": "Retrieve APK metadata, signer fingerprint, and ABI compatibility." },
  { "name": "nexus_create_test_session", "description": "Request a test session with JSON test plan; awaits human approval on phone." },
  { "name": "nexus_get_approval_status", "description": "Check if the phone owner approved or rejected the session." },
  { "name": "nexus_start_test", "description": "Queue an APPROVED session for execution on the device." },
  { "name": "nexus_get_test_status", "description": "Monitor live step execution progress." },
  { "name": "nexus_get_screenshot", "description": "Fetch captured PNG checkpoint evidence." },
  { "name": "nexus_get_diagnostics", "description": "Fetch permitted Android diagnostics and accessibility findings." },
  { "name": "nexus_get_test_report", "description": "Retrieve the final structured JSON v1.0 report." },
  { "name": "nexus_stop_test", "description": "Cancel an active session." }
]
    """.trimIndent()

    fun arenaSetupGuide(baseUrl: String): String {
        val server = baseUrl.ifBlank { "https://your-nexus-worker.workers.dev" }.trimEnd('/')
        return """
Arena.ai Agent Mode — Integration Guide

Path A: Universal REST API (Primary / Reliable)
1. Deploy a free-tier HTTPS backend implementing the OpenAPI 3.1 contract (e.g. Cloudflare Workers + D1).
2. Point this NEXUS Companion to: $server
3. Issue a scoped agent Bearer token for Arena.ai (no device-approval scope).
4. Workflow: Build APK -> POST /apks/upload -> POST /sessions -> Wait for phone approval -> Poll /status -> GET /report & /screenshots -> Fix & resubmit.

Path B: Remote MCP (Streamable HTTP)
Endpoint: $server/mcp
Expose all 12 nexus_* tools with Bearer authentication and async polling.
Note: Verify whether your Arena Agent Mode environment supports custom remote Streamable HTTP MCP servers; retain Path A (REST) as the dependable fallback.
        """.trimIndent()
    }
}
