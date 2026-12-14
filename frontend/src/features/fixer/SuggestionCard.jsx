import { useState } from 'react';
import { formatTimestamp } from '../../utils/fileValidation.js';

const CHANGE_TYPE_LABELS = {
  SUMMARY_IMPROVEMENT: 'Summary Improvement',
  EXPERIENCE_BULLET_REWRITE: 'Experience Bullet Rewrite',
  PROJECT_DESCRIPTION_IMPROVEMENT: 'Project Improvement',
  SKILLS_ORGANIZATION: 'Skills Organization',
  KEYWORD_ALIGNMENT: 'Keyword Alignment',
  CLARITY_GRAMMAR_READABILITY: 'Clarity & Readability',
  MISSING_SKILL_RECOMMENDATION: 'Missing Skill (Confirmation Needed)',
};

const STATUS_BADGE = {
  PENDING: 'border-slate-700 bg-slate-800 text-slate-300',
  APPROVED: 'border-emerald-500/40 bg-emerald-500/15 text-emerald-300',
  REJECTED: 'border-rose-500/40 bg-rose-500/15 text-rose-300',
};

export function SuggestionCard({
  suggestion,
  isBusy,
  isInvalidated = false,
  onApprove,
  onReject,
  onSaveEdit,
}) {
  const [isEditing, setIsEditing] = useState(false);
  const [draftText, setDraftText] = useState(suggestion.activeText || suggestion.proposedText || '');
  const [showHistory, setShowHistory] = useState(false);
  const [editError, setEditError] = useState(null);

  const changeLabel = CHANGE_TYPE_LABELS[suggestion.changeType] || suggestion.changeType;
  const statusClass = STATUS_BADGE[suggestion.status] || STATUS_BADGE.PENDING;
  const isMissingRec = suggestion.changeType === 'MISSING_SKILL_RECOMMENDATION';

  function handleStartEdit() {
    setDraftText(suggestion.activeText || suggestion.proposedText || '');
    setEditError(null);
    setIsEditing(true);
  }

  async function handleSubmitEdit(approveAfter) {
    const trimmed = draftText.trim();
    if (!trimmed) {
      setEditError('Updated text cannot be empty.');
      return;
    }
    setEditError(null);
    await onSaveEdit(suggestion.id, trimmed, approveAfter);
    setIsEditing(false);
  }

  return (
    <article
      className={`rounded-xl border p-5 transition ${
        suggestion.status === 'APPROVED'
          ? 'border-emerald-500/35 bg-emerald-950/15'
          : suggestion.status === 'REJECTED'
            ? 'border-slate-800/80 bg-slate-900/40 opacity-75'
            : 'border-slate-800 bg-slate-900/70'
      }`}
    >
      {/* Top badges */}
      <div className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-800 pb-3">
        <div className="flex flex-wrap items-center gap-2">
          <span className="rounded border border-indigo-500/30 bg-indigo-500/10 px-2 py-0.5 text-[11px] font-semibold uppercase tracking-wider text-indigo-300">
            {suggestion.sectionId}
          </span>
          <span className="rounded border border-slate-700 bg-slate-950 px-2 py-0.5 text-[11px] font-medium text-slate-300">
            {changeLabel}
          </span>
          {suggestion.safeToAutoApply && !suggestion.requiresCandidateConfirmation ? (
            <span className="rounded border border-emerald-500/30 bg-emerald-500/10 px-2 py-0.5 text-[11px] font-medium text-emerald-300">
              Evidence-Backed · Safe to Apply
            </span>
          ) : (
            <span className="rounded border border-amber-500/40 bg-amber-500/10 px-2 py-0.5 text-[11px] font-medium text-amber-200">
              Requires Candidate Confirmation
            </span>
          )}
          {suggestion.manuallyEdited && (
            <span className="rounded border border-sky-500/30 bg-sky-500/10 px-2 py-0.5 text-[11px] font-medium text-sky-300">
              Manually Edited
            </span>
          )}
        </div>

        <div className="flex items-center gap-2">
          <span className="text-[11px] text-slate-400">
            Confidence <strong className="text-slate-200">{suggestion.confidenceScore}%</strong>
          </span>
          <span className={`rounded-full border px-2.5 py-0.5 text-[10px] font-semibold ${statusClass}`}>
            {suggestion.status}
          </span>
        </div>
      </div>

      {/* Original vs Proposed diff */}
      <div className="mt-4 grid gap-3 md:grid-cols-2">
        <div className="rounded-lg border border-rose-500/20 bg-rose-950/15 p-3.5">
          <p className="text-[10px] font-semibold uppercase tracking-wider text-rose-300">
            Original Resume Text
          </p>
          <p className="mt-1.5 whitespace-pre-wrap text-xs leading-relaxed text-slate-200">
            {suggestion.originalText || (
              <span className="italic text-slate-500">
                {isInvalidated
                  ? 'Scrubbed for privacy after source resume deletion'
                  : 'Not present in original resume (advisory missing-skill note)'}
              </span>
            )}
          </p>
        </div>

        <div className="rounded-lg border border-emerald-500/25 bg-emerald-950/15 p-3.5">
          <p className="text-[10px] font-semibold uppercase tracking-wider text-emerald-300">
            {suggestion.manuallyEdited ? 'Candidate-Edited Text' : 'Proposed Improvement'}
          </p>
          {isEditing && !isInvalidated ? (
            <div className="mt-2 space-y-2">
              <textarea
                aria-label={`Edit proposed text for ${suggestion.id}`}
                rows={4}
                value={draftText}
                onChange={(e) => setDraftText(e.target.value)}
                className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-xs text-slate-100 focus:border-indigo-500 focus:outline-none"
              />
              {editError && <p className="text-xs text-rose-300">{editError}</p>}
              <div className="flex flex-wrap gap-2">
                <button
                  type="button"
                  disabled={isBusy}
                  onClick={() => handleSubmitEdit(true)}
                  className="rounded-md bg-emerald-600 px-3 py-1.5 text-xs font-medium text-white hover:bg-emerald-500 disabled:opacity-50"
                >
                  Save &amp; Approve
                </button>
                <button
                  type="button"
                  disabled={isBusy}
                  onClick={() => handleSubmitEdit(false)}
                  className="rounded-md bg-indigo-600 px-3 py-1.5 text-xs font-medium text-white hover:bg-indigo-500 disabled:opacity-50"
                >
                  Save Draft
                </button>
                <button
                  type="button"
                  disabled={isBusy}
                  onClick={() => setIsEditing(false)}
                  className="rounded-md border border-slate-700 px-3 py-1.5 text-xs text-slate-300 hover:bg-slate-800"
                >
                  Cancel
                </button>
              </div>
            </div>
          ) : (
            <p className="mt-1.5 whitespace-pre-wrap text-xs leading-relaxed text-slate-100">
              {suggestion.activeText || (
                <span className="italic text-slate-500">
                  Scrubbed for privacy after source resume deletion
                </span>
              )}
            </p>
          )}
        </div>
      </div>

      {/* Explanations & Grounding */}
      <div className="mt-3 grid gap-3 rounded-lg border border-slate-800/80 bg-slate-950/60 p-3.5 text-xs md:grid-cols-3">
        <div>
          <p className="text-[10px] font-semibold uppercase tracking-wider text-slate-400">
            Why This Change Helps
          </p>
          <p className="mt-1 leading-relaxed text-slate-300">{suggestion.reason}</p>
        </div>
        <div>
          <p className="text-[10px] font-semibold uppercase tracking-wider text-slate-400">
            Related Job Requirement
          </p>
          <p className="mt-1 leading-relaxed text-indigo-200">{suggestion.relatedJobRequirement}</p>
        </div>
        <div>
          <p className="text-[10px] font-semibold uppercase tracking-wider text-slate-400">
            Supporting Resume Evidence
          </p>
          <p className="mt-1 leading-relaxed text-slate-300">
            {suggestion.supportingEvidence ? (
              `"${suggestion.supportingEvidence}"`
            ) : (
              <span className="italic text-amber-200">
                No direct resume evidence — requires manual candidate input if genuinely possessed.
              </span>
            )}
          </p>
        </div>
      </div>

      {isMissingRec && !suggestion.manuallyEdited && (
        <p className="mt-2.5 rounded-lg border border-amber-500/30 bg-amber-500/10 px-3 py-2 text-xs text-amber-100">
          Advisory note: Unedited missing-skill recommendations are never injected into exports. Edit
          manually to describe genuine experience before approving if applicable.
        </p>
      )}

      {/* Action Bar */}
      <div className="mt-4 flex flex-wrap items-center justify-between gap-3 pt-2">
        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            disabled={isBusy || suggestion.status === 'APPROVED'}
            onClick={() => onApprove(suggestion.id)}
            className="rounded-lg bg-emerald-600 px-3.5 py-1.5 text-xs font-medium text-white transition hover:bg-emerald-500 disabled:cursor-not-allowed disabled:opacity-45"
          >
            {suggestion.status === 'APPROVED' ? 'Approved' : 'Approve'}
          </button>
          <button
            type="button"
            disabled={isBusy || suggestion.status === 'REJECTED'}
            onClick={() => onReject(suggestion.id)}
            className="rounded-lg border border-rose-500/40 bg-rose-500/10 px-3.5 py-1.5 text-xs font-medium text-rose-200 transition hover:bg-rose-500/20 disabled:cursor-not-allowed disabled:opacity-45"
          >
            {suggestion.status === 'REJECTED' ? 'Rejected' : 'Reject'}
          </button>
          {!isEditing && (
            <button
              type="button"
              disabled={isBusy}
              onClick={handleStartEdit}
              className="rounded-lg border border-slate-700 bg-slate-950 px-3.5 py-1.5 text-xs font-medium text-slate-200 transition hover:bg-slate-800 disabled:opacity-50"
            >
              Edit Manually
            </button>
          )}
        </div>

        {suggestion.revisionHistory?.length > 0 && (
          <button
            type="button"
            onClick={() => setShowHistory((prev) => !prev)}
            className="text-xs text-slate-400 hover:text-slate-200"
          >
            {showHistory ? 'Hide' : 'Show'} Revision History ({suggestion.revisionHistory.length})
          </button>
        )}
      </div>

      {showHistory && suggestion.revisionHistory?.length > 0 && (
        <ul className="mt-3 space-y-1.5 border-t border-slate-800 pt-3 text-[11px] text-slate-400">
          {suggestion.revisionHistory.map((rev) => (
            <li key={`${suggestion.id}-v${rev.version}`} className="flex flex-wrap items-center justify-between gap-2">
              <span>
                <strong className="text-slate-200">v{rev.version}</strong> · {rev.action}
              </span>
              <span>{formatTimestamp(rev.timestamp)}</span>
            </li>
          ))}
        </ul>
      )}
    </article>
  );
}
