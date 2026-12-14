const VARIANTS = {
  success: 'border-emerald-500/30 bg-emerald-500/10 text-emerald-300',
  warning: 'border-amber-500/30 bg-amber-500/10 text-amber-300',
  error: 'border-rose-500/30 bg-rose-500/10 text-rose-300',
  neutral: 'border-slate-700 bg-slate-800 text-slate-300',
};

export function StatusBadge({ variant = 'neutral', label }) {
  const classes = VARIANTS[variant] ?? VARIANTS.neutral;
  return (
    <span
      className={`inline-flex items-center rounded-full border px-2.5 py-0.5 text-xs font-medium ${classes}`}
    >
      {label}
    </span>
  );
}
