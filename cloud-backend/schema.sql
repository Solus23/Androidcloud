-- NEXUS DeviceLab — Cloudflare D1 (SQLite) Schema
-- Free-tier friendly relational storage for physical device registration,
-- scoped Bearer token auth (SHA-256 hashed only), APK metadata, sessions,
-- command queue, screenshots metadata, reports v1.0, and audit logs.

PRAGMA foreign_keys = ON;

CREATE TABLE IF NOT EXISTS devices (
    device_id TEXT PRIMARY KEY,
    device_name TEXT NOT NULL,
    model TEXT NOT NULL,
    android_version TEXT NOT NULL,
    supported_abis_json TEXT NOT NULL DEFAULT '[]',
    token_hash TEXT NOT NULL,
    battery_percent INTEGER DEFAULT -1,
    is_charging INTEGER DEFAULT 0,
    ram_available_mb INTEGER DEFAULT 0,
    network_transport TEXT DEFAULT 'unknown',
    accessibility_enabled INTEGER DEFAULT 0,
    can_install_packages INTEGER DEFAULT 0,
    media_projection_active INTEGER DEFAULT 0,
    active_session_id TEXT,
    last_seen_at INTEGER,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS pairing_codes (
    code_hash TEXT PRIMARY KEY,
    label TEXT,
    created_by TEXT NOT NULL,
    expires_at INTEGER NOT NULL,
    used_at INTEGER,
    used_by_device_id TEXT,
    created_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS agent_tokens (
    token_hash TEXT PRIMARY KEY,
    agent_id TEXT NOT NULL,
    agent_provider TEXT NOT NULL,
    display_name TEXT NOT NULL,
    revoked_at INTEGER,
    created_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS apks (
    apk_id TEXT PRIMARY KEY,
    package_name TEXT NOT NULL,
    apk_name TEXT NOT NULL,
    version_name TEXT DEFAULT '',
    sha256 TEXT NOT NULL,
    size_bytes INTEGER DEFAULT 0,
    download_url TEXT,
    signer_sha256 TEXT DEFAULT '',
    abi_list_json TEXT DEFAULT '[]',
    status TEXT NOT NULL DEFAULT 'REGISTERED',
    submitted_by_agent_id TEXT NOT NULL,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS sessions (
    session_id TEXT PRIMARY KEY,
    device_id TEXT NOT NULL,
    apk_id TEXT,
    agent_id TEXT NOT NULL,
    agent_provider TEXT NOT NULL,
    agent_display_name TEXT NOT NULL,
    package_name TEXT NOT NULL,
    apk_name TEXT DEFAULT '',
    apk_version TEXT DEFAULT '',
    apk_sha256 TEXT DEFAULT '',
    download_url TEXT,
    test_objectives TEXT DEFAULT '',
    requested_operations_json TEXT DEFAULT '[]',
    required_permissions_json TEXT DEFAULT '[]',
    data_collection_scope TEXT DEFAULT '',
    test_plan_json TEXT DEFAULT '{}',
    repo TEXT,
    commit_sha TEXT,
    pr_number INTEGER,
    signer_sha256 TEXT,
    state TEXT NOT NULL DEFAULT 'PENDING_APPROVAL',
    approval_note TEXT,
    approved_by_device_id TEXT,
    approved_at INTEGER,
    max_duration_sec INTEGER NOT NULL DEFAULT 300,
    max_action_count INTEGER NOT NULL DEFAULT 40,
    status_message TEXT,
    expires_at INTEGER NOT NULL,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_sessions_device_state ON sessions(device_id, state);
CREATE INDEX IF NOT EXISTS idx_sessions_repo_pkg_state ON sessions(repo, package_name, state);
CREATE INDEX IF NOT EXISTS idx_sessions_created_at ON sessions(created_at DESC);

CREATE TABLE IF NOT EXISTS commands (
    command_id TEXT PRIMARY KEY,
    device_id TEXT NOT NULL,
    session_id TEXT,
    type TEXT NOT NULL,
    payload_json TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'PENDING',
    result_message TEXT,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_commands_device_status ON commands(device_id, status);

CREATE TABLE IF NOT EXISTS screenshots (
    screenshot_id TEXT PRIMARY KEY,
    session_id TEXT NOT NULL,
    filename TEXT NOT NULL,
    content_type TEXT NOT NULL DEFAULT 'image/png',
    size_bytes INTEGER NOT NULL,
    r2_key TEXT,
    data_base64 TEXT,
    created_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_screenshots_session ON screenshots(session_id, created_at ASC);

CREATE TABLE IF NOT EXISTS reports (
    session_id TEXT PRIMARY KEY,
    report_json TEXT NOT NULL,
    created_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS audit_logs (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    actor_type TEXT NOT NULL,
    actor_id TEXT NOT NULL,
    action TEXT NOT NULL,
    target_id TEXT,
    detail TEXT,
    created_at INTEGER NOT NULL
);
