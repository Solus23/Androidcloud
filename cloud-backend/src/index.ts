/**
 * NEXUS DeviceLab — Universal REST API (/api/v1/*) & Remote MCP (/mcp)
 * Cloudflare Workers + D1 free-tier backend.
 *
 * Security invariants:
 * - Only SHA-256 hashes of pairing codes, device tokens, and agent tokens are stored in D1.
 * - Constant-time byte comparison is used for all credential checks.
 * - All D1 SQL queries use bound parameters (no string concatenation of user input).
 * - External AI agents can NEVER approve their own test sessions; only a paired
 *   physical device token can call POST /api/v1/sessions/:id/approval.
 */

export interface Env {
  DB: D1Database;
  ARTIFACTS?: R2Bucket;
  ADMIN_BOOTSTRAP_TOKEN?: string;
  GITHUB_TOKEN?: string;
  ALLOWED_SIGNER_SHA256?: string;
  BACKEND_VERSION?: string;
}

type Actor =
  | { kind: "admin"; id: "admin" }
  | { kind: "device"; id: string }
  | { kind: "agent"; id: string; provider: string; displayName: string };

interface SessionRow {
  session_id: string;
  device_id: string;
  apk_id: string | null;
  agent_id: string;
  agent_provider: string;
  agent_display_name: string;
  package_name: string;
  apk_name: string;
  apk_version: string;
  apk_sha256: string;
  download_url: string | null;
  test_objectives: string;
  requested_operations_json: string;
  required_permissions_json: string;
  data_collection_scope: string;
  test_plan_json: string;
  repo: string | null;
  commit_sha: string | null;
  pr_number: number | null;
  signer_sha256: string | null;
  state: string;
  approval_note: string | null;
  max_duration_sec: number;
  max_action_count: number;
  status_message: string | null;
  expires_at: number;
  created_at: number;
  updated_at: number;
}

interface CommandRow {
  command_id: string;
  device_id: string;
  session_id: string | null;
  type: string;
  payload_json: string;
  status: string;
  result_message: string | null;
  created_at: number;
}

interface DeviceRow {
  device_id: string;
  device_name: string;
  model: string;
  android_version: string;
  supported_abis_json: string;
  battery_percent: number;
  is_charging: number;
  ram_available_mb: number;
  network_transport: string;
  accessibility_enabled: number;
  can_install_packages: number;
  media_projection_active: number;
  active_session_id: string | null;
  last_seen_at: number | null;
}

const VALID_SESSION_STATES = new Set([
  "CREATED",
  "PENDING_APPROVAL",
  "APPROVED",
  "REJECTED",
  "QUEUED",
  "INSTALLING",
  "READY",
  "RUNNING",
  "COMPLETED",
  "FAILED",
  "CANCELLED",
  "EXPIRED",
]);

const TERMINAL_STATES = new Set(["REJECTED", "COMPLETED", "FAILED", "CANCELLED", "EXPIRED"]);
const MAX_INLINE_SCREENSHOT_BYTES = 512 * 1024;
const MAX_R2_SCREENSHOT_BYTES = 8 * 1024 * 1024;
const MAX_REPORT_CHARS = 300_000;

const CORS_HEADERS: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, DELETE, OPTIONS",
  "Access-Control-Allow-Headers": "Authorization, Content-Type, X-Nexus-Client, Accept",
};

function json(data: unknown, status = 200): Response {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      ...CORS_HEADERS,
    },
  });
}

function err(message: string, status = 400): Response {
  return json({ ok: false, error: message }, status);
}

function nowMs(): number {
  return Date.now();
}

function randomToken(bytes = 32): string {
  const buf = new Uint8Array(bytes);
  crypto.getRandomValues(buf);
  return Array.from(buf, (b) => b.toString(16).padStart(2, "0")).join("");
}

function randomPairingCode(): string {
  const alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
  const buf = new Uint8Array(8);
  crypto.getRandomValues(buf);
  const chars = Array.from(buf, (b) => alphabet[b % alphabet.length]);
  return `${chars.slice(0, 4).join("")}-${chars.slice(4, 8).join("")}`;
}

function makeId(prefix: string): string {
  return `${prefix}-${randomToken(8)}`;
}

function normalizePairingCode(raw: string): string {
  return raw.trim().toUpperCase().replace(/[^A-Z0-9]/g, "");
}

async function sha256Hex(input: string): Promise<string> {
  const encoded = new TextEncoder().encode(input);
  const digest = await crypto.subtle.digest("SHA-256", encoded);
  return Array.from(new Uint8Array(digest), (b) => b.toString(16).padStart(2, "0")).join("");
}

function timingSafeEqualHex(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) {
    diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  }
  return diff === 0;
}

function safeJsonParse<T>(raw: string | null | undefined, fallback: T): T {
  if (!raw) return fallback;
  try {
    return JSON.parse(raw) as T;
  } catch {
    return fallback;
  }
}

function isValidSafeUrl(raw: string | null | undefined): boolean {
  if (!raw) return false;
  try {
    const parsed = new URL(raw);
    return parsed.protocol === "https:";
  } catch {
    return false;
  }
}

function clampString(value: unknown, max: number, fallback = ""): string {
  if (typeof value !== "string") return fallback;
  return value.trim().slice(0, max);
}

function clampStringArray(value: unknown, maxItems: number, maxLen: number): string[] {
  if (!Array.isArray(value)) return [];
  return value
    .filter((v): v is string => typeof v === "string" && v.trim().length > 0)
    .slice(0, maxItems)
    .map((v) => v.trim().slice(0, maxLen));
}

function bytesToBase64(bytes: Uint8Array): string {
  let binary = "";
  const chunkSize = 0x8000;
  for (let i = 0; i < bytes.length; i += chunkSize) {
    binary += String.fromCharCode(...bytes.subarray(i, i + chunkSize));
  }
  return btoa(binary);
}

function extractBearer(request: Request): string | null {
  const header = request.headers.get("Authorization");
  if (!header) return null;
  const match = /^Bearer\s+(.+)$/i.exec(header.trim());
  return match ? match[1].trim() : null;
}

async function authenticate(request: Request, env: Env): Promise<Actor | null> {
  const token = extractBearer(request);
  if (!token) return null;
  const tokenHash = await sha256Hex(token);

  if (env.ADMIN_BOOTSTRAP_TOKEN && env.ADMIN_BOOTSTRAP_TOKEN.length >= 16) {
    const adminHash = await sha256Hex(env.ADMIN_BOOTSTRAP_TOKEN);
    if (timingSafeEqualHex(tokenHash, adminHash)) {
      return { kind: "admin", id: "admin" };
    }
  }

  const device = await env.DB.prepare(
    "SELECT device_id FROM devices WHERE token_hash = ?1 LIMIT 1"
  )
    .bind(tokenHash)
    .first<{ device_id: string }>();
  if (device) {
    return { kind: "device", id: device.device_id };
  }

  const agent = await env.DB.prepare(
    "SELECT agent_id, agent_provider, display_name FROM agent_tokens WHERE token_hash = ?1 AND revoked_at IS NULL LIMIT 1"
  )
    .bind(tokenHash)
    .first<{ agent_id: string; agent_provider: string; display_name: string }>();
  if (agent) {
    return {
      kind: "agent",
      id: agent.agent_id,
      provider: agent.agent_provider,
      displayName: agent.display_name,
    };
  }

  return null;
}

