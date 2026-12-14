import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { PaginationControls } from '../../components/ui/PaginationControls.jsx';
import {
  dismissApplyJob,
  listApplyJobs,
  recomputeApplyEvaluations,
  restoreApplyJob,
  shortlistApplyJob,
} from './api/applyJobsApi.js';
import { ApplyTopBar } from './ApplyTopBar.jsx';
import { JobDetailDrawer } from './JobDetailDrawer.jsx';
import { SalaryStatusBadge } from './SalaryStatusBadge.jsx';

const BUCKET_TABS = [
  {
    id: 'QUALIFIED_10LPA_PLUS',
    label: 'Verified ≥ ₹10 LPA',
    accent: 'emerald',
  },
  {
    id: 'RANGE_OVERLAPS_10LPA',
    label: 'Range Overlaps ₹10 LPA',
    accent: 'sky',
  },
  {
    id: 'UNDISCLOSED_REVIEW',
    label: 'Undisclosed Compensation',
    accent: 'amber',
  },
  {
    id: 'SHORTLISTED',
    label: 'Shortlisted',
    accent: 'indigo',
  },
  {
    id: 'DISMISSED_OR_FILTERED',
    label: 'Filtered / Dismissed',
    accent: 'slate',
  },
];

const ELIGIBILITY_BADGES = {
  ELIGIBLE: {
    label: 'Eligible',
    cls: 'border-emerald-500/35 bg-emerald-950/40 text-emerald-200',
  },
  NEEDS_MANUAL_REVIEW: {
    label: 'Manual Review',
    cls: 'border-amber-500/35 bg-amber-950/40 text-amber-200',
  },
  INELIGIBLE: {
    label: 'Ineligible',
    cls: 'border-rose-500/35 bg-rose-950/40 text-rose-200',
  },
};

function fitScorePillClass(score) {
  if (score >= 75) return 'border-emerald-500/40 bg-emerald-950/50 text-emerald-200';
  if (score >= 50) return 'border-indigo-500/40 bg-indigo-950/50 text-indigo-200';
  return 'border-slate-700 bg-slate-900 text-slate-300';
}

