import { useEffect, useState } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { listAnalyses } from '../analysis/api/analysisApi.js';
import {
  approveSuggestion,
  createFixerSession,
  exportFixerResume,
  getFixerSession,
  listFixerSessions,
  patchLatexResume,
  previewFixerSession,
  rejectSuggestion,
  updateSuggestion,
} from './api/fixerApi.js';
import { SuggestionCard } from './SuggestionCard.jsx';
import { ResumePreviewPanel } from './ResumePreviewPanel.jsx';
import { formatTimestamp } from '../../utils/fileValidation.js';
import { PaginationControls } from '../../components/ui/PaginationControls.jsx';

const USABLE_ANALYSIS_STATUSES = new Set(['COMPLETED', 'PROVISIONAL']);

export function FixerPage() {
  const { sessionId: routeSessionId } = useParams();
  const [searchParams] = useSearchParams();
  const navigate = useNavigate();
  const queryClient = useQueryClient();

  const [selectedAnalysisId, setSelectedAnalysisId] = useState(
    searchParams.get('analysisId') || ''
  );
  const [activeSessionId, setActiveSessionId] = useState(routeSessionId || null);
  const [activeWorkspaceTab, setActiveWorkspaceTab] = useState('suggestions');
  const [statusFilter, setStatusFilter] = useState('ALL');
  const [exportMode, setExportMode] = useState('PRESERVE_ORIGINAL_DESIGN');
  const [exportingFormat, setExportingFormat] = useState(null);
  const [exportError, setExportError] = useState(null);
  const [sessionsPage, setSessionsPage] = useState(0);

  useEffect(() => {
    if (routeSessionId) {
      setActiveSessionId(routeSessionId);
    }
  }, [routeSessionId]);

  const analysesQuery = useQuery({
    queryKey: ['analyses'],
    queryFn: listAnalyses,
  });

  const sessionsQuery = useQuery({
    queryKey: sessionsPage === 0 ? ['fixer-sessions'] : ['fixer-sessions', sessionsPage],
    queryFn: () =>
      sessionsPage === 0
        ? listFixerSessions()
        : listFixerSessions(undefined, { page: sessionsPage }),
  });

  const eligibleAnalyses = (analysesQuery.data?.items ?? []).filter(
    (item) => USABLE_ANALYSIS_STATUSES.has(item.analysisStatus) && !item.resumeDeleted
  );
  const savedSessions = sessionsQuery.data?.items ?? [];
  const totalSessions = sessionsQuery.data?.totalCount ?? savedSessions.length;
  const hasMoreSessions = Boolean(sessionsQuery.data?.hasMore);

  useEffect(() => {
    if (eligibleAnalyses.length === 0) {
      if (selectedAnalysisId) setSelectedAnalysisId('');
    } else if (
      !selectedAnalysisId ||
      !eligibleAnalyses.some((item) => item.id === selectedAnalysisId)
    ) {
      setSelectedAnalysisId(eligibleAnalyses[0].id);
    }
  }, [eligibleAnalyses, selectedAnalysisId]);

  const sessionQuery = useQuery({
    queryKey: ['fixer-session', activeSessionId],
    queryFn: () => getFixerSession(activeSessionId),
    enabled: Boolean(activeSessionId),
  });

  const isSessionInvalidated = Boolean(
    sessionQuery.data &&
      (sessionQuery.data.sessionStatus === 'INVALIDATED' || sessionQuery.data.resumeDeleted)
  );

  const previewQuery = useQuery({
    queryKey: ['fixer-preview', activeSessionId, sessionQuery.data?.revisionNumber, exportMode],
    queryFn: () =>
      exportMode === 'PRESERVE_ORIGINAL_DESIGN'
        ? previewFixerSession(activeSessionId)
        : previewFixerSession(activeSessionId, exportMode),
    enabled: Boolean(activeSessionId && sessionQuery.data) && !isSessionInvalidated,
  });

  const generateMutation = useMutation({
    mutationFn: (analysisId) => createFixerSession(analysisId),
    onSuccess: (created) => {
      setActiveSessionId(created.id);
      setActiveWorkspaceTab('suggestions');
      setStatusFilter('ALL');
      queryClient.setQueryData(['fixer-session', created.id], created);
      queryClient.invalidateQueries({ queryKey: ['fixer-sessions'] });
      navigate(`/fixer/${created.id}`, { replace: true });
    },
  });

  const approveMutation = useMutation({
    mutationFn: ({ sessionId, suggestionId }) => approveSuggestion(sessionId, suggestionId),
    onSuccess: (updated) => syncSessionCache(updated),
  });

  const rejectMutation = useMutation({
    mutationFn: ({ sessionId, suggestionId }) => rejectSuggestion(sessionId, suggestionId),
    onSuccess: (updated) => syncSessionCache(updated),
  });

  const editMutation = useMutation({
    mutationFn: ({ sessionId, suggestionId, updatedText, approve }) =>
      updateSuggestion(sessionId, suggestionId, { updatedText, approve }),
    onSuccess: (updated) => syncSessionCache(updated),
  });

  function syncSessionCache(updated) {
    queryClient.setQueryData(['fixer-session', updated.id], updated);
    queryClient.invalidateQueries({ queryKey: ['fixer-preview', updated.id] });
    queryClient.invalidateQueries({ queryKey: ['fixer-sessions'] });
  }

  async function handleExport(format) {
    if (!activeSessionId) return;
    setExportError(null);
    setExportingFormat(format);
    try {
      if (format === 'original') {
        await exportFixerResume(activeSessionId, 'original');
      } else if (exportMode === 'PRESERVE_ORIGINAL_DESIGN') {
        await exportFixerResume(activeSessionId, format);
      } else {
        await exportFixerResume(activeSessionId, format, exportMode);
      }
    } catch (err) {
      setExportError(err.message || `Failed to export ${format.toUpperCase()} document.`);
    } finally {
      setExportingFormat(null);
    }
  }

  const activeSession =
    sessionQuery.data ??
    (generateMutation.data?.id === activeSessionId ? generateMutation.data : null);
  const isMutatingSuggestion =
    approveMutation.isPending || rejectMutation.isPending || editMutation.isPending;

  const filteredSuggestions = (activeSession?.suggestions ?? []).filter((s) =>
    statusFilter === 'ALL' ? true : s.status === statusFilter
  );

  const progress = activeSession?.progress ?? {
    total: 0,
    approved: 0,
    pending: 0,
    rejected: 0,
  };
  const decidedPercent =
    progress.total > 0
      ? Math.round(((progress.approved + progress.rejected) / progress.total) * 100)
      : 0;

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-semibold tracking-tight text-white">
          AI Resume Fixer
        </h1>
        <p className="mt-1 text-sm text-slate-400">
          Generate strictly evidence-backed resume improvements from your seven-agent hiring
          analysis. Approve, reject, or edit every suggestion before previewing and exporting PDF or
          DOCX. Your original resume is never overwritten.
        </p>
      </div>

      <div className="grid gap-6 lg:grid-cols-12">
        {/* Left column: Launch + Saved Sessions */}
        <div className="space-y-6 lg:col-span-4">
          <section className="space-y-4 rounded-xl border border-slate-800 bg-slate-900/70 p-5">
            <div>
              <h2 className="text-sm font-semibold text-white">New Optimization Session</h2>
              <p className="mt-0.5 text-xs text-slate-400">
                Select a completed analysis to generate grounded, anti-fabrication suggestions.
              </p>
            </div>

            {eligibleAnalyses.length === 0 ? (
              <div className="rounded-lg border border-amber-500/30 bg-amber-500/10 p-3 text-xs text-amber-200">
                No eligible completed analyses found.{' '}
                <Link to="/analyze" className="font-semibold underline">
                  Run a 7-agent analysis first
                </Link>
                .
              </div>
            ) : (
              <>
                <div>
                  <label
                    htmlFor="fixer-analysis-select"
                    className="block text-xs font-medium text-slate-300"
                  >
                    Completed Analysis
                  </label>
                  <select
                    id="fixer-analysis-select"
                    value={selectedAnalysisId}
                    onChange={(e) => setSelectedAnalysisId(e.target.value)}
                    className="mt-1.5 w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-xs text-slate-100 focus:border-indigo-500 focus:outline-none"
                  >
                    {eligibleAnalyses.map((item) => {
                      const score = item.alignmentScore ?? item.weightedScore;
                      return (
                        <option key={item.id} value={item.id}>
                          {(item.jobTitle || 'Role Analysis')} · {item.resumeFileName}
                          {score != null ? ` (${score}/100)` : ''}
                        </option>
                      );
                    })}
                  </select>
                </div>

                {generateMutation.error && (
                  <div
                    role="alert"
                    className="rounded-lg border border-rose-500/40 bg-rose-500/10 px-3 py-2 text-xs text-rose-200"
                  >
                    {generateMutation.error.message}
                  </div>
                )}

                <button
                  type="button"
                  disabled={!selectedAnalysisId || generateMutation.isPending}
                  onClick={() => generateMutation.mutate(selectedAnalysisId)}
                  className="w-full rounded-lg bg-indigo-600 px-4 py-2.5 text-xs font-semibold text-white transition hover:bg-indigo-500 disabled:cursor-not-allowed disabled:opacity-50"
                >
                  {generateMutation.isPending
                    ? 'Generating Evidence-Backed Suggestions...'
                    : 'Generate Suggestions'}
                </button>
              </>
            )}

            <div className="rounded-lg border border-slate-800 bg-slate-950/70 p-3 text-[11px] leading-relaxed text-slate-400">
              <strong className="text-slate-200">Anti-Fabrication Guarantee:</strong> HireLens never
              invents skills, metrics, years of experience, or credentials. Missing job requirements
              are separated as candidate-confirmation guidance.
            </div>
          </section>

          {/* Saved Sessions */}
          <section className="rounded-xl border border-slate-800 bg-slate-900/70 p-5">
            <div className="flex items-center justify-between">
              <h2 className="text-sm font-semibold text-white">Fixer Sessions</h2>
              <span className="text-xs text-slate-400">{totalSessions} saved</span>
            </div>

            {savedSessions.length === 0 ? (
              <p className="mt-3 text-xs text-slate-500">
                No optimization sessions created yet.
              </p>
            ) : (
              <ul className="mt-3 space-y-2">
                {savedSessions.map((item) => {
                  const isActive = item.id === activeSessionId;
                  return (
                    <li key={item.id}>
                      <button
                        type="button"
                        onClick={() => {
                          setActiveSessionId(item.id);
                          navigate(`/fixer/${item.id}`);
                        }}
                        className={`w-full rounded-lg border p-3 text-left transition ${
                          isActive
                            ? 'border-indigo-500/60 bg-indigo-500/10'
                            : 'border-slate-800 bg-slate-950/50 hover:border-slate-700'
                        }`}
                      >
                        <p className="truncate text-xs font-medium text-white">
                          {item.jobTitle || 'Resume Optimization'}
                        </p>
                        {item.sessionStatus === 'INVALIDATED' && (
                          <span className="mt-1 inline-block rounded border border-rose-500/40 bg-rose-500/10 px-1.5 py-0.5 text-[10px] font-semibold text-rose-300">
                            INVALIDATED
                          </span>
                        )}
                        <p className="mt-0.5 truncate text-[11px] text-slate-400">
                          {item.originalFileName} · {formatTimestamp(item.updatedAt || item.createdAt)}
                        </p>
                        <p className="mt-1.5 text-[11px] text-slate-300">
                          <span className="text-emerald-300">{item.approvedCount} approved</span> ·{' '}
                          <span className="text-slate-400">{item.pendingCount} pending</span> ·{' '}
                          <span className="text-rose-300">{item.rejectedCount} rejected</span>
                        </p>
                      </button>
                    </li>
                  );
                })}
              </ul>
            )}

            <PaginationControls
              page={sessionsPage}
              hasMore={hasMoreSessions}
              totalCount={totalSessions}
              onPageChange={setSessionsPage}
            />
          </section>
        </div>

        {/* Right column: Active Fixer Workspace */}
        <div className="space-y-5 lg:col-span-8">
          {sessionQuery.isError && !activeSession && (
            <div
              role="alert"
              className="rounded-xl border border-rose-500/40 bg-rose-500/10 p-5 text-xs text-rose-200"
            >
              <p className="font-semibold text-rose-100">Unable to load Resume Fixer session</p>
              <p className="mt-1">
                {sessionQuery.error?.message ||
                  'The requested Fixer session could not be retrieved.'}
              </p>
            </div>
          )}

          {!activeSession && !sessionQuery.isLoading && !sessionQuery.isError && (
            <div className="rounded-xl border border-dashed border-slate-800 bg-slate-900/40 p-10 text-center">
              <p className="text-sm font-medium text-slate-200">
                Select a completed analysis and generate optimization suggestions
              </p>
              <p className="mt-1 text-xs text-slate-400">
                Every suggestion shows original vs. proposed wording, job requirement mapping, and
                verbatim resume evidence so you stay in full control.
              </p>
            </div>
          )}

          {sessionQuery.isLoading && (
            <div className="rounded-xl border border-slate-800 bg-slate-900/70 p-6 text-sm text-slate-400">
              Loading fixer session...
            </div>
          )}

          {activeSession && (
            <>
              {isSessionInvalidated && (
                <div
                  role="alert"
                  className="rounded-xl border border-rose-500/40 bg-rose-500/10 p-4 text-xs text-rose-100"
                >
                  <p className="font-semibold uppercase tracking-wider text-rose-200">
                    Session Invalidated — Source Resume Deleted
                  </p>
                  <p className="mt-1 leading-relaxed text-rose-100/90">
                    {activeSession.invalidationReason ||
                      'The source resume was deleted. All resume-derived text and revision payloads were scrubbed for privacy. Editing, approval, preview, and export are disabled.'}
                  </p>
                </div>
              )}

              {/* Session Header + Approval Progress */}
              <section className="rounded-xl border border-slate-800 bg-slate-900/70 p-5">
                <div className="flex flex-wrap items-start justify-between gap-3">
                  <div>
                    <div className="flex flex-wrap items-center gap-2">
                      {isSessionInvalidated ? (
                        <span className="rounded border border-rose-500/40 bg-rose-500/15 px-2 py-0.5 text-[11px] font-semibold text-rose-200">
                          INVALIDATED · Resume Text Scrubbed
                        </span>
                      ) : (
                        <span className="rounded border border-emerald-500/30 bg-emerald-500/10 px-2 py-0.5 text-[11px] font-medium text-emerald-300">
                          Original Resume Untouched
                        </span>
                      )}
                      <span className="rounded border border-slate-700 bg-slate-950 px-2 py-0.5 text-[11px] text-slate-300">
                        Revision v{activeSession.revisionNumber}
                      </span>
                      {activeSession.rejectedByGuardrailCount > 0 && (
                        <span className="rounded border border-amber-500/30 bg-amber-500/10 px-2 py-0.5 text-[11px] text-amber-200">
                          {activeSession.rejectedByGuardrailCount} ungrounded AI draft
                          {activeSession.rejectedByGuardrailCount === 1 ? '' : 's'} auto-blocked
                        </span>
                      )}
                    </div>
                    <h2 className="mt-2 text-lg font-semibold text-white">
                      {activeSession.jobTitle || 'Resume Optimization Session'}
                    </h2>
                    <p className="mt-0.5 text-xs text-slate-400">
                      Source resume: <span className="text-slate-200">{activeSession.originalFileName}</span>
                    </p>
                  </div>

                  <div className="flex gap-2">
                    <button
                      type="button"
                      disabled={isSessionInvalidated || Boolean(exportingFormat)}
                      onClick={() => handleExport('pdf')}
                      className="rounded-lg bg-indigo-600 px-3 py-1.5 text-xs font-semibold text-white hover:bg-indigo-500 disabled:cursor-not-allowed disabled:opacity-45"
                    >
                      {exportingFormat === 'pdf' ? 'Exporting...' : 'Export PDF'}
                    </button>
                    <button
                      type="button"
                      disabled={isSessionInvalidated || Boolean(exportingFormat)}
                      onClick={() => handleExport('docx')}
                      className="rounded-lg border border-indigo-500/40 bg-indigo-500/15 px-3 py-1.5 text-xs font-semibold text-indigo-200 hover:bg-indigo-500/25 disabled:cursor-not-allowed disabled:opacity-45"
                    >
                      {exportingFormat === 'docx' ? 'Exporting...' : 'Export DOCX'}
                    </button>
                  </div>
                </div>

                <p className="mt-3 text-xs leading-relaxed text-slate-300">
                  {activeSession.optimizationSummary}
                </p>

                {/* Approval Progress Bar */}
                <div className="mt-4 space-y-2 border-t border-slate-800 pt-4">
                  <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
                    <span className="font-medium text-slate-200">
                      Approval Progress ({decidedPercent}% reviewed)
                    </span>
                    <span className="text-slate-400">
                      <strong className="text-emerald-300">{progress.approved}</strong> Approved ·{' '}
                      <strong className="text-slate-200">{progress.pending}</strong> Pending ·{' '}
                      <strong className="text-rose-300">{progress.rejected}</strong> Rejected
                    </span>
                  </div>
                  <div className="h-2 w-full overflow-hidden rounded-full bg-slate-800">
                    <div
                      className="h-full bg-emerald-500 transition-all"
                      style={{
                        width: `${progress.total ? Math.round((progress.approved / progress.total) * 100) : 0}%`,
                      }}
                    />
                  </div>
                </div>

                {/* Workspace Tabs */}
                <div className="mt-4 flex flex-wrap items-center justify-between gap-3 border-t border-slate-800 pt-4">
                  <div role="tablist" className="flex gap-2">
                    <button
                      type="button"
                      role="tab"
                      aria-selected={activeWorkspaceTab === 'suggestions'}
                      onClick={() => setActiveWorkspaceTab('suggestions')}
                      className={`rounded-lg px-3.5 py-1.5 text-xs font-semibold transition ${
                        activeWorkspaceTab === 'suggestions'
                          ? 'bg-indigo-600 text-white'
                          : 'bg-slate-950 text-slate-400 hover:text-slate-200'
                      }`}
                    >
                      Suggestions ({progress.total})
                    </button>
                    <button
                      type="button"
                      role="tab"
                      disabled={isSessionInvalidated}
                      aria-selected={activeWorkspaceTab === 'preview'}
                      onClick={() => setActiveWorkspaceTab('preview')}
                      className={`rounded-lg px-3.5 py-1.5 text-xs font-semibold transition disabled:cursor-not-allowed disabled:opacity-45 ${
                        activeWorkspaceTab === 'preview'
                          ? 'bg-indigo-600 text-white'
                          : 'bg-slate-950 text-slate-400 hover:text-slate-200'
                      }`}
                    >
                      Live Preview &amp; Export ({progress.approved} applied)
                    </button>
                  </div>

                  {activeWorkspaceTab === 'suggestions' && (
                    <div className="flex gap-1 text-[11px]">
                      {['ALL', 'PENDING', 'APPROVED', 'REJECTED'].map((filter) => (
                        <button
                          key={filter}
                          type="button"
                          onClick={() => setStatusFilter(filter)}
                          className={`rounded-md px-2.5 py-1 font-medium ${
                            statusFilter === filter
                              ? 'bg-slate-800 text-white'
                              : 'text-slate-400 hover:text-slate-200'
                          }`}
                        >
                          {filter}
                        </button>
                      ))}
                    </div>
                  )}
                </div>
              </section>

              {activeWorkspaceTab === 'suggestions' ? (
                <div className="space-y-4">
                  {filteredSuggestions.length === 0 ? (
                    <div className="rounded-xl border border-slate-800 bg-slate-900/50 p-6 text-center text-xs text-slate-400">
                      No suggestions match the selected status filter.
                    </div>
                  ) : (
                    filteredSuggestions.map((suggestion) => (
                      <SuggestionCard
                        key={suggestion.id}
                        suggestion={suggestion}
                        isBusy={isMutatingSuggestion || isSessionInvalidated}
                        isInvalidated={isSessionInvalidated}
                        onApprove={(suggestionId) =>
                          approveMutation.mutate({ sessionId: activeSession.id, suggestionId })
                        }
                        onReject={(suggestionId) =>
                          rejectMutation.mutate({ sessionId: activeSession.id, suggestionId })
                        }
                        onSaveEdit={(suggestionId, updatedText, approve) =>
                          editMutation.mutateAsync({
                            sessionId: activeSession.id,
                            suggestionId,
                            updatedText,
                            approve,
                          })
                        }
                      />
                    ))
                  )}

                  {/* Missing Skills Candidate-Confirmation Guidance */}
                  {activeSession.missingSkillRecommendations?.length > 0 && (
                    <section className="rounded-xl border border-amber-500/35 bg-amber-500/10 p-5">
                      <h3 className="text-sm font-semibold text-amber-100">
                        Missing Job Requirements — Candidate Input Required
                      </h3>
                      <p className="mt-1 text-xs text-amber-200/90">
                        These skills appeared in the job description but were not evidenced in your
                        resume. HireLens will never invent them for you—add them only if you
                        genuinely have hands-on experience.
                      </p>
                      <div className="mt-3 space-y-2.5">
                        {activeSession.missingSkillRecommendations.map((item, idx) => (
                          <div
                            key={`${item.skillName}-${idx}`}
                            className="rounded-lg border border-amber-500/25 bg-slate-950/70 p-3.5 text-xs"
                          >
                            <div className="flex flex-wrap items-center justify-between gap-2">
                              <span className="font-semibold text-amber-200">{item.skillName}</span>
                              <span className="text-[11px] text-slate-400">
                                Requirement: {item.relatedJobRequirement}
                              </span>
                            </div>
                            <p className="mt-1 text-slate-200">{item.recommendation}</p>
                            <p className="mt-1 text-[11px] text-amber-300/90">
                              {item.candidateActionNote}
                            </p>
                          </div>
                        ))}
                      </div>
                    </section>
                  )}
                </div>
              ) : (
                <ResumePreviewPanel
                  preview={previewQuery.data}
                  isLoading={previewQuery.isLoading}
                  error={previewQuery.error}
                  exportMode={exportMode}
                  onExportModeChange={(nextMode) => {
                    setExportError(null);
                    setExportMode(nextMode);
                  }}
                  onExportPdf={() => handleExport('pdf')}
                  onExportDocx={() => handleExport('docx')}
                  onDownloadOriginal={() => handleExport('original')}
                  onPatchLatex={(latexSource) => patchLatexResume(activeSessionId, latexSource)}
                  exportingFormat={exportingFormat}
                  exportError={exportError}
                />
              )}
            </>
          )}
        </div>
      </div>
    </div>
  );
}