async function logAudit(
  env: Env,
  actor: Actor,
  action: string,
  targetId: string | null,
  detail: string
): Promise<void> {
  await env.DB.prepare(
    "INSERT INTO audit_logs (actor_type, actor_id, action, target_id, detail, created_at) VALUES (?1, ?2, ?3, ?4, ?5, ?6)"
  )
    .bind(actor.kind, actor.id, action, targetId, detail.slice(0, 500), nowMs())
    .run();
}

async function readJsonBody<T = Record<string, unknown>>(request: Request): Promise<T | null> {
  try {
    return (await request.json()) as T;
  } catch {
    return null;
  }
}

async function handleGetDeviceStatus(env: Env, actor: Actor): Promise<Response> {
  if (actor.kind === "device") {
    const pending = await env.DB.prepare(
      "SELECT COUNT(*) AS cnt FROM sessions WHERE device_id = ?1 AND state IN ('PENDING_APPROVAL', 'APPROVED', 'QUEUED')"
    )
      .bind(actor.id)
      .first<{ cnt: number }>();

    return json({
      status: "online",
      backend_version: env.BACKEND_VERSION ?? "1.0.0",
      device_id: actor.id,
      pending_sessions: pending?.cnt ?? 0,
    });
  }

  const devices = await env.DB.prepare(
    "SELECT device_id, device_name, model, android_version, supported_abis_json, battery_percent, is_charging, ram_available_mb, network_transport, accessibility_enabled, can_install_packages, media_projection_active, active_session_id, last_seen_at FROM devices ORDER BY last_seen_at DESC LIMIT 10"
  ).all<DeviceRow>();

  const rows = (devices.results ?? []).map((d) => ({
    device_id: d.device_id,
    device_name: d.device_name,
    model: d.model,
    android_version: d.android_version,
    supported_abis: safeJsonParse<string[]>(d.supported_abis_json, []),
    battery_percent: d.battery_percent,
    is_charging: d.is_charging === 1,
    ram_available_mb: d.ram_available_mb,
    network_transport: d.network_transport,
    accessibility_enabled: d.accessibility_enabled === 1,
    can_install_packages: d.can_install_packages === 1,
    media_projection_active: d.media_projection_active === 1,
    active_session_id: d.active_session_id,
    last_seen_at: d.last_seen_at,
  }));

  const pending = await env.DB.prepare(
    "SELECT COUNT(*) AS cnt FROM sessions WHERE state IN ('PENDING_APPROVAL', 'APPROVED', 'QUEUED')"
  ).first<{ cnt: number }>();

  return json({
    status: rows.length > 0 ? "online" : "no_devices_paired",
    backend_version: env.BACKEND_VERSION ?? "1.0.0",
    device_id: rows[0]?.device_id ?? null,
    pending_sessions: pending?.cnt ?? 0,
    devices: rows,
  });
}

