import { useEffect } from 'react';
import { useQuery } from '@tanstack/react-query';
import { getApplyJobDetail } from './api/applyJobsApi.js';
import { SalaryStatusBadge } from './SalaryStatusBadge.jsx';

const ELIGIBILITY_STYLES = {
  ELIGIBLE: {
    label: 'Eligible',
    pillClass: 'border-emerald-500/40 bg-emerald-950/50 text-emerald-200',
  },
  NEEDS_MANUAL_REVIEW: {
    label: 'Needs Manual Review',
    pillClass: 'border-amber-500/40 bg-amber-950/50 text-amber-200',
  },
  INELIGIBLE: {
    label: 'Ineligible',
    pillClass: 'border-rose-500/40 bg-rose-950/50 text-rose-200',
  },
};

export function JobDetailDrawer({
  jobId,
  onClose,
  onPrepare,
  onShortlist,
  onDismiss,
  onRestore,
  mutatingJobId,
}) {
  const detailQuery = useQuery({
    queryKey: ['apply-job-detail', jobId],
    queryFn: () => getApplyJobDetail(jobId),
    enabled: Boolean(jobId),
  });

  useEffect(() => {
    if (!jobId) return undefined;
    function handleKeyDown(event) {
      if (event.key === 'Escape') {
        onClose();
      }
    }
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [jobId, onClose]);

  if (!jobId) return null;

  const job = detailQuery.data;
  const isBusy = mutatingJobId === jobId;
  const eligStyle = job ? ELIGIBILITY_STYLES[job.eligibilityStatus] : null;

  return (
    <div
      className="fixed inset-0 z-50 flex justify-end bg-slate-950/75 backdrop-blur-sm"
      role="dialog"
      aria-modal="true"
      aria-label="Job evaluation details"
      onClick={(e) => {
        if (e.target === e.currentTarget) {
          onClose();
        }
      }}
    >
      <div className="flex h-full w-full max-w-2xl flex-col border-l border-slate-800 bg-slate-950 text-slate-100 shadow-2xl">
        {/* Header */}
        <div className="flex items-start justify-between gap-4 border-b border-slate-800 px-6 py-4">
          <div className="min-w-0">
            <p className="text-xs font-medium uppercase tracking-wider text-indigo-300">
              {job?.company || 'Loading company…'}
            </p>
            <h2 className="mt-0.5 truncate text-lg font-semibold text-white">
              {job?.title || 'Loading job details…'}
            </h2>
            {job && (
              <div className="mt-2 flex flex-wrap items-center gap-2 text-xs text-slate-400">
                {Array.isArray(job.locations) && job.locations.length > 0 && (
                  <span>{job.locations.join(' · ')}</span>
                )}
                {job.workplaceType && (
                  <span className="rounded-md border border-slate-700 bg-slate-900 px-2 py-0.5 text-[11px] font-medium text-slate-200">
                    {job.workplaceType}
                  </span>
                )}
                {job.provider && (
                  <span className="rounded-md border border-slate-800 bg-slate-900/80 px-2 py-0.5 text-[11px] text-slate-400">
                    {job.provider}
                  </span>
                )}
                {job.publishedAt && <span>Published: {job.publishedAt}</span>}
                {job.applicationDeadline && <span>Deadline: {job.applicationDeadline}</span>}
              </div>
            )}
          </div>

          <button
            type="button"
            onClick={onClose}
            aria-label="Close job details"
            className="rounded-lg border border-slate-700 bg-slate-900 px-2.5 py-1.5 text-xs font-medium text-slate-300 transition hover:bg-slate-800 hover:text-white"
          >
            Close
          </button>
        </div>

        {/* Body */}
        <div className="flex-1 space-y-5 overflow-y-auto px-6 py-5">
          {detailQuery.isLoading && (
            <div className="rounded-xl border border-slate-800 bg-slate-900/60 p-6 text-center text-sm text-slate-400">
              Loading full job evaluation and description…
            </div>
          )}

          {detailQuery.isError && (
            <div
              role="alert"
              className="rounded-xl border border-rose-500/30 bg-rose-950/30 p-4 text-sm text-rose-200"
            >
              {detailQuery.error?.message || 'Failed to load job details.'}
            </div>
          )}

          {job && (
            <>
              {/* Action bar */}
              <div className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-slate-800 bg-slate-900/60 p-3.5">
                <div className="flex flex-wrap items-center gap-2">
                  <span className="inline-flex items-center rounded-full border border-indigo-500/40 bg-indigo-950/50 px-2.5 py-0.5 text-xs font-semibold text-indigo-200">
                    Fit Score: {job.fitScore}/100
                  </span>
                  {eligStyle && (
                    <span
                      className={`inline-flex items-center rounded-full border px-2.5 py-0.5 text-xs font-medium ${eligStyle.pillClass}`}
                    >
                      {eligStyle.label}
                    </span>
                  )}
                  <span className="rounded-full border border-slate-700 bg-slate-950 px-2.5 py-0.5 text-[11px] font-medium text-slate-300">
                    Status: {job.workflowStatus}
                  </span>
                </div>

                <div className="flex flex-wrap items-center gap-2">
                  {typeof onPrepare === 'function' && (
                    <button
                      type="button"
                      onClick={() =>
                        onPrepare({
                          jobId: job.jobId,
                          company: job.company,
                          title: job.title,
                        })
                      }
                      className="rounded-lg bg-indigo-600 px-3 py-1.5 text-xs font-semibold text-white transition hover:bg-indigo-500"
                    >
                      Prepare Application
                    </button>
                  )}
                  {job.canonicalApplyUrl && (
                    <a
                      href={job.canonicalApplyUrl}
                      target="_blank"
                      rel="noopener noreferrer"
                      className="rounded-lg border border-slate-700 bg-slate-900 px-3 py-1.5 text-xs font-medium text-slate-200 transition hover:border-slate-500 hover:bg-slate-800"
                    >
                      Open Original Posting ↗
                    </a>
                  )}
                  {job.workflowStatus !== 'SHORTLISTED' && (
                    <button
                      type="button"
                      disabled={isBusy}
                      onClick={() => onShortlist(job.jobId)}
                      className="rounded-lg bg-emerald-600 px-3 py-1.5 text-xs font-semibold text-white transition hover:bg-emerald-500 disabled:opacity-50"
                    >
                      Shortlist
                    </button>
                  )}
                  {job.workflowStatus === 'DISMISSED' || job.workflowStatus === 'SHORTLISTED' ? (
                    <button
                      type="button"
                      disabled={isBusy}
                      onClick={() => onRestore(job.jobId)}
                      className="rounded-lg border border-slate-700 bg-slate-900 px-3 py-1.5 text-xs font-medium text-slate-200 transition hover:bg-slate-800 disabled:opacity-50"
                    >
                      {job.workflowStatus === 'DISMISSED' ? 'Restore' : 'Move to Evaluated'}
                    </button>
                  ) : null}
                  {job.workflowStatus !== 'DISMISSED' && (
                    <button
                      type="button"
                      disabled={isBusy}
                      onClick={() => onDismiss(job.jobId)}
                      className="rounded-lg border border-rose-500/40 bg-rose-950/40 px-3 py-1.5 text-xs font-medium text-rose-200 transition hover:bg-rose-900/50 disabled:opacity-50"
                    >
                      Dismiss
                    </button>
                  )}
                </div>
              </div>

              {/* Compensation Evidence */}
              <section className="rounded-xl border border-slate-800 bg-slate-900/50 p-4 space-y-2.5">
                <h3 className="text-xs font-semibold uppercase tracking-wider text-slate-400">
                  Compensation Classification & Evidence
                </h3>
                <SalaryStatusBadge
                  classification={job.salaryClassification}
                  parsedMinInrLpa={job.parsedMinInrLpa}
                  parsedMaxInrLpa={job.parsedMaxInrLpa}
                  evidenceSnippets={job.salaryEvidenceSnippets}
                />
                {job.salaryExplanation && (
                  <p className="text-xs text-slate-300">{job.salaryExplanation}</p>
                )}
                {job.salaryClassification === 'UNDISCLOSED' && (
                  <p className="rounded-lg border border-amber-500/30 bg-amber-950/30 px-3 py-2 text-xs text-amber-200">
                    No salary figure was disclosed in this posting. HireLens never guesses or
                    infers that undisclosed roles meet ₹10 LPA—verify compensation manually before
                    applying.
                  </p>
                )}
                {Array.isArray(job.salaryEvidenceSnippets) &&
                  job.salaryEvidenceSnippets.length > 0 && (
                    <div className="space-y-1">
                      <p className="text-[11px] font-medium text-slate-400">
                        Matched Compensation Snippets
                      </p>
                      <ul className="space-y-1">
                        {job.salaryEvidenceSnippets.map((snippet, idx) => (
                          <li
                            key={`${snippet}-${idx}`}
                            className="rounded-md border border-slate-800 bg-slate-950/80 px-2.5 py-1.5 font-mono text-xs text-slate-200"
                          >
                            {snippet}
                          </li>
                        ))}
                      </ul>
                    </div>
                  )}
              </section>

              {/* Eligibility Reason Trace */}
              <section className="rounded-xl border border-slate-800 bg-slate-900/50 p-4 space-y-2.5">
                <h3 className="text-xs font-semibold uppercase tracking-wider text-slate-400">
                  Eligibility Trace
                </h3>
                {Array.isArray(job.eligibilityReasons) && job.eligibilityReasons.length > 0 ? (
                  <ul className="space-y-2">
                    {job.eligibilityReasons.map((reason, idx) => (
                      <li
                        key={`${reason.code}-${idx}`}
                        className="rounded-lg border border-slate-800 bg-slate-950/70 px-3 py-2 text-xs"
                      >
                        <span className="font-mono text-[11px] font-semibold text-indigo-300">
                          {reason.code}
                        </span>
                        <p className="mt-0.5 text-slate-200">{reason.message}</p>
                      </li>
                    ))}
                  </ul>
                ) : (
                  <p className="text-xs text-slate-400">
                    No eligibility issues flagged against your current profile policy.
                  </p>
                )}
              </section>

              {/* Skills & Fit Breakdown */}
              <section className="rounded-xl border border-slate-800 bg-slate-900/50 p-4 space-y-3">
                <h3 className="text-xs font-semibold uppercase tracking-wider text-slate-400">
                  Matched vs. Missing Skills
                </h3>
                <div className="grid gap-3 sm:grid-cols-2">
                  <div>
                    <p className="text-[11px] font-medium text-emerald-300">
                      Matched Core Skills ({job.matchedCoreSkills?.length ?? 0})
                    </p>
                    <div className="mt-1.5 flex flex-wrap gap-1.5">
                      {job.matchedCoreSkills?.length ? (
                        job.matchedCoreSkills.map((skill) => (
                          <span
                            key={skill}
                            className="rounded-md border border-emerald-500/30 bg-emerald-950/40 px-2 py-0.5 text-[11px] text-emerald-200"
                          >
                            {skill}
                          </span>
                        ))
                      ) : (
                        <span className="text-xs text-slate-500">None detected</span>
                      )}
                    </div>
                  </div>

                  <div>
                    <p className="text-[11px] font-medium text-rose-300">
                      Missing / Unmatched Skills ({job.missingSkills?.length ?? 0})
                    </p>
                    <div className="mt-1.5 flex flex-wrap gap-1.5">
                      {job.missingSkills?.length ? (
                        job.missingSkills.map((skill) => (
                          <span
                            key={skill}
                            className="rounded-md border border-slate-700 bg-slate-950 px-2 py-0.5 text-[11px] text-slate-300"
                          >
                            {skill}
                          </span>
                        ))
                      ) : (
                        <span className="text-xs text-slate-500">None missing</span>
                      )}
                    </div>
                  </div>
                </div>

                {job.matchedAdjacentSkills?.length > 0 && (
                  <div>
                    <p className="text-[11px] font-medium text-indigo-300">
                      Matched Adjacent Skills ({job.matchedAdjacentSkills.length})
                    </p>
                    <div className="mt-1.5 flex flex-wrap gap-1.5">
                      {job.matchedAdjacentSkills.map((skill) => (
                        <span
                          key={skill}
                          className="rounded-md border border-indigo-500/30 bg-indigo-950/40 px-2 py-0.5 text-[11px] text-indigo-200"
                        >
                          {skill}
                        </span>
                      ))}
                    </div>
                  </div>
                )}

                {Array.isArray(job.fitReasons) && job.fitReasons.length > 0 && (
                  <ul className="list-disc space-y-1 pl-4 text-xs text-slate-300">
                    {job.fitReasons.map((reason, idx) => (
                      <li key={`${reason}-${idx}`}>{reason}</li>
                    ))}
                  </ul>
                )}
              </section>

              {/* Full Job Description */}
              <section className="rounded-xl border border-slate-800 bg-slate-900/50 p-4 space-y-2">
                <div className="flex items-center justify-between">
                  <h3 className="text-xs font-semibold uppercase tracking-wider text-slate-400">
                    Full Job Description
                  </h3>
                  {job.descriptionFetchStatus && (
                    <span className="text-[11px] text-slate-500">
                      Fetch status: {job.descriptionFetchStatus}
                    </span>
                  )}
                </div>
                {job.descriptionText && job.descriptionText.trim() ? (
                  <div className="max-h-96 overflow-y-auto whitespace-pre-wrap rounded-lg border border-slate-800 bg-slate-950/80 p-3.5 text-xs leading-relaxed text-slate-200">
                    {job.descriptionText}
                  </div>
                ) : (
                  <p className="text-xs text-slate-400">
                    Full plain-text description was not captured for this posting. Use “Open
                    Original Posting” above to inspect it directly on the employer ATS.
                  </p>
                )}
              </section>
            </>
          )}
        </div>
      </div>
    </div>
  );
}
