# HireLens — Finalized System Architecture

This document records the finalized architectural blueprint and engineering specifications governing Phases 1–6 of **HireLens — AI-Powered Multi-Agent Resume Rejection Analyzer**.

---

## 1. Technology Stack & Deployment Posture

- **Frontend:** React + Vite + JavaScript + Tailwind CSS (strictly JavaScript; React Router + TanStack Query).
- **Backend:** Java 21 (Virtual Threads enabled) + Spring Boot 3 + Maven (Modular Monolith).
- **Database:** MongoDB Atlas + Spring Data MongoDB.
- **AI Layer:** Google Gemini Developer API (Google AI Studio API Key via `GEMINI_API_KEY` env var; default model `gemini-3.1-flash-lite` overrideable via `GEMINI_MODEL`) + Spring AI `1.1.8` isolated behind an internal `AiGateway` (`GeminiAiGateway`).
- **Document Parsing:** Apache PDFBox (`.pdf`) + Apache POI (`.docx`).
- **Access Model:** Local single-user MVP (`OwnerContext` defaults to `local-default-user`); Spring Security stateless JWT authentication, ownership enforcement, and cascading account deletion activated in Phase 6 prior to public deployment.
- **Deferred (Post-MVP):** Redis Pub/Sub, distributed queues, advanced quota/billing management, and multi-instance SSE orchestration.

---

## 2. Multi-Agent Pipeline (7 Independent Reviewers + 1 Synthesizer)

### Stage 1 — Parallel Independent Reviewers (Java 21 Virtual Threads)
All seven reviewers execute concurrently in isolation with an in-process concurrency bulkhead, per-agent timeout, and bounded transient retries:

1. **ATS Gatekeeper** *(Critical)* — Structural parseability + JD keyword/semantic alignment.
2. **Recruiter** — First impression, clarity, and scannability.
3. **Hiring Manager** *(Critical)* — Experience depth, achievements, and role suitability.
4. **Technical Lead** *(Critical)* — Technical skills, architecture, and project rigor.
5. **Competitive Benchmark Agent** — Evaluates against role-specific expectations and typical hiring-bar benchmarks derived from the JD and seniority level. Strictly prohibited from inventing real competitor profiles, named people, or fictional candidate data.
6. **CEO Agent** — Business impact, ownership, and leadership signal.
7. **HR Agent** — Communication clarity, credibility, and professionalism.

### Stage 2 — Deterministic Scoring, Fit Classification & Conflict Detection (Pure Java)
All quantitative calculations run deterministically in Java; Gemini provides qualitative evaluations and verbatim evidence.

#### Default Agent Weights (100% Total)
| Agent | Default Weight | Critical Reviewer |
| :--- | :---: | :---: |
| Hiring Manager | 22% | Yes |
| Technical Lead | 22% | Yes |
| ATS Gatekeeper *(composite)* | 18% | Yes |
| Recruiter | 12% | No |
| Competitive Benchmark | 12% | No |
| CEO | 8% | No |
| HR | 6% | No |

- **Composite ATS Gatekeeper Score:** `0.35 * DeterministicStructuralScore + 0.65 * GeminiAtsAlignmentScore`.
- **Fit Classification:**
  - `STRONG_MATCH`: `80–100` (requires ATS Final >= 55 and Hiring Manager >= 65; otherwise capped with explicit `classificationCapReason`)
  - `GOOD_MATCH`: `65–79` (requires ATS Final >= 45; otherwise capped to `PARTIAL_MATCH` with reason)
  - `PARTIAL_MATCH`: `45–64`
  - `WEAK_MATCH`: `0–44`
- **Conflict Detection:** Flags cross-agent divergence when `maxScore - minScore >= 25` or when Hiring/Technical reviewers diverge sharply from ATS/Recruiter presentation scores.

### Stage 3 — Resume Fixer (Factual-Integrity Synthesizer)
- Consolidates feedback, deduplicates overlapping points, reconciles cross-agent conflicts, and prioritizes improvements.
- **Zero Fabrication Rule:** Never invents skills, employment, titles, dates, education, certifications, or numeric metrics.
- **Strict Two-Bucket Output:**
  - `verifiedRewrites[]`: Fact-preserving rewrites of existing resume content, each validated against a verbatim `originalExcerpt` from the source resume.
  - `candidateVerificationPrompts[]`: Unverified gap suggestions or missing-metric prompts explicitly kept separate for candidate confirmation.
- **Candidate Approval Gate:** Rewritten resume content cannot be exported until the candidate explicitly reviews and approves each selected change in the UI.

---

## 3. Finalized Engineering Specifications

