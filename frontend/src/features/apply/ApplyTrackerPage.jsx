import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  listTrackedApplications,
  updateTrackedApplicationOutcome,
} from './api/applyPhase9Api.js';
import { ApplyTopBar } from './ApplyTopBar.jsx';

const OUTCOME_OPTIONS = [
  { value: 'SUBMITTED_AWAITING_RESPONSE', label: 'Awaiting Response' },
  { value: 'ASSESSMENT_OA', label: 'Assessment / OA' },
  { value: 'INTERVIEWING', label: 'Interviewing' },
  { value: 'OFFER_RECEIVED', label: 'Offer Received' },
  { value: 'REJECTED', label: 'Rejected' },
  { value: 'WITHDRAWN', label: 'Withdrawn' },
];

const OUTCOME_BADGE_CLASSES = {
  SUBMITTED_AWAITING_RESPONSE: 'border-sky-500/40 bg-sky-950/50 text-sky-200',
  ASSESSMENT_OA: 'border-indigo-500/40 bg-indigo-950/50 text-indigo-200',
  INTERVIEWING: 'border-amber-500/40 bg-amber-950/50 text-amber-200',
  OFFER_RECEIVED: 'border-emerald-400/50 bg-emerald-900/50 text-emerald-100',
  REJECTED: 'border-rose-500/40 bg-rose-950/50 text-rose-200',
  WITHDRAWN: 'border-slate-600 bg-slate-800/80 text-slate-300',
};

function formatDate(iso) {
  if (!iso) return '—';
  try {
    return new Date(iso).toLocaleString();
  } catch {
    return iso;
  }
}