export function ApplyDashboardPage() {
  const queryClient = useQueryClient();

  const [activeTab, setActiveTab] = useState('QUALIFIED_10LPA_PLUS');
  const [page, setPage] = useState(0);
  const [search, setSearch] = useState('');
  const [minFitScore, setMinFitScore] = useState('');
  const [eligibilityStatus, setEligibilityStatus] = useState('');
  const [workplaceType, setWorkplaceType] = useState('');
  const [selectedJobId, setSelectedJobId] = useState(null);
  const [actionNotice, setActionNotice] = useState(null);
  const [actionError, setActionError] = useState(null);
  const [mutatingJobId, setMutatingJobId] = useState(null);

  const recomputeMutation = useMutation({
    mutationFn: () => recomputeApplyEvaluations(),
    onSuccess: (data) => {
      setActionError(null);
      const count = data?.evaluatedJobsCount ?? 0;
      setActionNotice(`Evaluated ${count} active job${count === 1 ? '' : 's'} against your latest policy.`);
      queryClient.invalidateQueries({ queryKey: ['apply-jobs'] });
    },
    onError: (err) => {
      setActionNotice(null);
      setActionError(err?.message || 'Could not recompute evaluations right now.');
    },
  });

  const jobsQuery = useQuery({
    queryKey: [
      'apply-jobs',
      {
        tab: activeTab,
        page,
        search: search.trim(),
        minFitScore,
        eligibilityStatus,
        workplaceType,
      },
    ],
    queryFn: () =>
      listApplyJobs({
        tab: activeTab,
        page,
        size: 20,
        search: search.trim(),
        minFitScore,
        eligibilityStatus,
        workplaceType,
      }),
  });

  const handleMutationSuccess = (updatedJobId) => {
    setActionError(null);
    setMutatingJobId(null);
    queryClient.invalidateQueries({ queryKey: ['apply-jobs'] });
    queryClient.invalidateQueries({ queryKey: ['apply-job-detail', updatedJobId] });
  };

  const handleMutationError = (err) => {
    setMutatingJobId(null);
    setActionError(err?.message || 'Could not update job status.');
  };

  const shortlistMutation = useMutation({
    mutationFn: (jobId) => shortlistApplyJob(jobId),
    onMutate: (jobId) => {
      setActionError(null);
      setMutatingJobId(jobId);
    },
    onSuccess: (_, jobId) => handleMutationSuccess(jobId),
    onError: handleMutationError,
  });

  const dismissMutation = useMutation({
    mutationFn: (jobId) => dismissApplyJob(jobId),
    onMutate: (jobId) => {
      setActionError(null);
      setMutatingJobId(jobId);
    },
    onSuccess: (_, jobId) => handleMutationSuccess(jobId),
    onError: handleMutationError,
  });

  const restoreMutation = useMutation({
    mutationFn: (jobId) => restoreApplyJob(jobId),
    onMutate: (jobId) => {
      setActionError(null);
      setMutatingJobId(jobId);
    },
    onSuccess: (_, jobId) => handleMutationSuccess(jobId),
    onError: handleMutationError,
  });

  const items = jobsQuery.data?.items ?? [];
  const totalCount = jobsQuery.data?.totalCount ?? 0;
  const hasMore = jobsQuery.data?.hasMore ?? false;
  const countsByTab = jobsQuery.data?.countsByTab ?? {};

  const hasActiveFilters = Boolean(
    search.trim() || minFitScore !== '' || eligibilityStatus || workplaceType
  );

  function handleTabSelect(tabId) {
    setActiveTab(tabId);
    setPage(0);
  }

  function clearFilters() {
    setSearch('');
    setMinFitScore('');
    setEligibilityStatus('');
    setWorkplaceType('');
    setPage(0);
  }

  const filterSelectClass =
    'rounded-lg border border-slate-700 bg-slate-950/90 px-3 py-2 text-xs text-slate-100 focus:border-indigo-500 focus:outline-none focus:ring-1 focus:ring-indigo-500';

  return (
    <div className="space-y-6">
      <ApplyTopBar />

      {/* Page Header */}
      <div className="flex flex-col gap-2 sm:flex-row sm:items-end sm:justify-between">
        <div>
          <span className="inline-flex items-center rounded-full border border-indigo-500/30 bg-indigo-950/40 px-2.5 py-0.5 text-[11px] font-medium text-indigo-300">
            HireLens Apply · Job Radar
          </span>
          <h1 className="mt-2 text-2xl font-semibold tracking-tight text-white">
            Job Radar & Shortlist Dashboard
          </h1>
          <p className="mt-1 text-sm text-slate-400">
            Browse evaluated roles grouped strictly by verified compensation status, stack fit, and
            eligibility. Nothing is ever submitted automatically.
          </p>
        </div>

        <div className="flex items-center gap-2">
          <button
            type="button"
            disabled={recomputeMutation.isPending}
            onClick={() => recomputeMutation.mutate()}
            className="inline-flex items-center rounded-lg border border-indigo-500/40 bg-indigo-950/50 px-3 py-1.5 text-xs font-medium text-indigo-200 transition hover:bg-indigo-900/60 disabled:opacity-50"
          >
            {recomputeMutation.isPending ? 'Recomputing…' : 'Recompute Evaluations'}
          </button>
          <Link
            to="/apply/profile"
            className="inline-flex items-center self-start rounded-lg border border-slate-700 bg-slate-900 px-3 py-1.5 text-xs font-medium text-slate-200 transition hover:border-slate-500 hover:bg-slate-800 sm:self-auto"
          >
            Edit Eligibility Policy
          </Link>
        </div>
      </div>

      {actionNotice && (
        <div
          role="status"
          className="rounded-xl border border-emerald-500/30 bg-emerald-950/30 px-3.5 py-2 text-xs text-emerald-200"
        >
          {actionNotice}
        </div>
      )}

      {/* 5 Review Bucket Tabs */}
      <div
        role="tablist"
        aria-label="Job compensation and workflow buckets"
        className="flex flex-wrap gap-2 border-b border-slate-800 pb-3"
      >
        {BUCKET_TABS.map((tab) => {
          const isSelected = activeTab === tab.id;
          const count = countsByTab[tab.id];
          return (
            <button
              key={tab.id}
              type="button"
              role="tab"
              aria-selected={isSelected}
              onClick={() => handleTabSelect(tab.id)}
              className={`inline-flex items-center gap-2 rounded-xl border px-3.5 py-2 text-xs font-medium transition ${
                isSelected
                  ? 'border-indigo-500/60 bg-indigo-950/60 text-white shadow-sm'
                  : 'border-slate-800 bg-slate-900/60 text-slate-300 hover:border-slate-700 hover:bg-slate-900 hover:text-white'
              }`}
            >
              <span>{tab.label}</span>
              <span
                className={`rounded-full px-2 py-0.5 text-[11px] font-semibold ${
                  isSelected ? 'bg-indigo-600/80 text-white' : 'bg-slate-800 text-slate-300'
                }`}
              >
                {typeof count === 'number' ? count : '–'}
              </span>
            </button>
          );
        })}
      </div>

      {/* Explicit Undisclosed Manual-Review Callout */}
      {activeTab === 'UNDISCLOSED_REVIEW' && (
        <div
          role="note"
          className="rounded-xl border border-amber-500/35 bg-amber-950/30 px-4 py-3 text-xs text-amber-100"
        >
          <span className="font-semibold text-amber-200">
            Manual Review Only — Undisclosed Compensation:
          </span>{' '}
          These roles did not state a verifiable INR CTC figure in their job description. They are
          isolated from Verified ≥ ₹10 LPA opportunities and are never assumed to meet your minimum
          compensation policy.
        </div>
      )}

      {/* Filter Bar */}
      <section
        aria-label="Filter evaluated jobs"
        className="grid gap-3 rounded-2xl border border-slate-800 bg-slate-900/60 p-4 sm:grid-cols-2 lg:grid-cols-5"
      >
        <div className="sm:col-span-2">
          <label htmlFor="apply-job-search" className="block text-[11px] font-medium text-slate-400">
            Search Company or Role
          </label>
          <input
            id="apply-job-search"
            type="search"
            value={search}
            onChange={(e) => {
              setSearch(e.target.value);
              setPage(0);
            }}
            placeholder="e.g. Java Backend, Stripe, Atlassian…"
            className="mt-1 w-full rounded-lg border border-slate-700 bg-slate-950/90 px-3 py-2 text-xs text-slate-100 placeholder-slate-500 focus:border-indigo-500 focus:outline-none focus:ring-1 focus:ring-indigo-500"
          />
        </div>

        <div>
          <label
            htmlFor="apply-min-fit-score"
            className="block text-[11px] font-medium text-slate-400"
          >
            Min Fit Score
          </label>
          <select
            id="apply-min-fit-score"
            value={minFitScore}
            onChange={(e) => {
              setMinFitScore(e.target.value);
              setPage(0);
            }}
            className={`mt-1 w-full ${filterSelectClass}`}
          >
            <option value="">Any Fit Score</option>
            <option value="40">40+</option>
            <option value="60">60+</option>
            <option value="75">75+</option>
            <option value="85">85+</option>
          </select>
        </div>

        <div>
          <label
            htmlFor="apply-eligibility-filter"
            className="block text-[11px] font-medium text-slate-400"
          >
            Eligibility
          </label>
          <select
            id="apply-eligibility-filter"
            value={eligibilityStatus}
            onChange={(e) => {
              setEligibilityStatus(e.target.value);
              setPage(0);
            }}
            className={`mt-1 w-full ${filterSelectClass}`}
          >
            <option value="">All Statuses</option>
            <option value="ELIGIBLE">Eligible</option>
            <option value="NEEDS_MANUAL_REVIEW">Needs Manual Review</option>
            <option value="INELIGIBLE">Ineligible</option>
          </select>
        </div>

        <div>
          <label
            htmlFor="apply-workplace-filter"
            className="block text-[11px] font-medium text-slate-400"
          >
            Workplace Type
          </label>
          <select
            id="apply-workplace-filter"
            value={workplaceType}
            onChange={(e) => {
              setWorkplaceType(e.target.value);
              setPage(0);
            }}
            className={`mt-1 w-full ${filterSelectClass}`}
          >
            <option value="">All Workplaces</option>
            <option value="REMOTE">Remote</option>
            <option value="HYBRID">Hybrid</option>
            <option value="ONSITE">Onsite</option>
          </select>
        </div>

        {hasActiveFilters && (
          <div className="sm:col-span-2 lg:col-span-5 flex justify-end">
            <button
              type="button"
              onClick={clearFilters}
              className="text-xs font-medium text-indigo-300 hover:text-indigo-200"
            >
              Reset Filters
            </button>
          </div>
        )}
      </section>

      {actionError && (
        <div
          role="alert"
          className="rounded-xl border border-rose-500/35 bg-rose-950/30 px-4 py-3 text-xs text-rose-200"
        >
          {actionError}
        </div>
      )}

      {/* Results List */}
      {jobsQuery.isLoading ? (
        <div className="rounded-2xl border border-slate-800 bg-slate-900/50 p-10 text-center text-sm text-slate-400">
          Loading evaluated opportunities…
        </div>
      ) : jobsQuery.isError ? (
        <div
          role="alert"
          className="rounded-2xl border border-rose-500/35 bg-rose-950/30 p-6 text-sm text-rose-200"
        >
          <p className="font-semibold">Unable to load evaluated jobs</p>
          <p className="mt-1 text-xs text-rose-300">
            {jobsQuery.error?.message || 'An unexpected error occurred while fetching jobs.'}
          </p>
        </div>
      ) : items.length === 0 ? (
        <div className="rounded-2xl border border-dashed border-slate-800 bg-slate-900/40 p-10 text-center">
          <h2 className="text-sm font-semibold text-white">No opportunities in this bucket yet</h2>
          <p className="mt-1.5 text-xs text-slate-400">
            {hasActiveFilters
              ? 'No jobs matched your active filter criteria. Try resetting filters or switching buckets.'
              : 'Ingest a GCC Job Radar discovery batch or click “Recompute Evaluations” after configuring your Candidate Profile.'}
          </p>
          <div className="mt-4 flex flex-wrap items-center justify-center gap-2">
            {hasActiveFilters && (
              <button
                type="button"
                onClick={clearFilters}
                className="rounded-lg border border-slate-700 bg-slate-900 px-3 py-1.5 text-xs font-medium text-slate-200 hover:bg-slate-800"
              >
                Reset Filters
              </button>
            )}
            <Link
              to="/apply/profile"
              className="rounded-lg bg-indigo-600 px-3.5 py-1.5 text-xs font-medium text-white hover:bg-indigo-500"
            >
              Review Profile & Discovery Status
            </Link>
          </div>
        </div>
      ) : (
        <div className="space-y-3">
          {items.map((job) => {
            const eligBadge = ELIGIBILITY_BADGES[job.eligibilityStatus] ?? {
              label: job.eligibilityStatus,
              cls: 'border-slate-700 bg-slate-900 text-slate-300',
            };
            const isBusy = mutatingJobId === job.jobId;
            const visibleCoreSkills = (job.matchedCoreSkills ?? []).slice(0, 5);
            const extraSkillsCount = Math.max(
              0,
              (job.matchedCoreSkills?.length ?? 0) - visibleCoreSkills.length
            );

            return (
              <article
                key={job.jobId}
                className="rounded-2xl border border-slate-800 bg-slate-900/70 p-4 transition hover:border-slate-700"
              >
                <div className="flex flex-col gap-4 lg:flex-row lg:items-start lg:justify-between">
                  {/* Left: Identity, badges, skills */}
                  <div className="min-w-0 flex-1 space-y-2.5">
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="text-xs font-semibold uppercase tracking-wide text-indigo-300">
                        {job.company}
                      </span>
                      {job.workplaceType && (
                        <span className="rounded-md border border-slate-700 bg-slate-950 px-2 py-0.5 text-[10px] font-medium text-slate-300">
                          {job.workplaceType}
                        </span>
                      )}
                      {job.provider && (
                        <span className="rounded-md border border-slate-800 bg-slate-950/70 px-2 py-0.5 text-[10px] text-slate-400">
                          {job.provider}
                        </span>
                      )}
                      {job.workflowStatus === 'SHORTLISTED' && (
                        <span className="rounded-full border border-indigo-400/40 bg-indigo-950/60 px-2 py-0.5 text-[10px] font-semibold text-indigo-200">
                          Shortlisted
                        </span>
                      )}
                      {job.workflowStatus === 'DISMISSED' && (
                        <span className="rounded-full border border-slate-700 bg-slate-950 px-2 py-0.5 text-[10px] font-semibold text-slate-400">
                          Dismissed
                        </span>
                      )}
                    </div>

                    <div>
                      <button
                        type="button"
                        onClick={() => setSelectedJobId(job.jobId)}
                        className="text-left text-base font-semibold text-white transition hover:text-indigo-300"
                      >
                        {job.title}
                      </button>
                      {Array.isArray(job.locations) && job.locations.length > 0 && (
                        <p className="mt-0.5 text-xs text-slate-400">
                          {job.locations.join(' · ')}
                        </p>
                      )}
                    </div>

                    <div className="flex flex-wrap items-start gap-2">
                      <span
                        className={`inline-flex items-center rounded-full border px-2.5 py-0.5 text-[11px] font-semibold ${fitScorePillClass(
                          job.fitScore
                        )}`}
                      >
                        Fit {job.fitScore}/100
                      </span>

                      <span
                        className={`inline-flex items-center rounded-full border px-2.5 py-0.5 text-[11px] font-medium ${eligBadge.cls}`}
                      >
                        {eligBadge.label}
                      </span>

                      <SalaryStatusBadge
                        classification={job.salaryClassification}
                        parsedMinInrLpa={job.parsedMinInrLpa}
                        parsedMaxInrLpa={job.parsedMaxInrLpa}
                        evidenceSnippets={job.salaryEvidenceSnippets}
                        showSnippet
                      />
                    </div>

                    {visibleCoreSkills.length > 0 && (
                      <div className="flex flex-wrap items-center gap-1.5 pt-0.5">
                        {visibleCoreSkills.map((skill) => (
                          <span
                            key={skill}
                            className="rounded-md border border-slate-700/80 bg-slate-950/80 px-2 py-0.5 text-[11px] text-slate-200"
                          >
                            {skill}
                          </span>
                        ))}
                        {extraSkillsCount > 0 && (
                          <span className="text-[11px] text-slate-400">
                            +{extraSkillsCount} more
                          </span>
                        )}
                      </div>
                    )}
                  </div>

                  {/* Right: Actions */}
                  <div className="flex flex-wrap items-center gap-2 lg:flex-col lg:items-end">
                    <div className="flex flex-wrap items-center gap-2">
                      <button
                        type="button"
                        onClick={() =>
                          setPrepareJob({
                            jobId: job.jobId,
                            company: job.company,
                            title: job.title,
                          })
                        }
                        className="rounded-lg bg-indigo-600 px-3 py-1.5 text-xs font-semibold text-white transition hover:bg-indigo-500"
                      >
                        Prepare Application
                      </button>

                      <button
                        type="button"
                        onClick={() => setSelectedJobId(job.jobId)}
                        className="rounded-lg border border-slate-700 bg-slate-950 px-3 py-1.5 text-xs font-medium text-slate-200 transition hover:border-slate-500 hover:bg-slate-800"
                      >
                        Details
                      </button>

                      {job.canonicalApplyUrl && (
                        <a
                          href={job.canonicalApplyUrl}
                          target="_blank"
                          rel="noopener noreferrer"
                          className="rounded-lg border border-slate-700 bg-slate-950 px-3 py-1.5 text-xs font-medium text-slate-300 transition hover:border-slate-500 hover:text-white"
                        >
                          Open Posting ↗
                        </a>
                      )}
                    </div>

                    <div className="flex flex-wrap items-center gap-2">
                      {job.workflowStatus !== 'SHORTLISTED' && (
                        <button
                          type="button"
                          disabled={isBusy}
                          onClick={() => shortlistMutation.mutate(job.jobId)}
                          className="rounded-lg bg-emerald-600 px-3 py-1.5 text-xs font-semibold text-white transition hover:bg-emerald-500 disabled:cursor-not-allowed disabled:opacity-50"
                        >
                          Shortlist
                        </button>
                      )}

                      {job.workflowStatus === 'SHORTLISTED' && (
                        <button
                          type="button"
                          disabled={isBusy}
                          onClick={() => restoreMutation.mutate(job.jobId)}
                          className="rounded-lg border border-slate-700 bg-slate-900 px-3 py-1.5 text-xs font-medium text-slate-200 transition hover:bg-slate-800 disabled:cursor-not-allowed disabled:opacity-50"
                        >
                          Unshortlist
                        </button>
                      )}

                      {job.workflowStatus === 'DISMISSED' ? (
                        <button
                          type="button"
                          disabled={isBusy}
                          onClick={() => restoreMutation.mutate(job.jobId)}
                          className="rounded-lg border border-indigo-500/40 bg-indigo-950/50 px-3 py-1.5 text-xs font-medium text-indigo-200 transition hover:bg-indigo-900/60 disabled:cursor-not-allowed disabled:opacity-50"
                        >
                          Restore
                        </button>
                      ) : (
                        <button
                          type="button"
                          disabled={isBusy}
                          onClick={() => dismissMutation.mutate(job.jobId)}
                          className="rounded-lg border border-rose-500/40 bg-rose-950/40 px-3 py-1.5 text-xs font-medium text-rose-200 transition hover:bg-rose-900/50 disabled:cursor-not-allowed disabled:opacity-50"
                        >
                          Dismiss
                        </button>
                      )}
                    </div>
                  </div>
                </div>
              </article>
            );
          })}

          <PaginationControls
            page={page}
            hasMore={hasMore}
            totalCount={totalCount}
            onPageChange={setPage}
          />
        </div>
      )}

      <JobDetailDrawer
        jobId={selectedJobId}
        onClose={() => setSelectedJobId(null)}
        onShortlist={(id) => shortlistMutation.mutate(id)}
        onDismiss={(id) => dismissMutation.mutate(id)}
        onRestore={(id) => restoreMutation.mutate(id)}
        mutatingJobId={mutatingJobId}
      />
    </div>
  );
}
