import { useEffect, useState } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { listResumes } from '../upload/api/resumeApi.js';
import {
  createMultiAgentAnalysis,
  getAnalysis,
  listAnalyses,
} from './api/analysisApi.js';
import { useAnalysisProgress } from './hooks/useAnalysisProgress.js';
import { MultiAgentProgressPanel } from './MultiAgentProgressPanel.jsx';
import { FinalHiringReportView } from './FinalHiringReportView.jsx';
import { AtsGatekeeperReportView } from './AtsGatekeeperReportView.jsx';
import {
  formatTimestamp,
  getScoreTone,
  SENIORITY_PROFILES,
} from '../../utils/fileValidation.js';
import { PaginationControls } from '../../components/ui/PaginationControls.jsx';

const MIN_JD_CHARS = 50;
const MAX_JD_CHARS = 20000;
const RUNNING_STATUSES = new Set(['PENDING', 'PROCESSING']);

export function AnalyzePage() {
  const { id: routeAnalysisId } = useParams();
  const [searchParams] = useSearchParams();
  const navigate = useNavigate();
  const queryClient = useQueryClient();

  const [selectedResumeId, setSelectedResumeId] = useState(searchParams.get('resumeId') || '');
  const [jobTitle, setJobTitle] = useState('');
  const [seniorityLevel, setSeniorityLevel] = useState('MID_LEVEL');
  const [jobDescription, setJobDescription] = useState('');
  const [formError, setFormError] = useState(null);
  const [activeAnalysisId, setActiveAnalysisId] = useState(routeAnalysisId || null);
  const [analysesPage, setAnalysesPage] = useState(0);

  useEffect(() => {
    if (routeAnalysisId) {
      setActiveAnalysisId(routeAnalysisId);
    }
  }, [routeAnalysisId]);

  const resumesQuery = useQuery({
    queryKey: ['resumes'],
    queryFn: listResumes,
  });

  const analysesListQuery = useQuery({
    queryKey: analysesPage === 0 ? ['analyses'] : ['analyses', analysesPage],
    queryFn: () => (analysesPage === 0 ? listAnalyses() : listAnalyses({ page: analysesPage })),
  });

  const resumes = resumesQuery.data?.items ?? [];
  const analyses = analysesListQuery.data?.items ?? [];
  const totalAnalyses = analysesListQuery.data?.totalCount ?? analyses.length;
  const hasMoreAnalyses = Boolean(analysesListQuery.data?.hasMore);

  useEffect(() => {
    if (resumes.length === 0) {
      if (selectedResumeId) setSelectedResumeId('');
    } else if (!selectedResumeId || !resumes.some((r) => r.id === selectedResumeId)) {
      setSelectedResumeId(resumes[0].id);
    }
  }, [resumes, selectedResumeId]);

  const activeAnalysisQuery = useQuery({
    queryKey: ['analysis', activeAnalysisId],
    queryFn: () => getAnalysis(activeAnalysisId),
    enabled: Boolean(activeAnalysisId),
  });

  const analyzeMutation = useMutation({
    mutationFn: createMultiAgentAnalysis,
    onMutate: () => {
      setFormError(null);
    },
    onSuccess: (accepted) => {
      setActiveAnalysisId(accepted.id);
      queryClient.setQueryData(['analysis', accepted.id], accepted);
      queryClient.invalidateQueries({ queryKey: ['analyses'] });
      navigate(`/analyses/${accepted.id}`, { replace: true });
    },
  });

  const activeAnalysis =
    activeAnalysisQuery.data ??
    (analyzeMutation.data?.id === activeAnalysisId ? analyzeMutation.data : null);
  const isRunning = Boolean(
    activeAnalysisId &&
      activeAnalysis &&
      RUNNING_STATUSES.has(activeAnalysis.analysisStatus)
  );
  const isFailedWithoutReport = Boolean(
    !isRunning &&
      activeAnalysis &&
      activeAnalysis.analysisStatus === 'FAILED' &&
      !activeAnalysis.finalHiringReport
  );

  function handleRetryFailedAnalysis(failedAnalysis) {
    if (!failedAnalysis) return;
    setFormError(null);
    analyzeMutation.reset();

    if (failedAnalysis.resumeDeleted) {
      setFormError(
        'The source resume for this failed analysis was deleted. Select another resume or upload a new one to retry.'
      );
      return;
    }

    const retryResumeId = failedAnalysis.resumeId || selectedResumeId;
    const retryJobTitle = failedAnalysis.jobTitle || '';
    const retryJobDescription = (failedAnalysis.jobDescription || '').trim();
    const retrySeniority = failedAnalysis.seniorityLevel || seniorityLevel || 'MID_LEVEL';

    if (retryResumeId) setSelectedResumeId(retryResumeId);
    setJobTitle(retryJobTitle);
    if (retryJobDescription) setJobDescription(retryJobDescription);
    setSeniorityLevel(retrySeniority);

    if (retryResumeId && retryJobDescription.length >= MIN_JD_CHARS) {
      analyzeMutation.mutate({
        resumeId: retryResumeId,
        jobTitle: retryJobTitle,
        jobDescription: retryJobDescription,
        seniorityLevel: retrySeniority,
      });
    }
  }

  const { statusSnapshot, transportMode, recentEvents } = useAnalysisProgress(
    activeAnalysisId,
    isRunning,
    {
      onTerminal: () => {
        queryClient.invalidateQueries({ queryKey: ['analysis', activeAnalysisId] });
        queryClient.invalidateQueries({ queryKey: ['analyses'] });
      },
    }
  );

  function handleSubmit(event) {
    event.preventDefault();
    setFormError(null);
    analyzeMutation.reset();

    if (!selectedResumeId) {
      setFormError('Please select an uploaded resume before running an analysis.');
      return;
    }

    const trimmedJd = jobDescription.trim();
    if (trimmedJd.length < MIN_JD_CHARS) {
      setFormError(`Please enter at least ${MIN_JD_CHARS} characters for the job description.`);
      return;
    }
    if (trimmedJd.length > MAX_JD_CHARS) {
      setFormError(`Job description must not exceed ${MAX_JD_CHARS.toLocaleString()} characters.`);
      return;
    }

    analyzeMutation.mutate({
      resumeId: selectedResumeId,
      jobTitle,
      jobDescription: trimmedJd,
      seniorityLevel,
    });
  }

  const liveAgentExecutions =
    statusSnapshot?.agentExecutions ?? activeAnalysis?.agentExecutions ?? {};
  const liveStatus = statusSnapshot?.analysisStatus ?? activeAnalysis?.analysisStatus;

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-semibold tracking-tight text-white">
          Multi-Agent Hiring Analysis
        </h1>
        <p className="mt-1 text-sm text-slate-400">
          Run all seven independent AI reviewers in parallel against a target job description with
          deterministic weighted scoring, disagreement detection, and live progress streaming.
        </p>
      </div>

      <div className="grid gap-6 lg:grid-cols-12">
        {/* Left column: Form + Recent Analyses */}
        <div className="space-y-6 lg:col-span-5">
          <form
            onSubmit={handleSubmit}
            className="space-y-4 rounded-xl border border-slate-800 bg-slate-900/70 p-5"
          >
            <div>
              <h2 className="text-sm font-semibold text-white">New 7-Agent Evaluation</h2>
              <p className="mt-0.5 text-xs text-slate-400">
                Each reviewer evaluates your resume independently on Java 21 Virtual Threads.
              </p>
            </div>

            <div>
              <label htmlFor="resume-select" className="block text-xs font-medium text-slate-300">
                1. Select Uploaded Resume
              </label>
              {resumesQuery.isLoading ? (
                <div className="mt-1.5 h-9 animate-pulse rounded-lg border border-slate-800 bg-slate-950" />
              ) : resumes.length === 0 ? (
                <div className="mt-1.5 rounded-lg border border-dashed border-slate-700 bg-slate-950/60 p-3 text-xs text-slate-400">
                  No uploaded resumes found.{' '}
                  <Link to="/" className="font-medium text-indigo-400 hover:text-indigo-300">
                    Upload a resume first →
                  </Link>
                </div>
              ) : (
                <select
                  id="resume-select"
                  value={selectedResumeId}
                  disabled={analyzeMutation.isPending || isRunning}
                  onChange={(e) => setSelectedResumeId(e.target.value)}
                  className="mt-1.5 w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-xs text-slate-100 focus:border-indigo-500 focus:outline-none"
                >
                  {resumes.map((r) => (
                    <option key={r.id} value={r.id}>
                      {r.originalFileName} ({r.documentType} · Structural {r.structuralScore}/100)
                    </option>
                  ))}
                </select>
              )}
            </div>

            <div className="grid gap-3 sm:grid-cols-2">
              <div>
                <label htmlFor="job-title" className="block text-xs font-medium text-slate-300">
                  2. Job Title <span className="text-slate-500">(optional)</span>
                </label>
                <input
                  id="job-title"
                  type="text"
                  maxLength={150}
                  value={jobTitle}
                  disabled={analyzeMutation.isPending || isRunning}
                  onChange={(e) => setJobTitle(e.target.value)}
                  placeholder="e.g., Java Backend Developer"
                  className="mt-1.5 w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-xs text-slate-100 placeholder:text-slate-500 focus:border-indigo-500 focus:outline-none"
                />
              </div>

              <div>
                <label
                  htmlFor="seniority-level"
                  className="block text-xs font-medium text-slate-300"
                >
                  Target Seniority
                </label>
                <select
                  id="seniority-level"
                  value={seniorityLevel}
                  disabled={analyzeMutation.isPending || isRunning}
                  onChange={(e) => setSeniorityLevel(e.target.value)}
                  className="mt-1.5 w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-xs text-slate-100 focus:border-indigo-500 focus:outline-none"
                >
                  {SENIORITY_PROFILES.map((p) => (
                    <option key={p.value} value={p.value}>
                      {p.label}
                    </option>
                  ))}
                </select>
              </div>
            </div>

            <div>
              <div className="flex items-center justify-between">
                <label
                  htmlFor="job-description"
                  className="block text-xs font-medium text-slate-300"
                >
                  3. Job Description
                </label>
                <span className="font-mono text-[11px] text-slate-500">
                  {jobDescription.trim().length.toLocaleString()} / {MAX_JD_CHARS.toLocaleString()}
                </span>
              </div>
              <textarea
                id="job-description"
                rows={7}
                value={jobDescription}
                disabled={analyzeMutation.isPending || isRunning}
                onChange={(e) => setJobDescription(e.target.value)}
                placeholder="Paste the full job description including required skills, responsibilities, and qualifications..."
                className="mt-1.5 w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2.5 text-xs leading-relaxed text-slate-100 placeholder:text-slate-500 focus:border-indigo-500 focus:outline-none"
              />
            </div>

            {formError && (
              <div
                role="alert"
                className="rounded-lg border border-amber-500/30 bg-amber-500/10 px-3 py-2 text-xs text-amber-200"
              >
                {formError}
              </div>
            )}

            {analyzeMutation.isError && !formError && (
              <div
                role="alert"
                className="rounded-lg border border-rose-500/30 bg-rose-500/10 px-3.5 py-2.5 text-xs text-rose-200"
              >
                <p className="font-medium text-rose-100">Analysis failed</p>
                <p className="mt-0.5">{analyzeMutation.error?.message}</p>
                {analyzeMutation.error?.correlationId && (
                  <p className="mt-1 font-mono text-[10px] text-rose-300/80">
                    Ref: {analyzeMutation.error.correlationId}
                  </p>
                )}
              </div>
            )}

            <button
              type="submit"
              disabled={analyzeMutation.isPending || isRunning || resumes.length === 0}
              className="w-full rounded-lg bg-indigo-600 px-4 py-2.5 text-xs font-semibold text-white transition hover:bg-indigo-500 disabled:cursor-not-allowed disabled:opacity-50"
            >
              {analyzeMutation.isPending
                ? 'Starting 7-Agent Analysis...'
                : isRunning
                  ? 'Agents Evaluating...'
                  : 'Analyze Resume'}
            </button>
          </form>

          {/* Recent Analyses */}
          <section className="rounded-xl border border-slate-800 bg-slate-900/70 p-5">
            <h2 className="text-sm font-semibold text-white">Recent Analyses</h2>
            <p className="mt-0.5 text-xs text-slate-400">
              {totalAnalyses} saved {totalAnalyses === 1 ? 'report' : 'reports'}
            </p>

            <div className="mt-3 space-y-2">
              {analysesListQuery.isLoading && (
                <div className="h-16 animate-pulse rounded-lg border border-slate-800 bg-slate-950/60" />
              )}
              {!analysesListQuery.isLoading && analyses.length === 0 && (
                <p className="rounded-lg border border-dashed border-slate-800 bg-slate-950/40 px-3 py-5 text-center text-xs text-slate-500">
                  Completed hiring analyses will appear here.
                </p>
              )}
              {analyses.map((item) => {
                const selected = item.id === activeAnalysisId;
                const tone = getScoreTone(item.alignmentScore ?? 0);
                return (
                  <button
                    key={item.id}
                    type="button"
                    onClick={() => {
                      setActiveAnalysisId(item.id);
                      navigate(`/analyses/${item.id}`);
                    }}
                    className={`flex w-full items-center justify-between gap-3 rounded-lg border p-3 text-left transition ${
                      selected
                        ? 'border-indigo-500/60 bg-slate-950'
                        : 'border-slate-800 bg-slate-950/50 hover:border-slate-700'
                    }`}
                  >
                    <div className="min-w-0">
                      <div className="flex items-center gap-1.5">
                        <p className="truncate text-xs font-medium text-slate-100">
                          {item.jobTitle || 'Untitled Target Role'}
                        </p>
                        {item.provisional && (
                          <span className="rounded bg-amber-500/15 px-1.5 py-0.5 text-[9px] font-semibold text-amber-300">
                            PROVISIONAL
                          </span>
                        )}
                      </div>
                      <p className="mt-0.5 truncate text-[11px] text-slate-400">
                        {item.executionMode === 'MULTI_AGENT' ? '7-Agent' : 'ATS Only'} ·{' '}
                        {item.resumeFileName} · {formatTimestamp(item.createdAt)}
                      </p>
                    </div>
                    {item.alignmentScore != null ? (
                      <span
                        className={`shrink-0 rounded-full border px-2 py-0.5 text-[11px] font-semibold tabular-nums ${tone.badge}`}
                      >
                        {item.alignmentScore}/100
                      </span>
                    ) : (
                      <span className="shrink-0 rounded border border-slate-700 px-1.5 py-0.5 text-[10px] text-slate-400">
                        {item.analysisStatus}
                      </span>
                    )}
                  </button>
                );
              })}
            </div>

            <PaginationControls
              page={analysesPage}
              hasMore={hasMoreAnalyses}
              totalCount={totalAnalyses}
              onPageChange={setAnalysesPage}
            />
          </section>
        </div>

        {/* Right column: Live Progress or Final Report */}
        <div className="lg:col-span-7">
          {isRunning && (
            <MultiAgentProgressPanel
              analysisStatus={liveStatus}
              agentExecutions={liveAgentExecutions}
              transportMode={transportMode}
              recentEvents={recentEvents}
            />
          )}

          {!isRunning && activeAnalysisQuery.isLoading && !activeAnalysis && (
            <div className="space-y-4" aria-busy="true">
              <div className="h-48 animate-pulse rounded-xl border border-slate-800 bg-slate-900/60" />
              <div className="h-64 animate-pulse rounded-xl border border-slate-800 bg-slate-900/60" />
            </div>
          )}

          {!isRunning && activeAnalysisQuery.isError && !activeAnalysis && (
            <div
              role="alert"
              className="rounded-xl border border-rose-500/30 bg-rose-500/10 p-5 text-xs text-rose-200"
            >
              Unable to load analysis report: {activeAnalysisQuery.error?.message}
            </div>
          )}

          {!isRunning && !activeAnalysis && !activeAnalysisQuery.isLoading && (
            <div className="flex min-h-[380px] flex-col items-center justify-center rounded-xl border border-dashed border-slate-800 bg-slate-900/40 p-8 text-center">
              <p className="text-sm font-medium text-slate-200">
                No analysis report selected
              </p>
              <p className="mt-1.5 max-w-md text-xs text-slate-400">
                Choose an uploaded resume, paste a job description, and click{' '}
                <span className="text-slate-200">Analyze Resume</span> to run all seven independent
                reviewers and inspect the final weighted hiring report.
              </p>
            </div>
          )}

          {isFailedWithoutReport && (
            <section
              role="alert"
              className="space-y-4 rounded-xl border border-rose-500/40 bg-rose-950/20 p-6"
            >
              <div className="flex flex-wrap items-start justify-between gap-3 border-b border-rose-500/20 pb-4">
                <div>
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="rounded border border-rose-500/40 bg-rose-500/15 px-2 py-0.5 text-[11px] font-semibold uppercase tracking-wide text-rose-200">
                      FAILED
                    </span>
                    <span className="text-xs text-slate-400">
                      {activeAnalysis.executionMode === 'MULTI_AGENT'
                        ? '7-Agent Hiring Analysis'
                        : 'Resume Analysis'}
                    </span>
                  </div>
                  <h2 className="mt-2 text-lg font-semibold text-white">
                    Analysis Did Not Complete
                  </h2>
                  <p className="mt-0.5 text-xs text-slate-300">
                    {activeAnalysis.jobTitle || 'Role Analysis'} ·{' '}
                    <span className="text-slate-200">{activeAnalysis.resumeFileName}</span> ·{' '}
                    {formatTimestamp(activeAnalysis.completedAt || activeAnalysis.createdAt)}
                  </p>
                </div>
                {!activeAnalysis.resumeDeleted && (
                  <button
                    type="button"
                    disabled={analyzeMutation.isPending}
                    onClick={() => handleRetryFailedAnalysis(activeAnalysis)}
                    className="rounded-lg bg-indigo-500 px-3.5 py-2 text-xs font-medium text-white transition hover:bg-indigo-400 disabled:cursor-not-allowed disabled:opacity-50"
                  >
                    {analyzeMutation.isPending ? 'Retrying…' : 'Retry Analysis'}
                  </button>
                )}
              </div>

              <div className="rounded-lg border border-rose-500/30 bg-rose-500/10 p-4 text-xs leading-relaxed text-rose-100">
                <p className="font-semibold text-rose-200">Failure Reason</p>
                <p className="mt-1">
                  {activeAnalysis.failureReason ||
                    'This analysis failed before a complete hiring report could be generated. Please start a new analysis.'}
                </p>
              </div>

              {activeAnalysis.resumeDeleted && (
                <p className="text-xs text-amber-200">
                  The source resume for this analysis has been deleted.{' '}
                  <Link to="/" className="font-medium text-indigo-300 underline hover:text-indigo-200">
                    Upload a resume
                  </Link>{' '}
                  to run a new analysis.
                </p>
              )}

              {activeAnalysis.agentExecutions &&
                Object.keys(activeAnalysis.agentExecutions).length > 0 && (
                  <div className="space-y-2">
                    <p className="text-[11px] font-medium uppercase tracking-wider text-slate-400">
                      Reviewer Execution Summary
                    </p>
                    <div className="grid gap-2 sm:grid-cols-2">
                      {Object.values(activeAnalysis.agentExecutions).map((exec) => (
                        <div
                          key={exec.agentType}
                          className="flex items-center justify-between rounded-lg border border-slate-800 bg-slate-900/70 px-3 py-2 text-xs"
                        >
                          <span className="font-medium text-slate-200">
                            {exec.agentType?.replace(/_/g, ' ')}
                          </span>
                          <span
                            className={
                              exec.status === 'COMPLETED'
                                ? 'text-emerald-300'
                                : exec.status === 'FAILED'
                                ? 'text-rose-300'
                                : 'text-amber-300'
                            }
                          >
                            {exec.status}
                          </span>
                        </div>
                      ))}
                    </div>
                  </div>
                )}
            </section>
          )}

          {!isRunning && activeAnalysis && activeAnalysis.finalHiringReport && (
            <FinalHiringReportView analysis={activeAnalysis} />
          )}

          {!isRunning &&
            !isFailedWithoutReport &&
            activeAnalysis &&
            !activeAnalysis.finalHiringReport &&
            activeAnalysis.atsGatekeeperReport && (
              <AtsGatekeeperReportView analysis={activeAnalysis} />
            )}
        </div>
      </div>
    </div>
  );
}
