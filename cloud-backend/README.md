# NEXUS DeviceLab — Cloud Backend (Cloudflare Workers + D1)

This folder provides a ready-to-deploy **₹0 free-tier** HTTPS backend implementing:
- **Universal REST API** (`/api/v1/*`) matching the Android Companion (`NexusApiService.kt`).
- **Remote MCP Server** (`/mcp`, Streamable HTTP JSON-RPC) exposing all 12 `nexus_*` tools for Gemini, Arena.ai, Claude, Cursor, and custom agents.

> Note: The Android app **already has live Firebase Firestore + Google Sign-In cloud sync** built in and connected. Deploy this Cloudflare Worker when you also want external AI coding agents (outside Firebase) to submit APKs and poll sessions over HTTPS REST or MCP.

## Free-Tier Deployment Steps

1. Install dependencies:
   ```bash
   cd cloud-backend
   npm install
   ```
2. Create the free D1 database and copy its `database_id` into `wrangler.toml`:
   ```bash
   npx wrangler d1 create nexus-devicelab
   ```
3. Initialize the schema:
   ```bash
   npm run db:init:remote
   ```
4. Set a strong admin bootstrap secret (never commit it):
   ```bash
   npx wrangler secret put ADMIN_BOOTSTRAP_TOKEN
   ```
5. Deploy to Cloudflare Workers:
   ```bash
   npm run deploy
   ```
   Wrangler prints your HTTPS URL (e.g., `https://nexus-devicelab-backend.<your-subdomain>.workers.dev`).

## Connect Your Android Phone (Galaxy A14 5G)

1. Mint a one-time pairing code (expires in 15 min):
   ```bash
   curl -X POST https://<YOUR-WORKER>/api/v1/admin/pairing-codes \
     -H "Authorization: Bearer <ADMIN_BOOTSTRAP_TOKEN>" \
     -H "Content-Type: application/json" \
     -d '{"label":"Galaxy A14 5G"}'
   ```
2. In **NEXUS Lab** on your phone, open **System**, enter your `https://...workers.dev` URL and the pairing code, then tap **Pair**.

## Issue Scoped Tokens for AI Agents

```bash
curl -X POST https://<YOUR-WORKER>/api/v1/admin/agent-tokens \
  -H "Authorization: Bearer <ADMIN_BOOTSTRAP_TOKEN>" \
  -H "Content-Type: application/json" \
  -d '{"agent_provider":"GEMINI","display_name":"Gemini Agent"}'
```

- Agent tokens **cannot** approve or reject test sessions — only your paired phone can call `POST /api/v1/sessions/:id/approval`.
- Optionally uncomment the `[[r2_buckets]]` block in `wrangler.toml` for larger screenshot uploads (free tier includes 10 GB storage).

## Connect GitHub Actions (Auto-Build → Queue on Phone → PR Report)

1. In your GitHub repo **Settings → Secrets and variables → Actions**, add:
   - `NEXUS_BACKEND_URL` — your deployed `https://...workers.dev` URL
   - `NEXUS_AGENT_TOKEN` — a scoped agent token issued above
2. The workflow at `.github/workflows/nexus-device-test.yml` builds the debug APK, computes SHA-256 + signer fingerprint, publishes a pre-release download asset, and queues a commit-pinned session. Pushing a newer commit on the same repo/package automatically cancels older pending sessions.
3. Optional Worker security & PR feedback secrets:
   ```bash
   npx wrangler secret put GITHUB_TOKEN            # Posts QA pass/fail summaries on PRs
   npx wrangler secret put ALLOWED_SIGNER_SHA256   # Restricts accepted APK signer key(s)
   ```
   If you already created the D1 database before this update, apply the new columns once:
   ```bash
   npx wrangler d1 execute nexus-devicelab --remote --command="ALTER TABLE sessions ADD COLUMN repo TEXT; ALTER TABLE sessions ADD COLUMN commit_sha TEXT; ALTER TABLE sessions ADD COLUMN pr_number INTEGER; ALTER TABLE sessions ADD COLUMN signer_sha256 TEXT;"
   ```
