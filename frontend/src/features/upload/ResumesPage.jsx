import { useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  deleteResume,
  getResume,
  listResumes,
  uploadResume,
} from './api/resumeApi.js';
import { ResumeDropzone } from './ResumeDropzone.jsx';
import { ResumeLibrary } from './ResumeLibrary.jsx';
import { StructuralAtsCard } from './StructuralAtsCard.jsx';
import { ExtractedTextPreview } from './ExtractedTextPreview.jsx';

export function ResumesPage() {
  const queryClient = useQueryClient();
  const [selectedId, setSelectedId] = useState(null);
  const [page, setPage] = useState(0);
  const [uploadProgress, setUploadProgress] = useState(0);
  const [lastUploaded, setLastUploaded] = useState(null);
  const [deleteError, setDeleteError] = useState(null);
  const [deleteNotice, setDeleteNotice] = useState(null);

  const listQuery = useQuery({
    queryKey: page === 0 ? ['resumes'] : ['resumes', page],
    queryFn: () => (page === 0 ? listResumes() : listResumes({ page })),
  });

  const resumes = listQuery.data?.items ?? [];
  const totalResumes = listQuery.data?.totalCount ?? resumes.length;
  const hasMoreResumes = Boolean(listQuery.data?.hasMore);

  useEffect(() => {
    if (!selectedId && resumes.length > 0) {
      setSelectedId(resumes[0].id);
    } else if (selectedId && resumes.length > 0 && !resumes.some((r) => r.id === selectedId)) {
      setSelectedId(resumes[0].id);
    } else if (resumes.length === 0) {
      setSelectedId(null);
    }
  }, [resumes, selectedId]);

  const deleteMutation = useMutation({
    mutationFn: ({ id, cascade = false }) => deleteResume(id, { cascade }),
    onMutate: async ({ id }) => {
      setDeleteError(null);
      setDeleteNotice(null);
      await queryClient.cancelQueries({ queryKey: ['resume', id] });
    },
    onSuccess: (result, { id: deletedId, cascade }) => {
      if (lastUploaded?.id === deletedId) {
        setLastUploaded(null);
      }
      if (selectedId === deletedId) {
        setSelectedId(null);
      }
      const activeListKey = page === 0 ? ['resumes'] : ['resumes', page];
      let movedToPreviousPage = false;
      queryClient.setQueryData(activeListKey, (prev) => {
        if (!prev?.items) return prev;
        const remaining = prev.items.filter((item) => item.id !== deletedId);
        const currentPage = prev.page ?? page;
        const pageSize = prev.size ?? 20;
        const nextTotal = Math.max(0, (prev.totalCount ?? prev.items.length) - 1);
        const nextHasMore = (currentPage + 1) * pageSize < nextTotal;
        if (remaining.length === 0 && currentPage > 0) {
          movedToPreviousPage = true;
        }
        return {
          ...prev,
          items: remaining,
          totalCount: nextTotal,
          page: currentPage,
          size: pageSize,
          hasMore: nextHasMore,
        };
      });
      if (movedToPreviousPage) {
        setPage((prevPage) => Math.max(0, prevPage - 1));
      }
      queryClient.removeQueries({ queryKey: ['resume', deletedId], exact: true });
      queryClient.invalidateQueries({ queryKey: ['resumes'] });
      queryClient.invalidateQueries({ queryKey: ['analyses'] });
      queryClient.invalidateQueries({ queryKey: ['analysis'] });
      queryClient.invalidateQueries({ queryKey: ['fixer-sessions'] });
      queryClient.invalidateQueries({ queryKey: ['fixer-session'] });
      queryClient.invalidateQueries({ queryKey: ['fixer-preview'] });

      const isCascade = result?.deletionMode === 'CASCADE' || Boolean(cascade);
      const analysesCount = result?.affectedAnalysesCount ?? 0;
      const fixerCount = result?.affectedFixerSessionsCount ?? 0;
      if (isCascade) {
        setDeleteNotice(
          `Permanently deleted resume and all related data (${analysesCount} ${
            analysesCount === 1 ? 'analysis' : 'analyses'
          } and ${fixerCount} Resume Fixer ${
            fixerCount === 1 ? 'session' : 'sessions'
          } removed).`
        );
      } else {
        setDeleteNotice(
          `Deleted stored resume text (${analysesCount} completed ${
            analysesCount === 1 ? 'report' : 'reports'
          } preserved; ${fixerCount} Resume Fixer ${
            fixerCount === 1 ? 'session' : 'sessions'
          } invalidated and scrubbed).`
        );
      }
    },
    onError: (err) => {
      setDeleteNotice(null);
      setDeleteError(err?.message || 'Failed to delete resume.');
    },
  });

  const detailQuery = useQuery({
    queryKey: ['resume', selectedId],
    queryFn: () => getResume(selectedId),
    enabled:
      Boolean(selectedId) &&
      !(deleteMutation.isPending && deleteMutation.variables?.id === selectedId),
  });

  const uploadMutation = useMutation({
    mutationFn: ({ file, seniorityProfile }) =>
      uploadResume(file, {
        seniorityProfile,
        onProgress: (pct) => setUploadProgress(pct),
      }),
    onMutate: () => {
      setUploadProgress(0);
      setLastUploaded(null);
      setDeleteError(null);
      setDeleteNotice(null);
    },
    onSuccess: (created) => {
      setLastUploaded(created);
      setSelectedId(created.id);
      if (page !== 0) {
        setPage(0);
      }
      queryClient.setQueryData(['resume', created.id], created);
      queryClient.invalidateQueries({ queryKey: ['resumes'] });
    },
  });

  const activeResume =
    detailQuery.data ||
    (lastUploaded && lastUploaded.id === selectedId ? lastUploaded : null);

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div>
          <h1 className="text-2xl font-semibold tracking-tight text-white">
            Resume Ingestion &amp; Structural ATS Check
          </h1>
          <p className="mt-1 text-sm text-slate-400">
            Upload a PDF or DOCX resume to verify machine-readability, inspect extracted text,
            and review configurable structural ATS diagnostics.
          </p>
        </div>
      </div>

      {deleteNotice && (
        <div
          role="status"
          className="flex items-center justify-between gap-3 rounded-lg border border-emerald-500/30 bg-emerald-500/10 px-4 py-2.5 text-xs text-emerald-200"
        >
          <span>{deleteNotice}</span>
          <button
            type="button"
            onClick={() => setDeleteNotice(null)}
            className="text-emerald-300/80 hover:text-emerald-100"
          >
            Dismiss
          </button>
        </div>
      )}

      {deleteError && (
        <div
          role="alert"
          className="rounded-lg border border-rose-500/30 bg-rose-500/10 px-4 py-2.5 text-xs text-rose-200"
        >
          {deleteError}
        </div>
      )}

      <div className="grid gap-6 lg:grid-cols-12">
        <div className="space-y-6 lg:col-span-5">
          <ResumeDropzone
            onUpload={(file, seniorityProfile) =>
              uploadMutation.mutate({ file, seniorityProfile })
            }
            isUploading={uploadMutation.isPending}
            uploadProgress={uploadProgress}
            uploadError={uploadMutation.error}
            lastUploaded={lastUploaded}
            onClearFeedback={() => {
              uploadMutation.reset();
              setLastUploaded(null);
            }}
          />

          <ResumeLibrary
            resumes={resumes}
            totalCount={totalResumes}
            page={page}
            hasMore={hasMoreResumes}
            onPageChange={setPage}
            selectedId={selectedId}
            isLoading={listQuery.isLoading}
            isError={listQuery.isError}
            error={listQuery.error}
            onSelect={(id) => setSelectedId(id)}
            onDelete={(id, options = {}) =>
              deleteMutation.mutate({ id, cascade: Boolean(options.cascade) })
            }
            deletingId={deleteMutation.isPending ? deleteMutation.variables?.id : null}
            onRetry={() => listQuery.refetch()}
          />
        </div>

        <div className="space-y-6 lg:col-span-7">
          {!selectedId && !listQuery.isLoading && (
            <div className="flex min-h-[360px] flex-col items-center justify-center rounded-xl border border-dashed border-slate-800 bg-slate-900/40 p-8 text-center">
              <p className="text-sm font-medium text-slate-200">
                Select or upload a resume to inspect
              </p>
              <p className="mt-1.5 max-w-md text-xs text-slate-400">
                You will see a transparent 0–100 structural score breakdown across five
                configurable criteria, detected sections, formatting warnings, and the exact
                extracted text.
              </p>
            </div>
          )}

          {selectedId && detailQuery.isLoading && !activeResume && (
            <div className="space-y-4" aria-busy="true">
              <div className="h-64 animate-pulse rounded-xl border border-slate-800 bg-slate-900/60" />
              <div className="h-48 animate-pulse rounded-xl border border-slate-800 bg-slate-900/60" />
            </div>
          )}

          {selectedId && detailQuery.isError && !activeResume && (
            <div
              role="alert"
              className="rounded-xl border border-rose-500/30 bg-rose-500/10 p-5 text-xs text-rose-200"
            >
              Failed to load resume details: {detailQuery.error?.message}
            </div>
          )}

          {activeResume && (
            <>
              <StructuralAtsCard resume={activeResume} />
              <ExtractedTextPreview
                extractedText={activeResume.extractedText}
                extractedTextPreview={activeResume.extractedTextPreview}
              />
            </>
          )}
        </div>
      </div>
    </div>
  );
}
