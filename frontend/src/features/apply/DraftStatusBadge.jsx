const WORKFLOW_STATUS_MAP = {
  PREPARING: {
    label: 'Preparing',
    cls: 'border-indigo-500/40 bg-indigo-950/50 text-indigo-200',
  },
  NEEDS_CANDIDATE_INPUT: {
    label: 'Needs Input',
    cls: 'border-amber-500/40 bg-amber-950/50 text-amber-200',
  },
  READY_FOR_REVIEW: {
    label: 'Ready for Review',
    cls: 'border-sky-500/40 bg-sky-950/50 text-sky-200',
  },
  APPROVED: {
    label: 'Approved',
    cls: 'border-emerald-500/40 bg-emerald-950/50 text-emerald-200',
  },
  SUBMISSION_IN_PROGRESS: {
    label: 'Submitting',
    cls: 'border-indigo-400/40 bg-indigo-950/60 text-indigo-100',
  },
  SUBMITTED_CONFIRMED: {
    label: 'Submitted',
    cls: 'border-emerald-400/50 bg-emerald-900/50 text-emerald-100',
  },
  SUBMISSION_FAILED: {
    label: 'Submission Failed',
    cls: 'border-rose-500/40 bg-rose-950/50 text-rose-200',
  },
  MANUAL_ACTION_REQUIRED: {
    label: 'Manual Action Required',
    cls: 'border-orange-500/40 bg-orange-950/50 text-orange-200',
  },
};

const SOURCE_TYPE_LABELS = {
  ORIGINAL_IMMUTABLE: 'Original Immutable Resume',
  FIXER_PRESERVE_DESIGN: 'Resume Fixer — Preserve Design',
  FIXER_ATS_TEMPLATE: 'Resume Fixer — ATS Template',
};

export function formatResumeSourceType(sourceType) {
  return SOURCE_TYPE_LABELS[sourceType] || sourceType || 'Unknown Source';
}

export function truncateHash(hash, length = 12) {
  if (!hash || typeof hash !== 'string') return '—';
  return hash.length <= length ? hash : `${hash.slice(0, length)}…`;
}

export function DraftStatusBadge({ status }) {
  const cfg = WORKFLOW_STATUS_MAP[status] ?? {
    label: status || 'Unknown',
    cls: 'border-slate-700 bg-slate-900 text-slate-300',
  };
  return (
    <span
      className={`inline-flex items-center rounded-full border px-2.5 py-0.5 text-[11px] font-semibold ${cfg.cls}`}
    >
      {cfg.label}
    </span>
  );
}
