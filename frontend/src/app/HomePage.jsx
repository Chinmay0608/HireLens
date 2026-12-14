import { useQuery } from '@tanstack/react-query';
import { fetchBackendHealth } from '../services/healthApi.js';
import { StatusBadge } from '../components/ui/StatusBadge.jsx';
import { REVIEW_AGENTS, SYNTHESIZER_AGENT } from '../constants/agents.js';
import { useAuth } from '../features/auth/AuthContext.jsx';

export function HomePage() {
  const { authEnabled, authMode, isLoading: authLoading } = useAuth();
  const { data, isLoading, isError, error, refetch } = useQuery({
    queryKey: ['backend-health'],
    queryFn: fetchBackendHealth,
  });

  // Backend returns HTTP 503 with structured health JSON when MongoDB readiness fails
  const degradedPayload =
    isError && error?.status === 503 && error?.details ? error.details : null;
  const health = data ?? degradedPayload;

  const backendBadge = isLoading
    ? { variant: 'neutral', label: 'Checking...' }
    : data
      ? { variant: 'success', label: data.status || 'UP' }
      : degradedPayload
        ? { variant: 'error', label: 'DEGRADED (503)' }
        : { variant: 'error', label: 'Unreachable' };

  const dbStatus = health?.database?.status ?? 'UNKNOWN';
  const dbVariant =
    dbStatus === 'UP'
      ? 'success'
      : dbStatus === 'NOT_CONFIGURED'
        ? 'warning'
        : health
          ? 'error'
          : 'neutral';

  const dbSummary =
    dbStatus === 'UP'
      ? 'MongoDB readiness ping succeeded.'
      : dbStatus === 'NOT_CONFIGURED'
        ? 'Database URI is not configured in this development session.'
        : dbStatus === 'DOWN' || dbStatus === 'DEGRADED'
          ? 'Database unavailable — readiness checks return HTTP 503.'
          : 'Waiting for backend health check.';

  const authBadge = authLoading
    ? { variant: 'neutral', label: 'Checking...' }
    : authEnabled
      ? { variant: 'success', label: 'JWT Protected' }
      : { variant: 'warning', label: 'Local Dev Mode' };

  return (
    <div className="space-y-8">
      <section className="rounded-2xl border border-slate-800 bg-slate-900/70 p-6 sm:p-8">
        <div className="flex flex-wrap items-center justify-between gap-4">
          <div>
            <p className="text-xs font-semibold uppercase tracking-widest text-indigo-400">
              System Status &amp; Architecture
            </p>
            <h1 className="mt-2 text-2xl font-bold tracking-tight text-white sm:text-3xl">
              HireLens
            </h1>
            <p className="mt-2 max-w-2xl text-sm text-slate-300">
              AI-Powered Multi-Agent Resume Rejection Analyzer combining deterministic structural
              ATS diagnostics, seven independent AI reviewers, weighted scoring, and an
              evidence-grounded Resume Fixer with PDF/DOCX export.
            </p>
          </div>
          <button
            type="button"
            onClick={() => refetch()}
            className="rounded-lg border border-slate-700 bg-slate-800 px-3.5 py-2 text-xs font-medium text-slate-200 transition hover:bg-slate-700"
          >
            Re-check Health
          </button>
        </div>

        <div className="mt-6 grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
          <div className="rounded-xl border border-slate-800 bg-slate-950/60 p-4">
            <p className="text-xs text-slate-400">Backend API</p>
            <div className="mt-2 flex items-center gap-2">
              <StatusBadge variant={backendBadge.variant} label={backendBadge.label} />
            </div>
            <p className="mt-2 text-xs text-slate-400">
              {health?.service
                ? `${health.service} health endpoint responded.`
                : isError
                  ? error?.message || 'Unable to reach backend API.'
                  : 'Checking /api/v1/health'}
            </p>
          </div>

          <div className="rounded-xl border border-slate-800 bg-slate-950/60 p-4">
            <p className="text-xs text-slate-400">MongoDB Readiness</p>
            <div className="mt-2">
              <StatusBadge variant={dbVariant} label={health ? dbStatus : 'Unknown'} />
            </div>
            <p className="mt-2 text-xs text-slate-400">{dbSummary}</p>
          </div>

          <div className="rounded-xl border border-slate-800 bg-slate-950/60 p-4">
            <p className="text-xs text-slate-400">Authentication Mode</p>
            <div className="mt-2">
              <StatusBadge variant={authBadge.variant} label={authBadge.label} />
            </div>
            <p className="mt-2 text-xs text-slate-400">
              {authLoading
                ? 'Detecting authentication policy.'
                : authEnabled
                  ? `Mode: ${authMode || 'JWT'} — per-user data isolation and rate limiting active.`
                  : 'Single-user local development profile (authentication bypassed).'}
            </p>
          </div>

          <div className="rounded-xl border border-slate-800 bg-slate-950/60 p-4">
            <p className="text-xs text-slate-400">Analysis Pipeline</p>
            <div className="mt-2">
              <StatusBadge variant="success" label="7+1 Agents Active" />
            </div>
            <p className="mt-2 text-xs text-slate-400">
              Structural ATS → 7 parallel reviewers with quorum scoring → evidence-grounded Fixer.
            </p>
          </div>
        </div>
      </section>

      <section className="rounded-2xl border border-slate-800 bg-slate-900/50 p-6">
        <h2 className="text-sm font-semibold uppercase tracking-wider text-slate-300">
          Active 7+1 Multi-Agent Architecture
        </h2>
        <div className="mt-4 grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
          {REVIEW_AGENTS.map((agent) => (
            <div
              key={agent.id}
              className="rounded-xl border border-slate-800 bg-slate-950/50 p-3.5"
            >
              <div className="flex items-center justify-between gap-2">
                <p className="text-sm font-medium text-slate-100">{agent.name}</p>
                {agent.critical && (
                  <span className="rounded bg-indigo-500/15 px-1.5 py-0.5 text-[10px] font-medium text-indigo-300">
                    Critical
                  </span>
                )}
              </div>
              <p className="mt-1 text-xs text-slate-400">{agent.focus}</p>
            </div>
          ))}
          <div className="rounded-xl border border-indigo-500/30 bg-indigo-950/20 p-3.5">
            <div className="flex items-center justify-between gap-2">
              <p className="text-sm font-medium text-indigo-200">{SYNTHESIZER_AGENT.name}</p>
              <span className="rounded bg-indigo-500/20 px-1.5 py-0.5 text-[10px] font-medium text-indigo-300">
                Stage 3
              </span>
            </div>
            <p className="mt-1 text-xs text-slate-400">{SYNTHESIZER_AGENT.focus}</p>
          </div>
        </div>
      </section>
    </div>
  );
}
