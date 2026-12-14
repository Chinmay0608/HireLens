const SALARY_BADGE_CONFIG = {
  VERIFIED_AT_OR_ABOVE_MINIMUM: {
    label: 'Verified ≥ ₹10 LPA',
    pillClass: 'border-emerald-500/40 bg-emerald-950/50 text-emerald-200',
  },
  RANGE_OVERLAPS_MINIMUM: {
    label: 'Range Overlaps ₹10 LPA',
    pillClass: 'border-sky-500/40 bg-sky-950/50 text-sky-200',
  },
  UNDISCLOSED: {
    label: 'Undisclosed · Manual Review',
    pillClass: 'border-amber-500/40 bg-amber-950/50 text-amber-200',
  },
  BELOW_MINIMUM: {
    label: 'Below Minimum',
    pillClass: 'border-rose-500/40 bg-rose-950/50 text-rose-200',
  },
  CONFLICTING_OR_UNVERIFIED: {
    label: 'Conflicting / Unverified',
    pillClass: 'border-orange-500/40 bg-orange-950/50 text-orange-200',
  },
};

function formatLpaRange(minLpa, maxLpa) {
  const fmt = (val) => {
    const rounded = Math.round(val * 10) / 10;
    return Number.isInteger(rounded) ? String(rounded) : rounded.toFixed(1);
  };
  if (typeof minLpa === 'number' && typeof maxLpa === 'number') {
    if (Math.abs(minLpa - maxLpa) < 0.01) {
      return `₹${fmt(minLpa)} LPA`;
    }
    return `₹${fmt(minLpa)}–${fmt(maxLpa)} LPA`;
  }
  if (typeof minLpa === 'number') {
    return `₹${fmt(minLpa)}+ LPA`;
  }
  if (typeof maxLpa === 'number') {
    return `Up to ₹${fmt(maxLpa)} LPA`;
  }
  return null;
}

export function SalaryStatusBadge({
  classification,
  parsedMinInrLpa,
  parsedMaxInrLpa,
  evidenceSnippets = [],
  showSnippet = false,
}) {
  const config = SALARY_BADGE_CONFIG[classification] ?? {
    label: classification || 'Unknown Compensation',
    pillClass: 'border-slate-700 bg-slate-900 text-slate-300',
  };
  const rangeText = formatLpaRange(parsedMinInrLpa, parsedMaxInrLpa);
  const primarySnippet =
    Array.isArray(evidenceSnippets) && evidenceSnippets.length > 0 ? evidenceSnippets[0] : null;

  return (
    <div className="inline-flex flex-col items-start gap-1">
      <span
        className={`inline-flex items-center gap-1.5 rounded-full border px-2.5 py-0.5 text-[11px] font-medium ${config.pillClass}`}
      >
        <span>{config.label}</span>
        {rangeText && <span className="font-semibold">({rangeText})</span>}
      </span>
      {showSnippet && primarySnippet && (
        <span
          className="max-w-md truncate text-[11px] text-slate-400"
          title={primarySnippet}
        >
          Evidence: “{primarySnippet}”
        </span>
      )}
    </div>
  );
}