### 3.1 Partial Agent Failure & Provisional Reliability
- **Minimum Quorum:** At least **5 of 7** reviewers must succeed to complete an analysis; fewer than 5 marks the analysis `FAILED`.
- **Critical Reviewer Rule:** If **ATS Gatekeeper**, **Hiring Manager**, or **Technical Lead** is unavailable/failed, the analysis **must be marked `PROVISIONAL`** (even if quorum >= 5/7 is met).
- **Transparent Presentation:** When `PROVISIONAL`, the system does not present the fit classification as fully reliable. The report explicitly lists missing reviewers, their redistributed weight, and their impact on classification confidence, and offers targeted single-agent retry.

### 3.2 SSE Reliability, Event Ordering & Recovery
- Every progress event carries a **unique, monotonically increasing `eventId`** (e.g., `<analysisId>:<sequence>`).
- Current execution status for the analysis and each of the 7+1 agents (along with latest sequence number) is **persisted in MongoDB** as each transition occurs.
- **No Silent Event Loss:** When a client subscribes to `/api/v1/analyses/{id}/stream` (including after analysis execution has already started or after a reconnect using `Last-Event-ID`), the server immediately hydrates the client with the latest persisted state snapshot / missed state transitions from MongoDB before streaming live updates.
- **Polling Fallback:** `GET /api/v1/analyses/{id}/status` remains permanently available as a lightweight fallback if SSE is interrupted or unsupported.

### 3.3 Resume Deletion Policy
- **Default Deletion (`DELETE /api/v1/resumes/{id}`):**
  - Permanently deletes the `resumes` document and its stored `extractedText` to honor the user's deletion request.
  - Preserves the integrity of completed `analyses` referencing that resume by retaining a lightweight non-sensitive `resumeSnapshot` (`originalFileName`, `contentHash`, `structuralAtsReport`, `resumeDeleted: true`, `resumeDeletedAt`) on the analysis record—preventing broken reports or dangling references.
- **Explicit Cascade (`DELETE /api/v1/resumes/{id}?cascade=true`):**
  - Deletes the `resumes` document **and** all referencing `analyses` and associated `ai_usage_logs`.
- **Pre-Public Account Deletion (Phase 6):**
  - `DELETE /api/v1/account` hard-deletes the user profile plus all owned resumes, analyses, and usage logs.

### 3.4 Configurable, Non-Punitive Structural ATS Scoring
- **No Universal One-Page Bias:** Length evaluation is configurable and seniority-aware (e.g., 1 page for early-career, 1–2 pages for mid-level, 2–3 pages for senior/staff/leadership roles). Reasonable multi-page resumes are never penalized merely for exceeding one page.
- **No Penalty for Optional Contact Details:** Only basic contactability is checked; missing optional details (street address, photo, secondary social links, portfolio URLs for non-portfolio roles) never incur deductions.
- **Configurable & Transparent Breakdown:** Every structural rule weight and threshold is externalized in configuration (`application.yml`). The resulting `structuralAtsReport` lists every individual component (`name`, `earnedPoints`, `maxPoints`, `status`, `deductionReason`) so every point lost is explicitly explained.

### 3.5 Security Guardrails
- `GEMINI_API_KEY` and `MONGODB_URI` remain strictly in backend environment variables and are never sent to the frontend.
- All uploaded files undergo size limits, allowlist checks (`.pdf`, `.docx`), magic-byte validation, and parser bounds.
- Both resume and job description texts are treated as **untrusted input** (sanitized, length-bounded, and isolated inside explicit prompt delimiters with anti-injection instructions).
- Ownership scoping via `OwnerContext` is embedded from Phase 1 and enforced with JWT authentication in Phase 6 prior to public deployment.

### 3.6 Independent Review Agent Contracts (Phase 4)
All seven independent review agents (`ATS_GATEKEEPER`, `RECRUITER`, `HIRING_MANAGER`, `TECHNICAL_LEAD`, `COMPETITIVE_BENCHMARK`, `CEO`, `HR`) share:
- Strict execution independence (each receives only the original resume text, job description, and role/structural context — never another agent's conclusions).
- Reusable `AiGateway` + `AgentPromptBuilder` (separating system guardrails from untrusted `<UNTRUSTED_RESUME_TEXT>` / `<UNTRUSTED_JOB_DESCRIPTION>` blocks).
- Dedicated typed input/output records, externalized `prompts/v1/*.st` templates, and per-agent output validators powered by `ResumeEvidenceGrounder`:
  - Validates score & confidence bounds (`0–100`), required fields, and verbatim resume grounding for every `resumeEvidence` excerpt (rejecting unsupported strengths or fabricated quotes).
  - **Technical Lead:** Additionally verifies every `verifiedTechnologies[].resumeEvidence` excerpt against the source resume.
  - **Competitive Benchmark:** Enforces non-empty `explicitAssumptionsAndEstimates`, non-blank `benchmarkDisclaimer`, and rejects fabricated applicant-pool or market statistics.
  - **HR:** Enforces non-discrimination guardrails prohibiting inference or evaluation of protected personal characteristics.