async function handleCreateSession(
  env: Env,
  actor: Actor,
  body: Record<string, unknown>
): Promise<Response> {
  if (actor.kind === "device") {
    return err("Devices cannot create agent test sessions.", 403);
  }

  let deviceId = clampString(body.device_id, 128);
  if (!deviceId) {
    const first = await env.DB.prepare(
      "SELECT device_id FROM devices ORDER BY last_seen_at DESC LIMIT 1"
    ).first<{ device_id: string }>();
    if (!first) return err("No paired Android device registered yet.", 404);
    deviceId = first.device_id;
  }

  const device = await env.DB.prepare("SELECT device_id FROM devices WHERE device_id = ?1")
    .bind(deviceId)
    .first<{ device_id: string }>();
  if (!device) return err("Target device not found.", 404);

  const apkId = clampString(body.apk_id, 128) || null;
  let packageName = clampString(body.package_name, 200);
  let apkName = clampString(body.apk_name, 200);
  let apkVersion = clampString(body.apk_version, 80);
  let apkSha256 = clampString(body.apk_sha256, 128);
  let downloadUrl = clampString(body.download_url, 1000) || null;
  let signerSha256 = clampString(body.signer_sha256, 128).toLowerCase().replace(/[^0-9a-f]/g, "");

  if (apkId) {
    const apk = await env.DB.prepare(
      "SELECT package_name, apk_name, version_name, sha256, signer_sha256, download_url FROM apks WHERE apk_id = ?1"
    )
      .bind(apkId)
      .first<{
        package_name: string;
        apk_name: string;
        version_name: string;
        sha256: string;
        signer_sha256: string;
        download_url: string | null;
      }>();
    if (!apk) return err("Referenced apk_id not found.", 404);
    packageName = packageName || apk.package_name;
    apkName = apkName || apk.apk_name;
    apkVersion = apkVersion || apk.version_name;
    apkSha256 = apkSha256 || apk.sha256;
    signerSha256 = signerSha256 || (apk.signer_sha256 ?? "").toLowerCase().replace(/[^0-9a-f]/g, "");
    downloadUrl = downloadUrl || apk.download_url;
  }

  if (!packageName) return err("package_name is required.", 400);
  if (downloadUrl && !isValidSafeUrl(downloadUrl)) {
    return err("download_url must be a valid HTTPS URL.", 400);
  }
  if (!isSignerAllowed(env, signerSha256)) {
    return err("APK signer fingerprint is not in ALLOWED_SIGNER_SHA256 allowlist.", 403);
  }

  const repoRaw = clampString(body.repo, 200);
  const repo = /^[A-Za-z0-9_.-]+\/[A-Za-z0-9_.-]+$/.test(repoRaw) ? repoRaw : null;
  const commitShaRaw = clampString(body.commit_sha, 64).toLowerCase();
  const commitSha = /^[0-9a-f]{7,40}$/.test(commitShaRaw) ? commitShaRaw : null;
  const prNumberRaw = Number(body.pr_number);
  const prNumber = Number.isInteger(prNumberRaw) && prNumberRaw > 0 ? prNumberRaw : null;

  const sessionId = makeId("ses");
  const commandId = makeId("cmd");
  const createdAt = nowMs();
  const maxDurationSec = Math.min(3600, Math.max(10, Number(body.max_duration_sec ?? 300) || 300));
  const maxActionCount = Math.min(500, Math.max(1, Number(body.max_action_count ?? 40) || 40));
  const expiresAt = createdAt + 1000 * 60 * 60 * 24; // 24h approval TTL

  const requestedOperations = clampStringArray(body.requested_operations, 20, 80);
  const requiredPermissions = clampStringArray(body.required_permissions, 20, 120);
  const testObjectives = clampString(body.test_objectives, 1000);
  const dataCollectionScope = clampString(
    body.data_collection_scope,
    500,
    "UI screenshots and permitted accessibility diagnostics only"
  );
  const testPlanJson =
    typeof body.test_plan_json === "string"
      ? body.test_plan_json.slice(0, 30_000)
      : JSON.stringify(body.test_plan ?? { steps: [] }).slice(0, 30_000);

  const agentProvider = actor.kind === "agent" ? actor.provider : clampString(body.agent_provider, 40, "ADMIN");
  const agentDisplayName = actor.kind === "agent" ? actor.displayName : clampString(body.agent_display_name, 120, "Admin Client");

  // Auto-cancel superseded queued/pending sessions for the same repo + package on a newer commit
  let supersededCount = 0;
  if (repo && commitSha) {
    const cancelRes = await env.DB.prepare(
      `UPDATE sessions
       SET state = 'CANCELLED', status_message = ?4, updated_at = ?5
       WHERE device_id = ?1 AND repo = ?2 AND package_name = ?3
         AND commit_sha IS NOT NULL AND commit_sha != ?6
         AND state IN ('CREATED', 'PENDING_APPROVAL', 'APPROVED', 'QUEUED')`
    )
      .bind(deviceId, repo, packageName, `Superseded by commit ${commitSha.slice(0, 7)}`, createdAt, commitSha)
      .run();
    supersededCount = cancelRes.meta?.changes ?? 0;
  }

  await env.DB.prepare(
    `INSERT INTO sessions (
      session_id, device_id, apk_id, agent_id, agent_provider, agent_display_name,
      package_name, apk_name, apk_version, apk_sha256, download_url,
      test_objectives, requested_operations_json, required_permissions_json,
      data_collection_scope, test_plan_json, repo, commit_sha, pr_number, signer_sha256,
      state, max_duration_sec, max_action_count, expires_at, created_at, updated_at
    ) VALUES (?1,?2,?3,?4,?5,?6,?7,?8,?9,?10,?11,?12,?13,?14,?15,?16,?17,?18,?19,?20,'PENDING_APPROVAL',?21,?22,?23,?24,?24)`
  )
    .bind(
      sessionId,
      deviceId,
      apkId,
      actor.id,
      agentProvider,
      agentDisplayName,
      packageName,
      apkName,
      apkVersion,
      apkSha256,
      downloadUrl,
      testObjectives,
      JSON.stringify(requestedOperations),
      JSON.stringify(requiredPermissions),
      dataCollectionScope,
      testPlanJson,
      repo,
      commitSha,
      prNumber,
      signerSha256 || null,
      maxDurationSec,
      maxActionCount,
      expiresAt,
      createdAt
    )
    .run();

  const commandPayload = {
    command_id: commandId,
    type: "TEST_SESSION",
    session_id: sessionId,
    apk_id: apkId,
    agent_id: actor.id,
    agent_provider: agentProvider,
    agent_display_name: agentDisplayName,
    package_name: packageName,
    apk_name: apkName,
    apk_version: apkVersion,
    apk_sha256: apkSha256,
    download_url: downloadUrl,
    repo,
    commit_sha: commitSha,
    pr_number: prNumber,
    test_objectives: testObjectives,
    requested_operations: requestedOperations,
    required_permissions: requiredPermissions,
    data_collection_scope: dataCollectionScope,
    test_plan_json: testPlanJson,
    expires_at: expiresAt,
    max_duration_sec: maxDurationSec,
    max_action_count: maxActionCount,
  };

  await env.DB.prepare(
    "INSERT INTO commands (command_id, device_id, session_id, type, payload_json, status, created_at, updated_at) VALUES (?1,?2,?3,?4,?5,'PENDING',?6,?6)"
  )
    .bind(commandId, deviceId, sessionId, "TEST_SESSION", JSON.stringify(commandPayload), createdAt)
    .run();

  await logAudit(
    env,
    actor,
    "SESSION_CREATED",
    sessionId,
    `Created for ${packageName} on ${deviceId}${commitSha ? ` @ ${commitSha.slice(0, 7)}` : ""}${supersededCount > 0 ? ` (cancelled ${supersededCount} older)` : ""}`
  );

  return json(
    {
      ok: true,
      session_id: sessionId,
      command_id: commandId,
      device_id: deviceId,
      repo,
      commit_sha: commitSha,
      pr_number: prNumber,
      superseded_cancelled: supersededCount,
      state: "PENDING_APPROVAL",
      expires_at: expiresAt,
    },
    201
  );
}

function isSignerAllowed(env: Env, signerSha256: string): boolean {
  const raw = env.ALLOWED_SIGNER_SHA256?.trim();
  if (!raw) return true; // Allowlist optional
  const allowed = raw
    .split(",")
    .map((s) => s.trim().toLowerCase().replace(/[^0-9a-f]/g, ""))
    .filter((s) => s.length >= 16);
  if (allowed.length === 0) return true;
  if (!signerSha256) return false;
  return allowed.some((entry) => timingSafeEqualHex(signerSha256, entry));
}

function sanitizeMd(input: unknown, maxLen = 160): string {
  return String(input ?? "")
    .replace(/```/g, "'''")
    .replace(/[\r\n]+/g, " ")
    .trim()
    .slice(0, maxLen);
}

async function postGitHubPrReportComment(
  env: Env,
  session: SessionRow,
  reportRaw: string,
  screenshotCount: number
): Promise<boolean> {
  if (!env.GITHUB_TOKEN || !session.repo || !session.pr_number) return false;
  if (!/^[A-Za-z0-9_.-]+\/[A-Za-z0-9_.-]+$/.test(session.repo)) return false;

  const parsed = safeJsonParse<Record<string, unknown>>(reportRaw, {});
  const summary = (parsed.summary ?? {}) as Record<string, unknown>;
  const device = (parsed.device ?? {}) as Record<string, unknown>;
  const steps = Array.isArray(parsed.steps) ? (parsed.steps as Array<Record<string, unknown>>) : [];
  const failedSteps = steps.filter((s) => s.outcome === "FAILED" || s.outcome === "TIMEOUT");

  const statusLabel = sanitizeMd(summary.status ?? "completed", 40);
  const shortSha = session.commit_sha ? session.commit_sha.slice(0, 7) : "unknown";
  const lines = [
    `### NEXUS DeviceLab — Real-Device Report (\`${shortSha}\`)`,
    `- **Device:** ${sanitizeMd(device.model ?? "Android", 60)} (Android ${sanitizeMd(device.android_version ?? "?", 16)})`,
    `- **Package:** \`${sanitizeMd(session.package_name, 120)}\``,
    `- **Status:** \`${statusLabel}\` — ✅ **${Number(summary.passed ?? 0)} passed**, ❌ **${Number(summary.failed ?? 0)} failed**, ⏭️ **${Number(summary.skipped ?? 0)} skipped**`,
    `- **Screenshots captured:** ${screenshotCount}`,
    `- **Session ID:** \`${sanitizeMd(session.session_id, 64)}\``,
  ];

  if (failedSteps.length > 0) {
    lines.push("", "**Failed / Timed-out Steps:**");
    for (const s of failedSteps.slice(0, 10)) {
      lines.push(`- \`${sanitizeMd(s.step_id, 24)}\` **${sanitizeMd(s.action, 32)}** (${sanitizeMd(s.outcome, 16)}): ${sanitizeMd(s.detail, 200)}`);
    }
  }

  const resp = await fetch(
    `https://api.github.com/repos/${session.repo}/issues/${session.pr_number}/comments`,
    {
      method: "POST",
      headers: {
        Authorization: `Bearer ${env.GITHUB_TOKEN}`,
        Accept: "application/vnd.github+json",
        "User-Agent": "nexus-devicelab-worker/1.0",
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ body: lines.join("\n") }),
    }
  );
  return resp.ok;
}

