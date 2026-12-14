# HireLens — AI-Powered Multi-Agent Resume Rejection Analyzer

HireLens evaluates a candidate's resume against a target job description using seven independent AI reviewing perspectives plus an evidence-grounded Resume Fixer synthesizer, backed by deterministic Java scoring, structural ATS analysis, JWT authentication, and per-user abuse protection.

> **Current Status:** Core HireLens (Phases 1–6.1, Milestone 7A) and **HireLens Apply (Phases 1–10)** are complete and verified.  
> See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for the system architecture, scoring specification, and engineering contracts.

---

## Technology Stack

- **Backend:** Java 21 (Virtual Threads), Spring Boot 3.5, Maven Wrapper (`mvnw`), Spring Security + OAuth2 Resource Server (HS256 JWT), Bucket4j, Spring Data MongoDB, Spring Boot Actuator
- **Frontend:** React 19, Vite 6, JavaScript, Tailwind CSS 3, React Router, TanStack Query
- **Database:** MongoDB Atlas (external managed database — not containerized)
- **AI Provider:** Google Gemini Developer API (Google AI Studio API Key) via Spring AI
- **Document Parsing & Export:** Apache PDFBox (`.pdf`) & Apache POI (`.docx`)
- **Production Runtime:** Multi-stage Dockerfiles + Docker Compose + Nginx reverse proxy

---

## Repository Structure

```text
HireLens/
├── .env.example                    # Environment variable template (never commit .env)
├── docker-compose.yml              # Production Compose stack (backend + Nginx frontend)
├── .github/workflows/ci.yml        # GitHub Actions CI (backend, frontend, Docker build)
├── deploy/
│   ├── certs/                      # Mount fullchain.pem + privkey.pem here for HTTPS
│   └── certbot-webroot/            # ACME HTTP-01 challenge webroot
├── docs/
│   └── ARCHITECTURE.md             # Finalized architecture & engineering contracts
├── backend/
│   ├── Dockerfile                  # Multi-stage Java 21 JRE image (non-root user)
│   ├── pom.xml
│   ├── mvnw / mvnw.cmd
│   └── src/main/
│       ├── java/com/hirelens/
│       │   ├── auth/               # Spring Security JWT auth, registration, OwnerContext
│       │   ├── limits/             # Bucket4j rate limits, quotas, concurrency & storage caps
│       │   ├── config/             # CORS, Virtual Threads, MongoDB indexes
│       │   ├── common/             # Liveness/readiness health, CorrelationIdFilter, RFC 7807
│       │   ├── resume/             # PDFBox/POI ingestion, structural ATS, Option B deletion
│       │   ├── analysis/           # 7-agent Virtual-Thread orchestrator, scoring, SSE stream
│       │   ├── agent/              # 7 independent reviewers + anti-fabrication Resume Fixer
│       │   ├── fixer/              # Approval workflow, revision history, PDF/DOCX export
│       │   └── ai/                 # Spring AI Gemini gateway & prompt guardrails
│       └── resources/
│           ├── application.yml
│           ├── application-local.yml
│           └── application-prod.yml
└── frontend/
    ├── Dockerfile                  # Node 22 build + Nginx 1.27 SPA/reverse proxy runtime
    ├── nginx/                      # Nginx HTTP/HTTPS templates, security headers, SSE proxy
    └── src/
        ├── app/                    # App shell, router, providers, System Status
        ├── components/             # Shared layout & UI primitives
        ├── features/               # auth/, upload/, analysis/, fixer/
        └── services/               # Centralized Bearer-aware API client & token storage
```

---

## Local Development

### Prerequisites

- **Java 21 (JDK 21)** with `JAVA_HOME` pointing to JDK 21
- **Node.js 20+** (22 LTS recommended) and **npm 10+**
- **MongoDB Atlas** cluster URI (or local MongoDB) and a Google AI Studio `GEMINI_API_KEY`

### 1. Configure `.env`

```powershell
Copy-Item .env.example .env
```

Never commit `.env` and never place `GEMINI_API_KEY`, `MONGODB_URI`, or `JWT_SECRET` inside `frontend/`.

### 2. Run Backend Locally

**Single-user local development profile** (`hirelens.auth.enabled=false`, generous rate limits):
```powershell
cd backend
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=local"
```

**Local JWT multi-user mode** (set `JWT_SECRET` with at least 32 bytes in `.env` or shell):
```powershell
cd backend
$env:JWT_SECRET = "replace-with-a-random-32-plus-byte-secret-key"
.\mvnw.cmd spring-boot:run
```

### 3. Run Frontend Locally

```powershell
cd frontend
npm install
npm run dev
```

