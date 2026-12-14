import { useState } from 'react';
import {
  formatFileSize,
  formatTimestamp,
  getScoreTone,
} from '../../utils/fileValidation.js';
import { PaginationControls } from '../../components/ui/PaginationControls.jsx';

export function ResumeLibrary({
  resumes,
  totalCount,
  page = 0,
  hasMore = false,
  onPageChange,
  selectedId,
  isLoading,
  isError,
  error,
  onSelect,
  onDelete,
  deletingId,
  onRetry,
}) {
  const [confirmDeleteId, setConfirmDeleteId] = useState(null);
  const displayedCount = typeof totalCount === 'number' ? totalCount : resumes.length;

  return (
    <section className="rounded-xl border border-slate-800 bg-slate-900/70 p-5">
      <div className="flex items-center justify-between gap-2">
        <div>
          <h2 className="text-sm font-semibold text-white">Resume Library</h2>
          <p className="mt-0.5 text-xs text-slate-400">
            {displayedCount} {displayedCount === 1 ? 'document' : 'documents'} stored
          </p>
        </div>
        {isError && (
          <button
            type="button"
            onClick={onRetry}
            className="rounded-md border border-slate-700 bg-slate-800 px-2.5 py-1 text-xs text-slate-200 hover:bg-slate-700"
          >
            Retry
          </button>
        )}
      </div>

      <div className="mt-4 space-y-2.5">
        {isLoading && (
          <div className="space-y-2.5" aria-busy="true">
            {[1, 2, 3].map((row) => (
              <div
                key={row}
                className="h-20 animate-pulse rounded-lg border border-slate-800 bg-slate-950/60"
              />
            ))}
          </div>
        )}

        {isError && (
          <div
            role="alert"
            className="rounded-lg border border-rose-500/30 bg-rose-500/10 p-3 text-xs text-rose-200"
          >
            Unable to load resume library: {error?.message || 'Unexpected error.'}
          </div>
        )}

        {!isLoading && !isError && resumes.length === 0 && (
          <div className="rounded-lg border border-dashed border-slate-800 bg-slate-950/40 px-4 py-8 text-center">
            <p className="text-xs font-medium text-slate-300">No resumes uploaded yet</p>
            <p className="mt-1 text-[11px] text-slate-500">
              Upload a PDF or DOCX resume above to inspect extracted text and structural ATS checks.
            </p>
          </div>
        )}

        {!isLoading &&
          !isError &&
          resumes.map((resume) => {
            const isSelected = resume.id === selectedId;
            const tone = getScoreTone(resume.structuralScore);
            const isConfirming = confirmDeleteId === resume.id;
            const isDeleting = deletingId === resume.id;

            return (
              <div
                key={resume.id}
                className={`rounded-lg border transition ${
                  isSelected
                    ? 'border-indigo-500/60 bg-slate-950'
                    : 'border-slate-800 bg-slate-950/50 hover:border-slate-700'
                }`}
              >
                <div className="flex items-start justify-between gap-3 p-3.5">
                  <button
                    type="button"
                    onClick={() => onSelect(resume.id)}
                    className="min-w-0 flex-1 text-left"
                  >
                    <div className="flex items-center gap-2">
                      <span className="rounded border border-slate-700 bg-slate-900 px-1.5 py-0.5 font-mono text-[10px] font-medium text-slate-300">
                        {resume.documentType}
                      </span>
                      <p className="truncate text-sm font-medium text-slate-100">
                        {resume.originalFileName}
                      </p>
                    </div>

                    <div className="mt-1.5 flex flex-wrap items-center gap-x-3 gap-y-1 text-[11px] text-slate-400">
                      <span>{formatFileSize(resume.fileSizeBytes)}</span>
                      <span>
                        {resume.pageCount} {resume.pageCount === 1 ? 'page' : 'pages'}
                      </span>
                      <span>{resume.wordCount} words</span>
                      <span>{formatTimestamp(resume.createdAt)}</span>
                    </div>

                    {resume.isLikelyScanned && (
                      <p className="mt-1.5 text-[11px] font-medium text-amber-300">
                        Likely scanned / low text density
                      </p>
                    )}
                  </button>

                  <div className="flex shrink-0 flex-col items-end gap-2">
                    <span
                      className={`rounded-full border px-2.5 py-0.5 text-xs font-semibold tabular-nums ${tone.badge}`}
                    >
                      {resume.structuralScore}/100
                    </span>
                    <button
                      type="button"
                      disabled={isDeleting}
                      onClick={() =>
                        setConfirmDeleteId(isConfirming ? null : resume.id)
                      }
                      className="text-[11px] text-slate-500 transition hover:text-rose-400 disabled:opacity-50"
                    >
                      {isDeleting ? 'Deleting...' : 'Delete'}
                    </button>
                  </div>
                </div>

                {isConfirming && (
                  <div className="space-y-2.5 border-t border-slate-800 bg-slate-900/90 px-3.5 py-3 text-[11px]">
                    <p className="font-medium text-slate-200">
                      Choose how to delete this resume:
                    </p>
                    <ul className="space-y-1 text-slate-400">
                      <li>
                        <span className="font-medium text-slate-200">Delete Resume Only:</span>{' '}
                        Removes stored resume text, strips personal profile links from snapshots,
                        halts any in-progress runs, and invalidates/scrubs Resume Fixer sessions
                        while preserving completed hiring reports (scores, structural metrics, and
                        cited report excerpts).
                      </li>
                      <li>
                        <span className="font-medium text-rose-300">Delete All Related Data:</span>{' '}
                        Permanently deletes this resume, all associated analyses (including report
                        excerpts), resume-linked AI usage telemetry, and all Resume Fixer sessions
                        and revision history.
                      </li>
                    </ul>
                    <div className="flex flex-wrap items-center justify-end gap-2 pt-1">
                      <button
                        type="button"
                        onClick={() => setConfirmDeleteId(null)}
                        className="rounded border border-slate-700 px-2.5 py-1 text-slate-300 transition hover:bg-slate-800"
                      >
                        Cancel
                      </button>
                      <button
                        type="button"
                        disabled={isDeleting}
                        onClick={() => {
                          setConfirmDeleteId(null);
                          onDelete(resume.id, { cascade: false });
                        }}
                        className="rounded border border-amber-500/40 bg-amber-500/15 px-2.5 py-1 font-medium text-amber-200 transition hover:bg-amber-500/25 disabled:opacity-50"
                      >
                        Delete Resume Only
                      </button>
                      <button
                        type="button"
                        disabled={isDeleting}
                        onClick={() => {
                          setConfirmDeleteId(null);
                          onDelete(resume.id, { cascade: true });
                        }}
                        className="rounded bg-rose-600 px-2.5 py-1 font-medium text-white transition hover:bg-rose-500 disabled:opacity-50"
                      >
                        Delete All Related Data
                      </button>
                    </div>
                  </div>
                )}
              </div>
            );
          })}
      </div>

      {onPageChange && (
        <PaginationControls
          page={page}
          hasMore={hasMore}
          totalCount={displayedCount}
          onPageChange={onPageChange}
        />
      )}
    </section>
  );
}