async function handleQueueApprovedSession(
  env: Env,
  actor: Actor,
  sessionId: string
): Promise<Response> {
  const session = await env.DB.prepare("SELECT * FROM sessions WHERE session_id = ?1")
    .bind(sessionId)
    .first<SessionRow>();
  if (!session) return err("Session not found.", 404);
  if (session.state !== "APPROVED") {
    return err(`Session cannot start from state '${session.state}'. Human device approval is required.`, 409);
  }

  const ts = nowMs();
  const commandId = makeId("cmd");
  const payload = {
    command_id: commandId,
    type: "RUN_TEST_SESSION",
    session_id: session.session_id,
    apk_id: session.apk_id,
    package_name: session.package_name,
    download_url: session.download_url,
    apk_sha256: session.apk_sha256,
    test_plan_json: session.test_plan_json,
    max_duration_sec: session.max_duration_sec,
    max_action_count: session.max_action_count,
  };

  await env.DB.prepare("UPDATE sessions SET state = 'QUEUED', updated_at = ?2 WHERE session_id = ?1")
    .bind(sessionId, ts)
    .run();
  await env.DB.prepare(
    "INSERT INTO commands (command_id, device_id, session_id, type, payload_json, status, created_at, updated_at) VALUES (?1,?2,?3,'RUN_TEST_SESSION',?4,'PENDING',?5,?5)"
  )
    .bind(commandId, session.device_id, sessionId, JSON.stringify(payload), ts)
    .run();

  await logAudit(env, actor, "SESSION_QUEUED", sessionId, "Queued for physical device execution");
  return json({ ok: true, session_id: sessionId, command_id: commandId, state: "QUEUED" });
}

async function handleStopSession(env: Env, actor: Actor, sessionId: string): Promise<Response> {
  const session = await env.DB.prepare("SELECT * FROM sessions WHERE session_id = ?1")
    .bind(sessionId)
    .first<SessionRow>();
  if (!session) return err("Session not found.", 404);
  if (TERMINAL_STATES.has(session.state)) {
    return json({ ok: true, session_id: sessionId, state: session.state });
  }

  const ts = nowMs();
  const commandId = makeId("cmd");
  await env.DB.prepare(
    "UPDATE sessions SET state = 'CANCELLED', status_message = 'Stop requested', updated_at = ?2 WHERE session_id = ?1"
  )
    .bind(sessionId, ts)
    .run();
  await env.DB.prepare(
    "INSERT INTO commands (command_id, device_id, session_id, type, payload_json, status, created_at, updated_at) VALUES (?1,?2,?3,'STOP_SESSION',?4,'PENDING',?5,?5)"
  )
    .bind(
      commandId,
      session.device_id,
      sessionId,
      JSON.stringify({ command_id: commandId, type: "STOP_SESSION", session_id: sessionId }),
      ts
    )
    .run();

  await logAudit(env, actor, "SESSION_STOP_REQUESTED", sessionId, "Stop queued");
  return json({ ok: true, session_id: sessionId, state: "CANCELLED", command_id: commandId });
}

async function handleSubmitApk(
  env: Env,
  actor: Actor,
  body: Record<string, unknown>
): Promise<Response> {
  if (actor.kind === "device") {
    return err("Devices cannot register external APKs via agent upload endpoint.", 403);
  }
  const packageName = clampString(body.package_name, 200);
  const apkName = clampString(body.apk_name, 200, `${packageName || "app"}.apk`);
  const sha256 = clampString(body.sha256, 128).toLowerCase();
  const downloadUrl = clampString(body.download_url, 1000) || null;
  if (!packageName || !sha256 || !/^[0-9a-f]{64}$/.test(sha256)) {
    return err("package_name and valid 64-char hex sha256 are required.", 400);
  }
  if (downloadUrl && !isValidSafeUrl(downloadUrl)) {
    return err("download_url must be a valid HTTPS URL.", 400);
  }
  const signerSha256 = clampString(body.signer_sha256, 128).toLowerCase().replace(/[^0-9a-f]/g, "");
  if (!isSignerAllowed(env, signerSha256)) {
    return err("APK signer fingerprint is not in ALLOWED_SIGNER_SHA256 allowlist.", 403);
  }

  const apkId = makeId("apk");
  const ts = nowMs();
  await env.DB.prepare(
    `INSERT INTO apks (
      apk_id, package_name, apk_name, version_name, sha256, size_bytes,
      download_url, signer_sha256, abi_list_json, status, submitted_by_agent_id,
      created_at, updated_at
    ) VALUES (?1,?2,?3,?4,?5,?6,?7,?8,?9,'VERIFIED_METADATA',?10,?11,?11)`
  )
    .bind(
      apkId,
      packageName,
      apkName,
      clampString(body.version_name, 80),
      sha256,
      Math.max(0, Number(body.size_bytes ?? 0) || 0),
      downloadUrl,
      signerSha256,
      JSON.stringify(clampStringArray(body.abi_list, 8, 32)),
      actor.id,
      ts
    )
    .run();

  await logAudit(env, actor, "APK_REGISTERED", apkId, `${packageName} (${sha256.slice(0, 12)}…)`);
  return json({ ok: true, apk_id: apkId, package_name: packageName, sha256, status: "VERIFIED_METADATA" }, 201);
}