Open `http://localhost:5173`.

### 4. Run Automated Tests

```powershell
# Backend tests + production JAR
cd backend
.\mvnw.cmd clean package

# Frontend tests + production bundle
cd frontend
npm test -- --run
npm run build
```

---

## Production Deployment (Docker Compose + Nginx on VPS)

HireLens is designed to run on a single VPS using Docker Compose with Nginx terminating HTTP/HTTPS and proxying `/api/**` to the Spring Boot container over an internal Docker bridge network (`backend` port `8080` is not published directly to the host). **MongoDB is hosted externally on MongoDB Atlas.**

### Required Production Environment Variables

Configure `.env` on the VPS (with `chmod 600 .env`) before starting Compose:

| Variable | Required | Default | Description |
| :--- | :---: | :--- | :--- |
| `MONGODB_URI` | **Yes** | *(none in `prod`)* | MongoDB Atlas SRV URI (`mongodb+srv://...`) |
| `MONGODB_DATABASE` | No | `hirelens` | Target MongoDB database name |
| `JWT_SECRET` | **Yes** | *(none in `prod`)* | HS256 signing secret, minimum 32 bytes (`openssl rand -base64 48`) |
| `JWT_ISSUER` | No | `hirelens` | Expected JWT `iss` claim |
| `JWT_EXPIRATION_MINUTES` | No | `60` | Access-token TTL in minutes |
| `GEMINI_API_KEY` | **Yes** | *(none in `prod`)* | Google AI Studio Gemini API key (backend only) |
| `GEMINI_MODEL` | No | `gemini-3.1-flash-lite` | Gemini model ID |
| `CORS_ALLOWED_ORIGINS` | **Yes** | *(none in `prod`)* | Exact production origin, e.g. `https://hirelens.example.com` |
| `CORS_ALLOWED_EXTENSION_ORIGINS` | No | *(empty)* | Optional explicit Chrome extension origin(s), e.g. `chrome-extension://<32-char-id>` (wildcards rejected) |
| `HIRELENS_INTERNAL_INGEST_SECRET` | **Yes** | *(none in `prod`)* | Shared HMAC-SHA256 secret (minimum 32 bytes) authenticating `gcc-job-radar` pushes to `/api/internal/v1/apply/discovery/batches` |
| `HIRELENS_INTERNAL_MAX_SKEW_SECONDS` | No | `300` | Replay window (seconds) for signed internal worker timestamps |
| `HIRELENS_MAX_APPLY_AI_DRAFTS_PER_DAY` | No | `30` | Daily per-user quota for HireLens Apply grounded AI answer drafting |
| `SERVER_NAME` | **Required for HTTPS** | `_` (HTTP only) | Explicit production domain, e.g. `hirelens.example.com` (wildcard `_` is rejected when TLS certs are mounted to prevent Host-header redirect poisoning) |
| `HTTP_PORT` / `HTTPS_PORT` | No | `80` / `443` | Host ports bound by Nginx |
| `TLS_CERTS_DIR` | For HTTPS | `./deploy/certs` | Host directory containing `fullchain.pem` and `privkey.pem` |
| `HIRELENS_TRUST_FORWARDED_HEADERS` | No | `true` in `prod` | Trust forwarded IP headers from configured proxy CIDRs |
| `HIRELENS_TRUSTED_PROXY_CIDRS` | No | RFC1918 + loopback | Comma-separated proxy CIDRs permitted to supply forwarded IP headers |
| `HIRELENS_RL_AUTH_REGISTER_CAPACITY` / `WINDOW_SECONDS` | No | `5` / `900` | Per-IP registration rate limit |
| `HIRELENS_RL_AUTH_LOGIN_CAPACITY` / `WINDOW_SECONDS` | No | `10` / `300` | Per-IP login rate limit |
| `HIRELENS_RL_HEALTH_CHECK_CAPACITY` / `WINDOW_SECONDS` | No | `60` / `60` | Per-IP external health-check rate limit (direct loopback Docker probes exempt) |
| `HIRELENS_RL_RESUME_UPLOAD_CAPACITY` / `WINDOW_SECONDS` | No | `10` / `60` | Per-user resume upload rate limit |
| `HIRELENS_RL_ANALYSIS_CREATE_CAPACITY` / `WINDOW_SECONDS` | No | `6` / `60` | Per-user analysis creation rate limit |
| `HIRELENS_RL_FIXER_CREATE_CAPACITY` / `WINDOW_SECONDS` | No | `6` / `60` | Per-user Resume Fixer creation rate limit |
| `HIRELENS_RL_FIXER_PREVIEW_CAPACITY` / `WINDOW_SECONDS` | No | `20` / `60` | Per-user Resume Fixer preview rate limit |
| `HIRELENS_RL_FIXER_EXPORT_CAPACITY` / `WINDOW_SECONDS` | No | `10` / `60` | Per-user Resume Fixer PDF/DOCX export rate limit |
| `HIRELENS_RL_FIXER_MUTATE_CAPACITY` / `WINDOW_SECONDS` | No | `30` / `60` | Per-user Resume Fixer suggestion mutation rate limit |
| `HIRELENS_MAX_ANALYSES_PER_DAY` | No | `20` | Max AI analyses per user per UTC day (durable ledger; immune to cascade deletion) |
| `HIRELENS_MAX_FIXER_SESSIONS_PER_DAY` | No | `15` | Max Resume Fixer sessions per user per UTC day (durable ledger; immune to cascade deletion) |
| `HIRELENS_MAX_CONCURRENT_ANALYSES_PER_USER` | No | `2` | Max concurrent in-flight analyses per user |
| `HIRELENS_MAX_ACTIVE_RESUMES_PER_USER` | No | `10` | Max active resumes stored per user |
| `HIRELENS_MAX_SSE_PER_USER` / `PER_ANALYSIS` | No | `5` / `3` | Max concurrent live SSE progress streams per user and per analysis |
| `HIRELENS_STALE_REAPER_ENABLED` / `SCHEDULING_ENABLED` | No | `true` / `true` | Enable startup and scheduled stale in-flight analysis recovery |
| `HIRELENS_STALE_REAPER_INTERVAL_MS` / `TIMEOUT_MINUTES` | No | `60000` / `10` | Stale analysis sweep cadence (ms) and inactivity timeout (minutes) |