export function ApplyTrackerPage() {
  const queryClient = useQueryClient();
  const [filterStatus, setFilterStatus] = useState('');
  const [page, setPage] = useState(0);
  const [editsByDraft, setEditsByDraft] = useState({});
  const [statusNotice, setStatusNotice] = useState(null);
  const [statusError, setStatusError] = useState(null);

  const trackerQuery = useQuery({
    queryKey: ['apply-tracker', filterStatus, page],
    queryFn: () => listTrackedApplications({ outcomeStatus: filterStatus, page, size: 20 }),
  });

  const updateMutation = useMutation({
    mutationFn: ({ draftId, payload }) => updateTrackedApplicationOutcome(draftId, payload),
    onSuccess: (updated) => {
      setStatusError(null);
      setStatusNotice(
        `Updated outcome for ${updated.company} (${updated.jobTitle}) to ${updated.outcomeStatus}.`
      );
      queryClient.invalidateQueries({ queryKey: ['apply-tracker'] });
      queryClient.invalidateQueries({ queryKey: ['apply-draft-audit', updated.draftId] });
      queryClient.invalidateQueries({ queryKey: ['apply-draft-receipt', updated.draftId] });
    },
    onError: (err) => {
      setStatusNotice(null);
      setStatusError(err?.message || 'Could not update application outcome.');
    },
  });

  const data = trackerQuery.data;
  const items = data?.items ?? [];
  const funnel = data?.funnelCounts ?? {
    totalApplications: 0,
    submittedCount: 0,
    assessmentCount: 0,
    interviewingCount: 0,
    offerCount: 0,
    rejectedCount: 0,
    withdrawnCount: 0,
  };

  function getEditState(item) {
    return (
      editsByDraft[item.draftId] ?? {
        outcomeStatus: item.outcomeStatus || 'SUBMITTED_AWAITING_RESPONSE',
        nextActionDate: item.nextActionDate || '',
        candidateNotes: item.candidateNotes || '',
      }
    );
  }

  function updateEditState(draftId, item, patch) {
    setEditsByDraft((prev) => ({
      ...prev,
      [draftId]: {
        ...(prev[draftId] ?? {
          outcomeStatus: item.outcomeStatus || 'SUBMITTED_AWAITING_RESPONSE',
          nextActionDate: item.nextActionDate || '',
          candidateNotes: item.candidateNotes || '',
        }),
        ...patch,
      },
    }));
  }

  const inputClass =
    'w-full rounded-lg border border-slate-700 bg-slate-950/90 px-3 py-1.5 text-xs text-slate-100 placeholder-slate-500 focus:border-indigo-500 focus:outline-none focus:ring-1 focus:ring-indigo-500';

  const funnelCards = [
    { key: '', label: 'All Confirmed', count: funnel.totalApplications, cls: 'text-white' },
    {
      key: 'SUBMITTED_AWAITING_RESPONSE',
      label: 'Awaiting Response',
      count: funnel.submittedCount,
      cls: 'text-sky-300',
    },
    {
      key: 'ASSESSMENT_OA',
      label: 'Assessment / OA',
      count: funnel.assessmentCount,
      cls: 'text-indigo-300',
    },
    {
      key: 'INTERVIEWING',
      label: 'Interviewing',
      count: funnel.interviewingCount,
      cls: 'text-amber-300',
    },
    {
      key: 'OFFER_RECEIVED',
      label: 'Offers',
      count: funnel.offerCount,
      cls: 'text-emerald-300',
    },
    {
      key: 'REJECTED',
      label: 'Rejected',
      count: funnel.rejectedCount,
      cls: 'text-rose-300',
    },
  ];

  return (
    <div className="space-y-6">
      <ApplyTopBar />

      <div className="flex flex-col gap-2 sm:flex-row sm:items-end sm:justify-between">
        <div>
          <span className="inline-flex items-center rounded-full border border-emerald-500/35 bg-emerald-950/40 px-2.5 py-0.5 text-[11px] font-medium text-emerald-300">
            HireLens Apply · Outcome Tracker
          </span>
          <h1 className="mt-2 text-2xl font-semibold tracking-tight text-white">
            Application Outcome Tracker
          </h1>
          <p className="mt-1 text-sm text-slate-400">
            Track verified submission receipts from initial confirmation through OA, interviews, and
            offers. All stage transitions are candidate-controlled and logged to the append-only
            audit trail.
          </p>
        </div>
      </div>

      {/* Funnel Summary Cards */}
      <section aria-label="Application Funnel Summary" className="grid gap-3 sm:grid-cols-3 lg:grid-cols-6">
        {funnelCards.map((card) => {
          const active = filterStatus === card.key;
          return (
            <button
              key={card.label}
              type="button"
              onClick={() => {
                setFilterStatus(card.key);
                setPage(0);
              }}
              className={`rounded-2xl border p-4 text-left transition ${
                active
                  ? 'border-indigo-500 bg-indigo-950/40'
                  : 'border-slate-800 bg-slate-900/70 hover:border-slate-700'
              }`}
            >
              <p className="text-[11px] font-medium text-slate-400">{card.label}</p>
              <p className={`mt-1 text-2xl font-bold ${card.cls}`}>{card.count}</p>
            </button>
          );
        })}
      </section>

      {statusNotice && (
        <div
          role="status"
          className="rounded-xl border border-emerald-500/35 bg-emerald-950/30 px-4 py-2.5 text-xs text-emerald-200"
        >
          {statusNotice}
        </div>
      )}

      {statusError && (
        <div
          role="alert"
          className="rounded-xl border border-rose-500/35 bg-rose-950/30 px-4 py-2.5 text-xs text-rose-200"
        >
          {statusError}
        </div>
      )}

      {/* Confirmed Applications List */}
      {trackerQuery.isLoading ? (
        <div className="rounded-2xl border border-slate-800 bg-slate-900/50 p-10 text-center text-sm text-slate-400">
          Loading confirmed applications…
        </div>
      ) : trackerQuery.isError ? (
        <div
          role="alert"
          className="rounded-2xl border border-rose-500/35 bg-rose-950/30 p-6 text-sm text-rose-200"
        >
          {trackerQuery.error?.message || 'Unable to load tracked applications.'}
        </div>
      ) : items.length === 0 ? (
        <div className="rounded-2xl border border-slate-800 bg-slate-900/50 p-10 text-center space-y-2">
          <p className="text-sm font-semibold text-white">No confirmed applications in this stage</p>
          <p className="text-xs text-slate-400">
            Once you approve a draft and record its verified confirmation receipt, it appears here
            automatically.
          </p>
        </div>
      ) : (
        <div className="space-y-4">
          {items.map((item) => {
            const edit = getEditState(item);
            const badgeCls =
              OUTCOME_BADGE_CLASSES[item.outcomeStatus] ??
              OUTCOME_BADGE_CLASSES.SUBMITTED_AWAITING_RESPONSE;

            return (
              <article
                key={item.id || item.draftId}
                className="rounded-2xl border border-slate-800 bg-slate-900/70 p-5 space-y-4"
              >
                <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
                  <div className="space-y-1">
                    <p className="text-xs font-semibold uppercase tracking-wider text-indigo-300">
                      {item.company}
                    </p>
                    <h2 className="text-base font-semibold text-white">{item.jobTitle}</h2>
                    <div className="flex flex-wrap items-center gap-2 pt-0.5 text-[11px] text-slate-400">
                      <span className={`rounded-full border px-2.5 py-0.5 font-semibold ${badgeCls}`}>
                        {item.outcomeStatus}
                      </span>
                      <span>Submitted: {formatDate(item.submittedAt)}</span>
                      {item.confirmationCode && (
                        <span className="font-mono text-slate-200">
                          Ref: {item.confirmationCode}
                        </span>
                      )}
                      <span className="rounded border border-slate-800 bg-slate-950 px-1.5 py-0.5 font-mono">
                        v{item.approvedVersion}
                      </span>
                    </div>
                  </div>

                  {item.confirmationUrl && (
                    <a
                      href={item.confirmationUrl}
                      target="_blank"
                      rel="noopener noreferrer"
                      className="inline-flex shrink-0 items-center rounded-lg border border-slate-700 bg-slate-950 px-3 py-1.5 text-xs font-medium text-indigo-300 transition hover:border-indigo-400 hover:text-indigo-200"
                    >
                      Confirmation Link ↗
                    </a>
                  )}
                </div>

                {item.confirmationTextSnippet && (
                  <p className="rounded-lg border border-slate-800 bg-slate-950/60 px-3 py-2 text-xs text-slate-300">
                    Receipt Evidence: “{item.confirmationTextSnippet}”
                  </p>
                )}

                <form
                  onSubmit={(e) => {
                    e.preventDefault();
                    updateMutation.mutate({
                      draftId: item.draftId,
                      payload: {
                        outcomeStatus: edit.outcomeStatus,
                        nextActionDate: edit.nextActionDate || null,
                        candidateNotes: edit.candidateNotes,
                      },
                    });
                  }}
                  className="grid gap-3 rounded-xl border border-slate-800/80 bg-slate-950/60 p-4 sm:grid-cols-12"
                >
                  <div className="sm:col-span-4">
                    <label
                      htmlFor={`outcome-stage-${item.draftId}`}
                      className="block text-[11px] font-medium text-slate-300"
                    >
                      Outcome Stage
                    </label>
                    <select
                      id={`outcome-stage-${item.draftId}`}
                      value={edit.outcomeStatus}
                      onChange={(e) =>
                        updateEditState(item.draftId, item, { outcomeStatus: e.target.value })
                      }
                      className={`mt-1 ${inputClass}`}
                    >
                      {OUTCOME_OPTIONS.map((opt) => (
                        <option key={opt.value} value={opt.value}>
                          {opt.label}
                        </option>
                      ))}
                    </select>
                  </div>

                  <div className="sm:col-span-3">
                    <label
                      htmlFor={`next-action-${item.draftId}`}
                      className="block text-[11px] font-medium text-slate-300"
                    >
                      Next Action Date
                    </label>
                    <input
                      id={`next-action-${item.draftId}`}
                      type="date"
                      value={edit.nextActionDate}
                      onChange={(e) =>
                        updateEditState(item.draftId, item, { nextActionDate: e.target.value })
                      }
                      className={`mt-1 ${inputClass}`}
                    />
                  </div>

                  <div className="sm:col-span-5">
                    <label
                      htmlFor={`notes-${item.draftId}`}
                      className="block text-[11px] font-medium text-slate-300"
                    >
                      Candidate Notes
                    </label>
                    <input
                      id={`notes-${item.draftId}`}
                      type="text"
                      value={edit.candidateNotes}
                      onChange={(e) =>
                        updateEditState(item.draftId, item, { candidateNotes: e.target.value })
                      }
                      placeholder="e.g. HackerRank OA due Friday, recruiter reached out"
                      className={`mt-1 ${inputClass}`}
                    />
                  </div>

                  <div className="sm:col-span-12 flex justify-end">
                    <button
                      type="submit"
                      disabled={updateMutation.isPending}
                      className="rounded-lg bg-indigo-600 px-3.5 py-1.5 text-xs font-semibold text-white transition hover:bg-indigo-500 disabled:opacity-50"
                    >
                      {updateMutation.isPending ? 'Saving Outcome…' : 'Save Outcome'}
                    </button>
                  </div>
                </form>
              </article>
            );
          })}

          {(page > 0 || data?.hasMore) && (
            <div className="flex items-center justify-between pt-2">
              <button
                type="button"
                disabled={page === 0}
                onClick={() => setPage((p) => Math.max(0, p - 1))}
                className="rounded-lg border border-slate-700 bg-slate-900 px-3 py-1.5 text-xs text-slate-200 disabled:opacity-40"
              >
                ← Previous
              </button>
              <span className="text-xs text-slate-400">Page {page + 1}</span>
              <button
                type="button"
                disabled={!data?.hasMore}
                onClick={() => setPage((p) => p + 1)}
                className="rounded-lg border border-slate-700 bg-slate-900 px-3 py-1.5 text-xs text-slate-200 disabled:opacity-40"
              >
                Next →
              </button>
            </div>
          )}
        </div>
      )}
    </div>
  );
}