async function handleMcpRequest(request: Request, env: Env, actor: Actor): Promise<Response> {
  const rpc = await readJsonBody<{
    jsonrpc?: string;
    id?: string | number | null;
    method?: string;
    params?: { name?: string; arguments?: Record<string, unknown> };
  }>(request);

  if (!rpc || rpc.jsonrpc !== "2.0" || !rpc.method) {
    return json({ jsonrpc: "2.0", id: rpc?.id ?? null, error: { code: -32600, message: "Invalid JSON-RPC request" } }, 400);
  }

  const reply = (result: unknown) => json({ jsonrpc: "2.0", id: rpc.id ?? null, result });
  const replyErr = (code: number, message: string) =>
    json({ jsonrpc: "2.0", id: rpc.id ?? null, error: { code, message } });

  if (rpc.method === "initialize") {
    return reply({
      protocolVersion: "2024-11-05",
      capabilities: { tools: {} },
      serverInfo: { name: "nexus-devicelab", version: env.BACKEND_VERSION ?? "1.0.0" },
    });
  }

  if (rpc.method === "tools/list") {
    return reply({
      tools: [
        { name: "nexus_get_device_status", description: "Check connected Android device status, battery, ABIs, and permissions.", inputSchema: { type: "object", properties: {} } },
        { name: "nexus_register_device", description: "Create a one-time pairing code (admin token only).", inputSchema: { type: "object", properties: { label: { type: "string" } } } },
        { name: "nexus_submit_apk", description: "Register an APK artifact with SHA-256 and HTTPS download URL.", inputSchema: { type: "object", required: ["package_name", "sha256"], properties: { package_name: { type: "string" }, apk_name: { type: "string" }, version_name: { type: "string" }, sha256: { type: "string" }, download_url: { type: "string" }, size_bytes: { type: "number" } } } },
        { name: "nexus_inspect_apk", description: "Retrieve registered APK metadata and SHA-256.", inputSchema: { type: "object", required: ["apk_id"], properties: { apk_id: { type: "string" } } } },
        { name: "nexus_create_test_session", description: "Create a test session (enters PENDING_APPROVAL; phone owner must approve).", inputSchema: { type: "object", required: ["package_name"], properties: { device_id: { type: "string" }, apk_id: { type: "string" }, package_name: { type: "string" }, test_objectives: { type: "string" }, test_plan_json: { type: "string" }, max_duration_sec: { type: "number" }, max_action_count: { type: "number" } } } },
        { name: "nexus_get_approval_status", description: "Poll whether the phone owner approved or rejected a session.", inputSchema: { type: "object", required: ["session_id"], properties: { session_id: { type: "string" } } } },
        { name: "nexus_start_test", description: "Queue an APPROVED session for device execution.", inputSchema: { type: "object", required: ["session_id"], properties: { session_id: { type: "string" } } } },
        { name: "nexus_get_test_status", description: "Check live test execution state and message.", inputSchema: { type: "object", required: ["session_id"], properties: { session_id: { type: "string" } } } },
        { name: "nexus_get_screenshot", description: "List captured screenshots for a session.", inputSchema: { type: "object", required: ["session_id"], properties: { session_id: { type: "string" } } } },
        { name: "nexus_get_diagnostics", description: "Fetch permitted diagnostics from a session report.", inputSchema: { type: "object", required: ["session_id"], properties: { session_id: { type: "string" } } } },
        { name: "nexus_get_test_report", description: "Retrieve the structured JSON v1.0 report.", inputSchema: { type: "object", required: ["session_id"], properties: { session_id: { type: "string" } } } },
        { name: "nexus_stop_test", description: "Cancel an active session.", inputSchema: { type: "object", required: ["session_id"], properties: { session_id: { type: "string" } } } },
      ],
    });
  }

  if (rpc.method !== "tools/call") {
    return replyErr(-32601, `Method '${rpc.method}' not found`);
  }

  const name = rpc.params?.name;
  const args = rpc.params?.arguments ?? {};
  const wrap = async (resp: Response) => {
    const text = await resp.text();
    return reply({ content: [{ type: "text", text }], isError: !resp.ok });
  };

  switch (name) {
    case "nexus_get_device_status":
      return wrap(await handleGetDeviceStatus(env, actor));
    case "nexus_register_device": {
      if (actor.kind !== "admin") return wrap(err("Admin token required to mint pairing codes.", 403));
      const code = randomPairingCode();
      const ts = nowMs();
      await env.DB.prepare(
        "INSERT INTO pairing_codes (code_hash, label, created_by, expires_at, created_at) VALUES (?1,?2,?3,?4,?5)"
      )
        .bind(await sha256Hex(normalizePairingCode(code)), clampString(args.label, 80, "Galaxy A14 5G"), actor.id, ts + 15 * 60 * 1000, ts)
        .run();
      return wrap(json({ ok: true, pairing_code: code, expires_in_sec: 900 }));
    }
    case "nexus_submit_apk":
      return wrap(await handleSubmitApk(env, actor, args));
    case "nexus_inspect_apk": {
      const apk = await env.DB.prepare("SELECT * FROM apks WHERE apk_id = ?1")
        .bind(clampString(args.apk_id, 128))
        .first();
      return wrap(apk ? json(apk) : err("APK not found.", 404));
    }
    case "nexus_create_test_session":
      return wrap(await handleCreateSession(env, actor, args));
    case "nexus_get_approval_status":
    case "nexus_get_test_status": {
      const s = await env.DB.prepare(
        "SELECT session_id, state, approval_note, status_message, updated_at FROM sessions WHERE session_id = ?1"
      )
        .bind(clampString(args.session_id, 128))
        .first();
      return wrap(s ? json(s) : err("Session not found.", 404));
    }
    case "nexus_start_test":
      return wrap(await handleQueueApprovedSession(env, actor, clampString(args.session_id, 128)));
    case "nexus_get_screenshot": {
      const shots = await env.DB.prepare(
        "SELECT screenshot_id, filename, content_type, size_bytes, created_at FROM screenshots WHERE session_id = ?1 ORDER BY created_at ASC"
      )
        .bind(clampString(args.session_id, 128))
        .all();
      return wrap(json({ screenshots: shots.results ?? [] }));
    }
    case "nexus_get_diagnostics":
    case "nexus_get_test_report": {
      const rep = await env.DB.prepare("SELECT session_id, report_json, created_at FROM reports WHERE session_id = ?1")
        .bind(clampString(args.session_id, 128))
        .first<{ session_id: string; report_json: string; created_at: number }>();
      return wrap(rep ? json({ session_id: rep.session_id, report: safeJsonParse(rep.report_json, {}), created_at: rep.created_at }) : err("Report not found.", 404));
    }
    case "nexus_stop_test":
      return wrap(await handleStopSession(env, actor, clampString(args.session_id, 128)));
    default:
      return replyErr(-32602, `Unknown tool '${name}'`);
  }
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: CORS_HEADERS });
    }

    const url = new URL(request.url);
    const path = url.pathname.replace(/\/+$/, "") || "/";
    const method = request.method.toUpperCase();

    try {
      // Public health check
      if (method === "GET" && (path === "/" || path === "/health")) {
        return json({
          ok: true,
          service: "NEXUS DeviceLab Universal Backend",
          version: env.BACKEND_VERSION ?? "1.0.0",
          endpoints: ["/api/v1/*", "/mcp"],
        });
      }

      // Unauthenticated pairing exchange (protected by single-use expiring pairing code)
      if (method === "POST" && path === "/api/v1/devices/pair") {
        const body = await readJsonBody(request);
        if (!body) return err("Invalid JSON body.", 400);
        const deviceId = clampString(body.device_id, 128);
        const pairingCode = normalizePairingCode(clampString(body.pairing_code, 32));
        const deviceName = clampString(body.device_name, 120, "Android Companion");
        const model = clampString(body.model, 120, "Unknown");
        const androidVersion = clampString(body.android_version, 40, "15");
        const abis = clampStringArray(body.supported_abis, 8, 32);
        if (!deviceId || !pairingCode) {
          return err("device_id and pairing_code are required.", 400);
        }

        const codeHash = await sha256Hex(pairingCode);
        const ts = nowMs();
        const codeRow = await env.DB.prepare(
          "SELECT code_hash, expires_at, used_at FROM pairing_codes WHERE code_hash = ?1"
        )
          .bind(codeHash)
          .first<{ code_hash: string; expires_at: number; used_at: number | null }>();

        if (!codeRow || codeRow.used_at !== null || codeRow.expires_at < ts) {
          return err("Invalid or expired pairing code.", 401);
        }

        const accessToken = randomToken(32);
        const tokenHash = await sha256Hex(accessToken);

        await env.DB.prepare(
          "UPDATE pairing_codes SET used_at = ?2, used_by_device_id = ?3 WHERE code_hash = ?1"
        )
          .bind(codeHash, ts, deviceId)
          .run();

        await env.DB.prepare(
          `INSERT INTO devices (
            device_id, device_name, model, android_version, supported_abis_json,
            token_hash, last_seen_at, created_at, updated_at
          ) VALUES (?1,?2,?3,?4,?5,?6,?7,?7,?7)
          ON CONFLICT(device_id) DO UPDATE SET
            device_name = excluded.device_name,
            model = excluded.model,
            android_version = excluded.android_version,
            supported_abis_json = excluded.supported_abis_json,
            token_hash = excluded.token_hash,
            last_seen_at = excluded.last_seen_at,
            updated_at = excluded.updated_at`
        )
          .bind(deviceId, deviceName, model, androidVersion, JSON.stringify(abis), tokenHash, ts)
          .run();

        await logAudit(env, { kind: "device", id: deviceId }, "DEVICE_PAIRED", deviceId, model);
        return json({ device_id: deviceId, access_token: accessToken, status: "paired" });
      }

      // All remaining endpoints require a valid Bearer token
      const actor = await authenticate(request, env);
      if (!actor) {
        return err("Missing or invalid Bearer token.", 401);
      }

      // Remote Streamable HTTP MCP endpoint
      if (method === "POST" && path === "/mcp") {
        return handleMcpRequest(request, env, actor);
      }

      // Admin bootstrap endpoints for issuing one-time pairing codes and scoped agent tokens
      if (method === "POST" && path === "/api/v1/admin/pairing-codes") {
        if (actor.kind !== "admin") return err("Admin token required.", 403);
        const body = (await readJsonBody(request)) ?? {};
        const code = randomPairingCode();
        const ttlSec = Math.min(3600, Math.max(60, Number(body.ttl_sec ?? 900) || 900));
        const ts = nowMs();
        await env.DB.prepare(
          "INSERT INTO pairing_codes (code_hash, label, created_by, expires_at, created_at) VALUES (?1,?2,?3,?4,?5)"
        )
          .bind(await sha256Hex(normalizePairingCode(code)), clampString(body.label, 80, "Galaxy A14 5G"), actor.id, ts + ttlSec * 1000, ts)
          .run();
        return json({ ok: true, pairing_code: code, expires_at: ts + ttlSec * 1000 }, 201);
      }

      if (method === "POST" && path === "/api/v1/admin/agent-tokens") {
        if (actor.kind !== "admin") return err("Admin token required.", 403);
        const body = await readJsonBody(request);
        if (!body) return err("Invalid JSON body.", 400);
        const agentProvider = clampString(body.agent_provider, 40, "CUSTOM").toUpperCase();
        const displayName = clampString(body.display_name, 120, agentProvider);
        const agentId = makeId("agt");
        const token = `nxs_${randomToken(28)}`;
        await env.DB.prepare(
          "INSERT INTO agent_tokens (token_hash, agent_id, agent_provider, display_name, created_at) VALUES (?1,?2,?3,?4,?5)"
        )
          .bind(await sha256Hex(token), agentId, agentProvider, displayName, nowMs())
          .run();
        await logAudit(env, actor, "AGENT_TOKEN_ISSUED", agentId, `${agentProvider}: ${displayName}`);
        return json({ ok: true, agent_id: agentId, agent_provider: agentProvider, display_name: displayName, access_token: token }, 201);
      }

      // Device endpoints
      if (method === "POST" && path === "/api/v1/devices/register") {
        const body = await readJsonBody(request);
        if (!body) return err("Invalid JSON body.", 400);
        const deviceId = clampString(body.device_id, 128);
        if (actor.kind === "device" && actor.id !== deviceId) {
          return err("Device token cannot modify another device.", 403);
        }
        const ts = nowMs();
        await env.DB.prepare(
          "UPDATE devices SET device_name = ?2, model = ?3, android_version = ?4, supported_abis_json = ?5, updated_at = ?6 WHERE device_id = ?1"
        )
          .bind(
            deviceId,
            clampString(body.device_name, 120, "Android"),
            clampString(body.model, 120, "Android"),
            clampString(body.android_version, 40, "15"),
            JSON.stringify(clampStringArray(body.supported_abis, 8, 32)),
            ts
          )
          .run();
        return json({ ok: true, message: "Device metadata updated" });
      }

      if (method === "GET" && path === "/api/v1/devices/status") {
        return handleGetDeviceStatus(env, actor);
      }

      if (method === "POST" && path === "/api/v1/devices/heartbeat") {
        if (actor.kind !== "device") return err("Device token required.", 403);
        const body = await readJsonBody(request);
        if (!body) return err("Invalid JSON body.", 400);
        const ts = nowMs();
        await env.DB.prepare(
          `UPDATE devices SET
            battery_percent = ?2,
            is_charging = ?3,
            ram_available_mb = ?4,
            network_transport = ?5,
            accessibility_enabled = ?6,
            can_install_packages = ?7,
            media_projection_active = ?8,
            active_session_id = ?9,
            last_seen_at = ?10,
            updated_at = ?10
          WHERE device_id = ?1`
        )
          .bind(
            actor.id,
            Math.max(-1, Math.min(100, Number(body.battery_percent ?? -1) || -1)),
            body.is_charging ? 1 : 0,
            Math.max(0, Number(body.ram_available_mb ?? 0) || 0),
            clampString(body.network_transport, 40, "unknown"),
            body.accessibility_enabled ? 1 : 0,
            body.can_install_packages ? 1 : 0,
            body.media_projection_active ? 1 : 0,
            clampString(body.active_session_id, 128) || null,
            ts
          )
          .run();
        return json({ ok: true, message: "Heartbeat recorded" });
      }

      const deleteDeviceMatch = /^\/api\/v1\/devices\/([^/]+)$/.exec(path);
      if (method === "DELETE" && deleteDeviceMatch) {
        const deviceId = decodeURIComponent(deleteDeviceMatch[1]);
        if (actor.kind === "agent") return err("Agents cannot remove paired devices.", 403);
        if (actor.kind === "device" && actor.id !== deviceId) return err("Forbidden.", 403);
        await env.DB.prepare("DELETE FROM devices WHERE device_id = ?1").bind(deviceId).run();
        await logAudit(env, actor, "DEVICE_REMOVED", deviceId, "Device revoked");
        return json({ ok: true, message: "Device removed" });
      }

      // Command queue
      const pollCmdMatch = /^\/api\/v1\/devices\/([^/]+)\/commands$/.exec(path);
      if (method === "GET" && pollCmdMatch) {
        const deviceId = decodeURIComponent(pollCmdMatch[1]);
        if (actor.kind !== "admin" && (actor.kind !== "device" || actor.id !== deviceId)) {
          return err("Forbidden.", 403);
        }
        const rows = await env.DB.prepare(
          "SELECT command_id, device_id, session_id, type, payload_json, status, result_message, created_at FROM commands WHERE device_id = ?1 AND status IN ('PENDING','ACKNOWLEDGED') ORDER BY created_at ASC LIMIT 25"
        )
          .bind(deviceId)
          .all<CommandRow>();
        return json((rows.results ?? []).map((r) => safeJsonParse(r.payload_json, { command_id: r.command_id, type: r.type, session_id: r.session_id })));
      }

      const cmdAckMatch = /^\/api\/v1\/commands\/([^/]+)\/acknowledge$/.exec(path);
      if (method === "POST" && cmdAckMatch) {
        if (actor.kind !== "device") return err("Device token required.", 403);
        const commandId = decodeURIComponent(cmdAckMatch[1]);
        await env.DB.prepare(
          "UPDATE commands SET status = 'ACKNOWLEDGED', updated_at = ?3 WHERE command_id = ?1 AND device_id = ?2"
        )
          .bind(commandId, actor.id, nowMs())
          .run();
        return json({ ok: true });
      }

      const cmdResMatch = /^\/api\/v1\/commands\/([^/]+)\/result$/.exec(path);
      if (method === "POST" && cmdResMatch) {
        if (actor.kind !== "device") return err("Device token required.", 403);
        const commandId = decodeURIComponent(cmdResMatch[1]);
        const body = (await readJsonBody(request)) ?? {};
        await env.DB.prepare(
          "UPDATE commands SET status = ?3, result_message = ?4, updated_at = ?5 WHERE command_id = ?1 AND device_id = ?2"
        )
          .bind(
            commandId,
            actor.id,
            clampString(body.status, 40, "COMPLETED"),
            clampString(body.message, 500),
            nowMs()
          )
          .run();
        return json({ ok: true });
      }

      // APK metadata
      if (method === "POST" && path === "/api/v1/apks/upload") {
        const body = await readJsonBody(request);
        if (!body) return err("Invalid JSON body.", 400);
        return handleSubmitApk(env, actor, body);
      }

      const apkStatusMatch = /^\/api\/v1\/apks\/([^/]+)\/status$/.exec(path);
      if (method === "GET" && apkStatusMatch) {
        const apk = await env.DB.prepare(
          "SELECT apk_id, package_name, sha256, status, updated_at FROM apks WHERE apk_id = ?1"
        )
          .bind(decodeURIComponent(apkStatusMatch[1]))
          .first();
        return apk ? json(apk) : err("APK not found.", 404);
      }

      const apkMatch = /^\/api\/v1\/apks\/([^/]+)$/.exec(path);
      if (method === "GET" && apkMatch) {
        const apk = await env.DB.prepare("SELECT * FROM apks WHERE apk_id = ?1")
          .bind(decodeURIComponent(apkMatch[1]))
          .first();
        return apk ? json(apk) : err("APK not found.", 404);
      }

      // Sessions
      if (method === "POST" && path === "/api/v1/sessions") {
        const body = await readJsonBody(request);
        if (!body) return err("Invalid JSON body.", 400);
        return handleCreateSession(env, actor, body);
      }

      const approvalMatch = /^\/api\/v1\/sessions\/([^/]+)\/approval$/.exec(path);
      if (approvalMatch) {
        const sessionId = decodeURIComponent(approvalMatch[1]);
        if (method === "GET") {
          const s = await env.DB.prepare(
            "SELECT session_id, state, approval_note, approved_at, expires_at FROM sessions WHERE session_id = ?1"
          )
            .bind(sessionId)
            .first();
          return s ? json(s) : err("Session not found.", 404);
        }
        if (method === "POST") {
          // CRITICAL: Only a paired physical device can approve/reject a session.
          if (actor.kind !== "device") {
            return err("Forbidden: agents cannot approve or reject their own test sessions.", 403);
          }
          const body = await readJsonBody(request);
          if (!body) return err("Invalid JSON body.", 400);
          const session = await env.DB.prepare("SELECT session_id, device_id, state FROM sessions WHERE session_id = ?1")
            .bind(sessionId)
            .first<{ session_id: string; device_id: string; state: string }>();
          if (!session) return err("Session not found.", 404);
          if (session.device_id !== actor.id) return err("Session belongs to a different device.", 403);
          if (TERMINAL_STATES.has(session.state)) {
            return err(`Session already in terminal state '${session.state}'.`, 409);
          }
          const approved = Boolean(body.approved);
          const nextState = approved ? "APPROVED" : "REJECTED";
          const note = clampString(body.note, 500) || null;
          const ts = nowMs();
          await env.DB.prepare(
            "UPDATE sessions SET state = ?2, approval_note = ?3, approved_by_device_id = ?4, approved_at = ?5, updated_at = ?5 WHERE session_id = ?1"
          )
            .bind(sessionId, nextState, note, actor.id, ts)
            .run();
          await logAudit(env, actor, approved ? "SESSION_APPROVED" : "SESSION_REJECTED", sessionId, note ?? "");
          return json({ ok: true, session_id: sessionId, state: nextState });
        }
      }

      const startMatch = /^\/api\/v1\/sessions\/([^/]+)\/start$/.exec(path);
      if (method === "POST" && startMatch) {
        return handleQueueApprovedSession(env, actor, decodeURIComponent(startMatch[1]));
      }

      const stopMatch = /^\/api\/v1\/sessions\/([^/]+)\/stop$/.exec(path);
      if (method === "POST" && stopMatch) {
        return handleStopSession(env, actor, decodeURIComponent(stopMatch[1]));
      }

      const statusMatch = /^\/api\/v1\/sessions\/([^/]+)\/status$/.exec(path);
      if (statusMatch) {
        const sessionId = decodeURIComponent(statusMatch[1]);
        if (method === "GET") {
          const s = await env.DB.prepare(
            "SELECT session_id, state, status_message, updated_at FROM sessions WHERE session_id = ?1"
          )
            .bind(sessionId)
            .first();
          return s ? json(s) : err("Session not found.", 404);
        }
        if (method === "POST") {
          if (actor.kind !== "device") return err("Device token required.", 403);
          const body = await readJsonBody(request);
          if (!body) return err("Invalid JSON body.", 400);
          const state = clampString(body.status, 40).toUpperCase();
          if (!VALID_SESSION_STATES.has(state)) return err("Invalid session state.", 400);
          const existing = await env.DB.prepare(
            "SELECT device_id, state FROM sessions WHERE session_id = ?1"
          )
            .bind(sessionId)
            .first<{ device_id: string; state: string }>();
          if (!existing) return err("Session not found.", 404);
          if (existing.device_id !== actor.id) return err("Forbidden.", 403);
          await env.DB.prepare(
            "UPDATE sessions SET state = ?2, status_message = ?3, updated_at = ?4 WHERE session_id = ?1"
          )
            .bind(sessionId, state, clampString(body.message, 500) || null, nowMs())
            .run();
          return json({ ok: true, session_id: sessionId, state });
        }
      }

      const reportMatch = /^\/api\/v1\/sessions\/([^/]+)\/report$/.exec(path);
      if (reportMatch) {
        const sessionId = decodeURIComponent(reportMatch[1]);
        if (method === "GET") {
          const rep = await env.DB.prepare(
            "SELECT session_id, report_json, created_at FROM reports WHERE session_id = ?1"
          )
            .bind(sessionId)
            .first<{ session_id: string; report_json: string; created_at: number }>();
          return rep ? json(safeJsonParse(rep.report_json, {})) : err("Report not found.", 404);
        }
        if (method === "POST") {
          if (actor.kind !== "device") return err("Device token required.", 403);
          const raw = await request.text();
          if (raw.length > MAX_REPORT_CHARS) return err("Report payload exceeds size limit.", 413);
          try {
            JSON.parse(raw);
          } catch {
            return err("Report body must be valid JSON.", 400);
          }
          await env.DB.prepare(
            "INSERT INTO reports (session_id, report_json, created_at) VALUES (?1, ?2, ?3) ON CONFLICT(session_id) DO NOTHING"
          )
            .bind(sessionId, raw, nowMs())
            .run();
          await logAudit(env, actor, "REPORT_UPLOADED", sessionId, `${raw.length} bytes`);

          // Best-effort GitHub PR comment callback when linked to a pull request & GITHUB_TOKEN is set
          let githubCommentPosted = false;
          try {
            const session = await env.DB.prepare("SELECT * FROM sessions WHERE session_id = ?1")
              .bind(sessionId)
              .first<SessionRow>();
            if (session && session.repo && session.pr_number) {
              const shots = await env.DB.prepare(
                "SELECT COUNT(*) AS cnt FROM screenshots WHERE session_id = ?1"
              )
                .bind(sessionId)
                .first<{ cnt: number }>();
              githubCommentPosted = await postGitHubPrReportComment(
                env,
                session,
                raw,
                shots?.cnt ?? 0
              );
            }
          } catch {
            githubCommentPosted = false;
          }

          return json({ ok: true, session_id: sessionId, github_comment_posted: githubCommentPosted });
        }
      }

      const diagMatch = /^\/api\/v1\/sessions\/([^/]+)\/diagnostics$/.exec(path);
      if (method === "GET" && diagMatch) {
        const sessionId = decodeURIComponent(diagMatch[1]);
        const rep = await env.DB.prepare("SELECT report_json FROM reports WHERE session_id = ?1")
          .bind(sessionId)
          .first<{ report_json: string }>();
        if (!rep) return err("Diagnostics not yet available.", 404);
        const parsed = safeJsonParse<Record<string, unknown>>(rep.report_json, {});
        return json({
          session_id: sessionId,
          diagnostics: parsed.diagnostics ?? parsed.findings ?? [],
          limitations: parsed.limitations ?? [],
        });
      }

      const screenshotItemMatch = /^\/api\/v1\/sessions\/([^/]+)\/screenshots\/([^/]+)$/.exec(path);
      if (method === "GET" && screenshotItemMatch) {
        const sessionId = decodeURIComponent(screenshotItemMatch[1]);
        const screenshotId = decodeURIComponent(screenshotItemMatch[2]);
        const row = await env.DB.prepare(
          "SELECT filename, content_type, r2_key, data_base64 FROM screenshots WHERE session_id = ?1 AND screenshot_id = ?2 LIMIT 1"
        )
          .bind(sessionId, screenshotId)
          .first<{ filename: string; content_type: string; r2_key: string | null; data_base64: string | null }>();
        if (!row) return err("Screenshot not found.", 404);
        if (row.r2_key && env.ARTIFACTS) {
          const obj = await env.ARTIFACTS.get(row.r2_key);
          if (!obj) return err("Screenshot artifact missing.", 404);
          return new Response(obj.body, {
            headers: {
              "Content-Type": row.content_type,
              "Content-Disposition": `inline; filename="${row.filename}"`,
              "Cache-Control": "private, max-age=300",
              ...CORS_HEADERS,
            },
          });
        }
        if (row.data_base64) {
          const bin = atob(row.data_base64);
          const bytes = new Uint8Array(bin.length);
          for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
          return new Response(bytes, {
            headers: {
              "Content-Type": row.content_type,
              "Content-Disposition": `inline; filename="${row.filename}"`,
              "Cache-Control": "private, max-age=300",
              ...CORS_HEADERS,
            },
          });
        }
        return err("Screenshot content unavailable.", 404);
      }

      const screenshotMatch = /^\/api\/v1\/sessions\/([^/]+)\/screenshots$/.exec(path);
      if (screenshotMatch) {
        const sessionId = decodeURIComponent(screenshotMatch[1]);
        if (method === "GET") {
          const rows = await env.DB.prepare(
            "SELECT screenshot_id, filename, content_type, size_bytes, created_at FROM screenshots WHERE session_id = ?1 ORDER BY created_at ASC"
          )
            .bind(sessionId)
            .all();
          return json({ session_id: sessionId, screenshots: rows.results ?? [] });
        }
        if (method === "POST") {
          if (actor.kind !== "device") return err("Device token required.", 403);
          const form = await request.formData();
          const file = form.get("file");
          if (!(file instanceof File)) return err("Multipart field 'file' is required.", 400);
          const bytes = new Uint8Array(await file.arrayBuffer());
          const screenshotId = makeId("img");
          const safeName = clampString(file.name, 120, `${screenshotId}.png`).replace(/[^a-zA-Z0-9._-]/g, "_");
          const contentType = file.type.startsWith("image/") ? file.type : "image/png";

          if (env.ARTIFACTS) {
            if (bytes.byteLength > MAX_R2_SCREENSHOT_BYTES) return err("Screenshot exceeds 8 MB limit.", 413);
            const r2Key = `sessions/${sessionId}/${screenshotId}_${safeName}`;
            await env.ARTIFACTS.put(r2Key, bytes, { httpMetadata: { contentType } });
            await env.DB.prepare(
              "INSERT INTO screenshots (screenshot_id, session_id, filename, content_type, size_bytes, r2_key, created_at) VALUES (?1,?2,?3,?4,?5,?6,?7)"
            )
              .bind(screenshotId, sessionId, safeName, contentType, bytes.byteLength, r2Key, nowMs())
              .run();
          } else {
            if (bytes.byteLength > MAX_INLINE_SCREENSHOT_BYTES) {
              return err("Inline D1 screenshot exceeds 512 KB limit; bind an R2 bucket (ARTIFACTS) for larger captures.", 413);
            }
            await env.DB.prepare(
              "INSERT INTO screenshots (screenshot_id, session_id, filename, content_type, size_bytes, data_base64, created_at) VALUES (?1,?2,?3,?4,?5,?6,?7)"
            )
              .bind(screenshotId, sessionId, safeName, contentType, bytes.byteLength, bytesToBase64(bytes), nowMs())
              .run();
          }
          return json({ ok: true, screenshot_id: screenshotId, size_bytes: bytes.byteLength }, 201);
        }
      }

      const sessionMatch = /^\/api\/v1\/sessions\/([^/]+)$/.exec(path);
      if (method === "GET" && sessionMatch) {
        const s = await env.DB.prepare("SELECT * FROM sessions WHERE session_id = ?1")
          .bind(decodeURIComponent(sessionMatch[1]))
          .first<SessionRow>();
        return s ? json(s) : err("Session not found.", 404);
      }

      return err(`Route not found: ${method} ${path}`, 404);
    } catch {
      return err("Internal server error.", 500);
    }
  },
};