### Startup, Verification, and Shutdown Commands

```bash
# Validate Compose syntax and resolved environment variables
docker compose config --quiet

# Build images and start in detached mode
docker compose up -d --build

# Optional: include the containerized GCC Job Radar discovery worker (apply-worker profile)
docker compose --profile apply-worker up -d --build

# Local development stack with containerized MongoDB + opt-in discovery worker
docker compose -f docker-compose.yml -f docker-compose.local.yml --profile apply-worker up -d --build

# Inspect container health and logs
docker compose ps
docker compose logs -f --tail=100

# Stop containers cleanly (preserves external MongoDB Atlas data)
docker compose down
```

### HireLens Apply Extension & Discovery Worker Setup

- **Scheduled Discovery Worker (`apply-worker` profile):** Runs the hardened non-root `gcc-job-radar` container on internal `hirelens-net` and pushes signed `NormalizedJobBatchV1` batches to `http://hirelens-backend:8080/api/internal/v1/apply/discovery/batches` using `HIRELENS_INTERNAL_INGEST_SECRET`. Public Nginx routes explicitly return `404` for `/api/internal/**`.
- **HireLens Apply Chrome Extension:**
  1. Load `gcc-job-radar/chrome-extension` as an unpacked MV3 extension in Chrome and copy its extension ID.
  2. Add `chrome-extension://<extension-id>` to `CORS_ALLOWED_EXTENSION_ORIGINS` in `.env` and restart the backend.
  3. In HireLens Web UI (`/apply/profile`), open **Browser Extension Connection**, mint a short-lived scoped Extension Access Token (`aud = "hirelens-extension"`), and paste it into the extension Side Panel. Extension tokens can extract jobs, map form schemas, and download bound resumes, but cannot approve drafts, edit profiles, or delete resumes, and can be revoked immediately.

### HTTPS Setup (Let's Encrypt / Certbot)

The frontend Nginx container automatically detects whether `fullchain.pem` and `privkey.pem` are mounted in `/etc/nginx/certs`:
- **Without certificates:** Serves HTTP on port `80` **without** `Strict-Transport-Security` (HSTS).
- **With valid certificates mounted:** Enables port `443` TLS 1.2/1.3, redirects HTTP → HTTPS (`301`), preserves `/.well-known/acme-challenge/` for renewal, and emits `Strict-Transport-Security: max-age=31536000; includeSubDomains`.

Example Certbot workflow on a Linux VPS:
1. Point your domain's DNS `A` record to the VPS public IP and start the stack over HTTP (`SERVER_NAME=hirelens.example.com`).
2. Issue a certificate using the mounted webroot:
   ```bash
   sudo certbot certonly --webroot \
     -w ./deploy/certbot-webroot \
     -d hirelens.example.com
   ```
3. Set `TLS_CERTS_DIR=/etc/letsencrypt/live/hirelens.example.com` (and `CORS_ALLOWED_ORIGINS=https://hirelens.example.com`) in `.env`, then recreate the frontend container:
   ```bash
   docker compose up -d --force-recreate frontend
   ```
