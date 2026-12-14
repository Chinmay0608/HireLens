export function PaginationControls({ page = 0, hasMore = false, totalCount, onPageChange }) {
  if (page === 0 && !hasMore) {
    return null;
  }

  return (
    <div className="mt-3 flex items-center justify-between border-t border-slate-800 pt-3 text-xs">
      <button
        type="button"
        disabled={page <= 0}
        onClick={() => onPageChange(Math.max(0, page - 1))}
        className="rounded-md border border-slate-700 bg-slate-900 px-2.5 py-1 text-slate-200 transition hover:bg-slate-800 disabled:cursor-not-allowed disabled:opacity-40"
      >
        Previous
      </button>

      <span className="text-[11px] text-slate-400">
        Page {page + 1}
        {typeof totalCount === 'number' ? ` · ${totalCount} total` : ''}
      </span>

      <button
        type="button"
        disabled={!hasMore}
        onClick={() => onPageChange(page + 1)}
        className="rounded-md border border-slate-700 bg-slate-900 px-2.5 py-1 text-slate-200 transition hover:bg-slate-800 disabled:cursor-not-allowed disabled:opacity-40"
      >
        Next
      </button>
    </div>
  );
}
