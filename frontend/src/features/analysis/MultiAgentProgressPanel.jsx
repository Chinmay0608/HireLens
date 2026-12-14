import { REVIEW_AGENTS } from '../../constants/agents.js';

const STATUS_BADGE = {
  PENDING: 'border-slate-700 bg-slate-900 text-slate-400',
  RUNNING: 'border-indigo-500/40 bg-indigo-500/15 text-indigo-300',
  COMPLETED: 'border-emerald-500/40 bg-emerald-500/10 text-emerald-300',
  FAILED: 'border-rose-500/40 bg-rose-500/10 text-rose-300',
};

export function MultiAgentProgressPanel({
  analysisStatus,
  agentExecutions,
  transportMode,
  recentEvents,
}) {
  const executions = agentExecutions || {};
  const completedCount = REVIEW_AGENTS.filter(
    (a) => executions[a.id]?.status === 'COMPLETED'
  ).length;
  const failedCount = REVIEW_AGENTS.filter(
    (a) => executions[a.id]?.status === 'FAILED'
  ).length;
  const finishedCount = completedCount + failedCount;
  const pct = Math.round((finishedCount / REVIEW_AGENTS.length) * 100);

  return (
    <section
      role="status"
      className="space-y-5 rounded-xl border border-indigo-500/30 bg-slate-900/70 p-6"
    >
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <div className="flex items-center gap-2">
            <span className="inline-block h-2.5 w-2.5 animate-pulse rounded-full bg-indigo-400" />
            <h2 className="text-base font-semibold text-white">
              Running 7 Independent Review Agents
            </h2>
          </div>
          <p className="mt-1 text-xs text-slate-400">
            Status: <span className="font-medium text-slate-200">{analysisStatus || 'PROCESSING'}</span> ·{' '}
            {completedCount} completed, {failedCount} failed of {REVIEW_AGENTS.length}
          </p>
        </div>

        <span className="rounded-full border border-slate-700 bg-slate-950 px-2.5 py-1 font-mono text-[11px] text-slate-300">
          {transportMode === 'POLLING'
            ? 'Polling Fallback'
            : transportMode === 'RECONNECTING'
              ? 'Reconnecting SSE...'
              : 'Live SSE'}
        </span>
      </div>

      {/* Progress Bar */}
      <div>
        <div className="h-2 w-full overflow-hidden rounded-full bg-slate-800">
          <div
            className="h-full rounded-full bg-indigo-500 transition-all duration-300"
            style={{ width: `${Math.max(8, pct)}%` }}
          />
        </div>
      </div>

      {/* 7 Agents Live Grid */}
      <div className="grid gap-3 sm:grid-cols-2">
        {REVIEW_AGENTS.map((agent) => {
          const exec = executions[agent.id] || { status: 'PENDING' };
          const st = exec.status || 'PENDING';
          return (
            <div
              key={agent.id}
              className="rounded-lg border border-slate-800 bg-slate-950/70 p-3.5"
            >
              <div className="flex items-center justify-between gap-2">
                <div className="flex items-center gap-1.5 min-w-0">
                  <span className="truncate text-xs font-semibold text-slate-100">
                    {agent.name}
                  </span>
                  {agent.critical && (
                    <span className="rounded bg-indigo-500/15 px-1.5 py-0.5 text-[9px] font-medium uppercase text-indigo-300">
                      Critical
                    </span>
                  )}
                </div>
                <span
                  className={`shrink-0 rounded-full border px-2 py-0.5 text-[10px] font-medium ${
                    STATUS_BADGE[st] ?? STATUS_BADGE.PENDING
                  }`}
                >
                  {st}
                </span>
              </div>
              <p className="mt-1 text-[11px] text-slate-400">{agent.focus}</p>
              {exec.score != null && (
                <p className="mt-1.5 font-mono text-[11px] text-emerald-300">
                  Score: {exec.score}/100
                  {exec.durationMs != null ? ` · ${(exec.durationMs / 1000).toFixed(1)}s` : ''}
                </p>
              )}
              {st === 'FAILED' && exec.errorMessage && (
                <p className="mt-1.5 text-[11px] text-rose-300">{exec.errorMessage}</p>
              )}
            </div>
          );
        })}
      </div>

      {recentEvents?.length > 0 && (
        <div className="border-t border-slate-800 pt-3">
          <p className="text-[10px] uppercase tracking-wider text-slate-500">Latest Event</p>
          <p className="mt-0.5 font-mono text-[11px] text-slate-400">
            [{recentEvents[recentEvents.length - 1].eventId}]{' '}
            {recentEvents[recentEvents.length - 1].message}
          </p>
        </div>
      )}
    </section>
  );
}