4. Configure a renewal deploy hook (`docker compose exec frontend nginx -s reload`) and verify HTTPS and HSTS with `curl -I https://hirelens.example.com`.

---

## Operational Notes

### Health Checks

- **Liveness:** `GET /api/v1/health/live` and `GET /actuator/health/liveness` — returns `200 OK` when the JVM process is alive.
- **Readiness:** `GET /api/v1/health/ready` and `GET /actuator/health/readiness` — pings MongoDB Atlas and returns **HTTP `503 Service Unavailable`** when MongoDB is unreachable. Docker Compose uses `/api/v1/health/ready` to gate Nginx startup.
- **Production Detail Hiding:** In `prod`, `/api/v1/health` omits `javaVersion` and internal thread metadata, and Actuator sets `show-details: never`.

### MongoDB Atlas Network Access & Backups

- **Network Access:** Add the VPS's static outbound IPv4 address to the MongoDB Atlas Project **IP Access List** (avoid `0.0.0.0/0` in production). Ensure outbound TCP port `27017` is allowed by the VPS firewall.
- **Database User:** Use a dedicated Atlas database user scoped only to the `hirelens` database (`readWrite`).
- **Backups:** Enable MongoDB Atlas Continuous Cloud Backups / Scheduled Snapshots (with Point-in-Time Recovery on M10+ clusters) and periodically test restoration into a staging database. Note that candidate Option B privacy deletions scrub or hard-delete data from live collections; align Atlas snapshot retention periods with your privacy policy.

### Privacy Deletion Policy

HireLens supports two explicit user-controlled deletion modes on `DELETE /api/v1/resumes/{id}`:
- **Delete Resume Only (`cascade=false`, default — `PRESERVE_ANALYSES`):** Hard-deletes the `resumes` document (removing raw extracted resume text), strips personal profile/portfolio URLs (`detectedLinks`) from retained `Analysis.resumeSnapshot.structuralAtsReport`, atomically halts any in-flight `PENDING`/`PROCESSING` analyses for that resume, invalidates/scrubs referencing Resume Fixer sessions, and scrubs `resumeArtifactBytes` from unsubmitted HireLens Apply drafts (revoking active approvals, marking them `MANUAL_ACTION_REQUIRED` with `BOUND_RESUME_DELETED`, and logging audit events) while preserving immutable `SubmissionReceipt` proof.
- **Delete All Related Data (`cascade=true` — `CASCADE`):** Permanently hard-deletes the resume, all associated analyses, resume-linked `ai_usage_logs`, Resume Fixer sessions, and unsubmitted HireLens Apply drafts (with their unsubmitted approval snapshots and audit logs), while scrubbing `resumeArtifactBytes`/`resumeId` from submitted records and preserving minimal immutable `SubmissionReceipt` proof and non-PII `daily_usage_counters`.

### Authentication, Logout Revocation & Email-Enumeration Posture

- **Server-side JWT Revocation:** `POST /api/v1/auth/logout` revokes the authenticated access token's `jti` in the MongoDB TTL-indexed `revoked_tokens` collection (auto-purged when `expiresAt` passes); subsequent requests with that Bearer token are rejected with `401 Unauthorized`.
- **Timing Protection & Registration UX:** `POST /api/v1/auth/login` executes a dummy BCrypt cost-12 hash verification when an email is not found to minimize timing side-channels. `POST /api/v1/auth/register` intentionally returns `409 Conflict` for duplicate emails to preserve clear registration UX (protected by Nginx `limit_req` and Bucket4j IP rate limits).
- **Nginx Container Privileges:** `frontend/Dockerfile` uses `nginx:1.27-alpine` with worker processes dropped to `user nginx;` so the master process can read standard root-owned (`0600`) Let's Encrypt / Certbot TLS private keys on a VPS while serving traffic as an unprivileged worker.

### Single-Backend-Replica Limitation

In-memory Caffeine/Bucket4j rate-limit caches (`RateLimitService`), striped per-user locks and active multi-agent execution trackers (`UsageQuotaService`), per-model AI circuit breakers (`ModelCircuitBreaker`), in-process SSE subscribers (`AnalysisProgressBroker`), and the scheduled stale-analysis sweeper (`StaleAnalysisReaper`) operate within a **single JVM instance**. Run **exactly one `backend` replica** per deployment. Horizontal scaling to multiple backend instances requires replacing these in-memory components with shared distributed coordination (e.g., Redis + Bucket4j proxy, distributed SSE pub/sub, and scheduler locks).
