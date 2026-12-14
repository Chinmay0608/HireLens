import { useCallback, useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { listResumes } from '../upload/api/resumeApi.js';
import {
  getActiveAutopilot,
  pauseAutopilot,
  resumeAutopilot,
  startAutopilot,
  stopAutopilot,
  submitAutopilotAnswers,
  updateAutopilotItemStatus,
} from './api/applyAutopilotApi.js';
import { ApplyTopBar } from './ApplyTopBar.jsx';
import { useApplyEvents } from './hooks/useApplyEvents.js';

const COMMAND_PRESETS = [
  'Start job hunting for Java / Spring Boot 10+ LPA roles',
  'Start job hunting for Backend Software Engineer fresher roles',
  'Start job hunting for Full Stack Java + React 12+ LPA roles',
];

const SESSION_BADGE = {
  RUNNING: 'border-emerald-500/40 bg-emerald-950/50 text-emerald-200',
  PAUSED_FOR_INPUT: 'border-amber-500/50 bg-amber-950/50 text-amber-200',
  PAUSED_BY_USER: 'border-sky-500/40 bg-sky-950/50 text-sky-200',
  COMPLETED: 'border-emerald-400/50 bg-emerald-900/50 text-emerald-100',
  STOPPED: 'border-slate-700 bg-slate-900 text-slate-300',
};

const ITEM_BADGE = {
  QUEUED: 'border-slate-700 bg-slate-950 text-slate-300',
  OPENING_BROWSER: 'border-indigo-500/40 bg-indigo-950/50 text-indigo-200',
  AUTOFILLING: 'border-indigo-400/50 bg-indigo-950/60 text-indigo-100',
  NEEDS_USER_INPUT: 'border-amber-500/50 bg-amber-950/50 text-amber-200',
  READY_FOR_USER_SUBMIT: 'border-emerald-400/60 bg-emerald-950/60 text-emerald-100',
  SUBMITTED: 'border-emerald-500/50 bg-emerald-900/50 text-emerald-100',
  SKIPPED_CAPTCHA_OR_AUTH: 'border-orange-500/40 bg-orange-950/40 text-orange-200',
  FAILED: 'border-rose-500/40 bg-rose-950/40 text-rose-200',
};

const EMPTY_LIST = [];

function formatCompensation(item) {
  if (item.parsedMinInrLpa != null && item.parsedMaxInrLpa != null) {
    return `₹${item.parsedMinInrLpa}–${item.parsedMaxInrLpa} LPA`;
  }
  if (item.parsedMinInrLpa != null) {
    return `₹${item.parsedMinInrLpa}+ LPA`;
  }
  return item.salaryClassification === 'UNDISCLOSED' ? 'Undisclosed CTC' : item.salaryClassification;
}

export function AutopilotCommandPage() {
  const queryClient = useQueryClient();

  const [command, setCommand] = useState(COMMAND_PRESETS[0]);
  const [dailyTarget, setDailyTarget] = useState('50');
  const [selectedResumeId, setSelectedResumeId] = useState('');
  const [includeUndisclosed, setIncludeUndisclosed] = useState(true);
  const [answerDrafts, setAnswerDrafts] = useState({});
  const [saveMemoryFlags, setSaveMemoryFlags] = useState({});
  const [bannerError, setBannerError] = useState(null);
  const [bannerNotice, setBannerNotice] = useState(null);

  const activeQuery = useQuery({
    queryKey: ['apply-autopilot-active'],
    queryFn: () => getActiveAutopilot(),
    refetchInterval: 4000,
  });

  const resumesQuery = useQuery({
    queryKey: ['resumes', 0, 20],
    queryFn: () => listResumes({ page: 0, size: 20 }),
  });

  const handleLiveEvent = useCallback(
    (ev) => {
      if (
        ev?.eventType === 'AUTOPILOT_UPDATED' ||
        ev?.eventType === 'AUTOPILOT_INPUT_REQUIRED'
      ) {
        queryClient.invalidateQueries({ queryKey: ['apply-autopilot-active'] });
      }
    },
    [queryClient]
  );

  useApplyEvents({ enabled: true, onEvent: handleLiveEvent });

  const session = activeQuery.data?.session ?? null;
  const activeQueue = session?.activeQueue ?? EMPTY_LIST;
  const activityFeed = session?.activityFeed ?? EMPTY_LIST;
  const stats = session?.stats ?? {
    scannedCount: 0,
    matchedCount: 0,
    inProgressCount: 0,
    readyToSubmitCount: 0,
    submittedCount: 0,
    skippedCount: 0,
  };

  const itemNeedingInput = activeQueue.find((i) => i.itemStatus === 'NEEDS_USER_INPUT') || null;
  const itemReadyToSubmit =
    activeQueue.find((i) => i.itemStatus === 'READY_FOR_USER_SUBMIT') || null;
  const resumes = resumesQuery.data?.items ?? EMPTY_LIST;

  useEffect(() => {
    if (!selectedResumeId && resumes.length > 0) {
      setSelectedResumeId(resumes[0].id);
    }
  }, [resumes, selectedResumeId]);

  useEffect(() => {
    if (!itemNeedingInput) return;
    const nextDrafts = {};
    const nextMemory = {};
    for (const q of itemNeedingInput.pendingQuestions ?? []) {
      nextDrafts[q.questionId] = q.suggestedAnswer ?? '';
      nextMemory[q.questionId] = true;
    }
    setAnswerDrafts(nextDrafts);
    setSaveMemoryFlags(nextMemory);
  }, [itemNeedingInput?.jobId, itemNeedingInput?.pendingQuestions?.length]);

  const startMutation = useMutation({
    mutationFn: () =>
      startAutopilot({
        command: command.trim(),
        dailyTarget: Number.parseInt(dailyTarget, 10) || 50,
        resumeId: selectedResumeId || null,
        includeUndisclosed,
      }),
    onSuccess: (created) => {
      setBannerError(null);
      setBannerNotice(
        `Autopilot active: queued ${created.activeQueue?.length ?? 0} job(s) toward your ${created.dailyTarget}/day target.`
      );
      queryClient.setQueryData(['apply-autopilot-active'], {
        hasActiveSession: true,
        session: created,
      });
    },
    onError: (err) => {
      setBannerNotice(null);
      setBannerError(err?.message || 'Could not start Autopilot session.');
    },
  });

  const controlMutation = useMutation({
    mutationFn: ({ action, sessionId }) => {
      if (action === 'pause') return pauseAutopilot(sessionId);
      if (action === 'resume') return resumeAutopilot(sessionId);
      return stopAutopilot(sessionId);
    },
    onSuccess: (updated) => {
      setBannerError(null);
      queryClient.setQueryData(['apply-autopilot-active'], {
        hasActiveSession: updated.status !== 'STOPPED' && updated.status !== 'COMPLETED',
        session: updated,
      });
    },
    onError: (err) => {
      setBannerError(err?.message || 'Could not update Autopilot state.');
    },
  });

  const answerMutation = useMutation({
    mutationFn: ({ sessionId, jobId, answers }) =>
      submitAutopilotAnswers(sessionId, { jobId, answers }),
    onSuccess: (updated) => {
      setBannerError(null);
      setBannerNotice('Saved answers to memory and resumed browser autofill.');
      queryClient.setQueryData(['apply-autopilot-active'], {
        hasActiveSession: true,
        session: updated,
      });
    },
    onError: (err) => {
      setBannerError(err?.message || 'Could not save answers.');
    },
  });

  const itemStatusMutation = useMutation({
    mutationFn: ({ sessionId, jobId, status, statusMessage }) =>
      updateAutopilotItemStatus(sessionId, jobId, { status, statusMessage }),
    onSuccess: (updated) => {
      setBannerError(null);
      queryClient.setQueryData(['apply-autopilot-active'], {
        hasActiveSession: updated.status !== 'STOPPED' && updated.status !== 'COMPLETED',
        session: updated,
      });
      queryClient.invalidateQueries({ queryKey: ['apply-tracker'] });
    },
    onError: (err) => {
      setBannerError(err?.message || 'Could not update job item status.');
    },
  });

  function handleStartSubmit(e) {
    e.preventDefault();
    if (!command.trim()) {
      setBannerError('Enter a job-hunting command first.');
      return;
    }
    startMutation.mutate();
  }

  function handleSubmitAnswers(e) {
    e.preventDefault();
    if (!session || !itemNeedingInput) return;
    const payload = (itemNeedingInput.pendingQuestions ?? []).map((q) => ({
      questionId: q.questionId,
      fieldKey: q.fieldKey,
      label: q.label,
      answerValue: (answerDrafts[q.questionId] ?? '').trim(),
      saveToMemory: saveMemoryFlags[q.questionId] !== false,
    }));
    if (payload.some((a) => !a.answerValue)) {
      setBannerError('Fill in every required answer below (or click Skip Job).');
      return;
    }
    answerMutation.mutate({
      sessionId: session.id,
      jobId: itemNeedingInput.jobId,
      answers: payload,
    });
  }

  const isSessionLive =
    session &&
    (session.status === 'RUNNING' ||
      session.status === 'PAUSED_FOR_INPUT' ||
      session.status === 'PAUSED_BY_USER');

  const filledProgress = stats.submittedCount + stats.readyToSubmitCount;
  const inputClass =
    'w-full rounded-xl border border-slate-700 bg-slate-950/90 px-3.5 py-2.5 text-sm text-slate-100 placeholder-slate-500 focus:border-indigo-500 focus:outline-none focus:ring-1 focus:ring-indigo-500';

  return (
    <div className="space-y-5">
      <ApplyTopBar />

      {/* 1. Single-Command Autopilot Bar */}
      <section
        aria-label="Autopilot Command Bar"
        className="rounded-2xl border border-slate-800 bg-slate-900/75 p-6 space-y-4"
      >
        <div className="flex flex-col gap-2 sm:flex-row sm:items-center sm:justify-between">
          <div>
            <h1 className="text-xl font-semibold tracking-tight text-white">
              HireLens Apply Autopilot
            </h1>
            <p className="mt-0.5 text-xs text-slate-400">
              Give one command. The local headful Playwright browser opens, fills forms from your
              memory, pauses only here if an unknown question appears, and stops right before
              Submit.
            </p>
          </div>

          {session && (
            <span
              className={`inline-flex shrink-0 items-center rounded-full border px-3 py-1 text-xs font-semibold ${
                SESSION_BADGE[session.status] ?? SESSION_BADGE.STOPPED
              }`}
            >
              {session.status}
            </span>
          )}
        </div>

        <form onSubmit={handleStartSubmit} className="space-y-3">
          <div className="flex flex-col gap-2 sm:flex-row">
            <input
              type="text"
              aria-label="Autopilot command"
              value={command}
              onChange={(e) => setCommand(e.target.value)}
              placeholder="Start job hunting for Java / Spring Boot 10+ LPA roles..."
              className={inputClass}
            />
            <div className="flex shrink-0 items-center gap-2">
              <button
                type="submit"
                disabled={startMutation.isPending}
                className="rounded-xl bg-indigo-600 px-5 py-2.5 text-xs font-semibold text-white transition hover:bg-indigo-500 disabled:opacity-50"
              >
                {startMutation.isPending ? 'Starting…' : 'Start Autopilot'}
              </button>
              {isSessionLive && session.status === 'RUNNING' && (
                <button
                  type="button"
                  disabled={controlMutation.isPending}
                  onClick={() => controlMutation.mutate({ action: 'pause', sessionId: session.id })}
                  className="rounded-xl border border-slate-700 bg-slate-950 px-3.5 py-2.5 text-xs font-semibold text-slate-200 hover:bg-slate-800"
                >
                  Pause
                </button>
              )}
              {isSessionLive && session.status === 'PAUSED_BY_USER' && (
                <button
                  type="button"
                  disabled={controlMutation.isPending}
                  onClick={() => controlMutation.mutate({ action: 'resume', sessionId: session.id })}
                  className="rounded-xl border border-emerald-500/40 bg-emerald-950/50 px-3.5 py-2.5 text-xs font-semibold text-emerald-200 hover:bg-emerald-900/60"
                >
                  Resume
                </button>
              )}
              {isSessionLive && (
                <button
                  type="button"
                  disabled={controlMutation.isPending}
                  onClick={() => controlMutation.mutate({ action: 'stop', sessionId: session.id })}
                  className="rounded-xl border border-rose-500/40 bg-rose-950/40 px-3.5 py-2.5 text-xs font-semibold text-rose-200 hover:bg-rose-900/50"
                >
                  Stop
                </button>
              )}
            </div>
          </div>

          {/* Quick-Start Presets + Compact Controls */}
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div className="flex flex-wrap items-center gap-1.5">
              {COMMAND_PRESETS.map((preset) => (
                <button
                  key={preset}
                  type="button"
                  onClick={() => setCommand(preset)}
                  className="rounded-full border border-slate-800 bg-slate-950/70 px-2.5 py-1 text-[11px] text-slate-300 transition hover:border-indigo-500/50 hover:text-white"
                >
                  {preset}
                </button>
              ))}
            </div>

            <div className="flex flex-wrap items-center gap-3 text-xs text-slate-300">
              <label className="inline-flex items-center gap-1.5">
                <span className="text-slate-400">Target</span>
                <input
                  type="number"
                  aria-label="Daily target"
                  min="1"
                  max="100"
                  value={dailyTarget}
                  onChange={(e) => setDailyTarget(e.target.value)}
                  className="w-16 rounded-lg border border-slate-700 bg-slate-950 px-2 py-1 text-xs text-white"
                />
                <span className="text-slate-400">/day</span>
              </label>

              {resumes.length > 0 && (
                <label className="inline-flex items-center gap-1.5">
                  <span className="text-slate-400">Resume</span>
                  <select
                    aria-label="Bound resume"
                    value={selectedResumeId}
                    onChange={(e) => setSelectedResumeId(e.target.value)}
                    className="max-w-[180px] rounded-lg border border-slate-700 bg-slate-950 px-2 py-1 text-xs text-white"
                  >
                    {resumes.map((r) => (
                      <option key={r.id} value={r.id}>
                        {r.originalFileName}
                      </option>
                    ))}
                  </select>
                </label>
              )}

              <label className="inline-flex items-center gap-1.5">
                <input
                  type="checkbox"
                  checked={includeUndisclosed}
                  onChange={(e) => setIncludeUndisclosed(e.target.checked)}
                  className="accent-indigo-500"
                />
                <span>Include Undisclosed CTC</span>
              </label>
            </div>
          </div>
        </form>

        {/* Live Daily Progress Pills */}
        <div
          aria-label="Daily Autopilot Progress"
          className="flex flex-wrap items-center gap-2 border-t border-slate-800/80 pt-3 text-xs"
        >
          <span className="rounded-full border border-indigo-500/40 bg-indigo-950/50 px-3 py-1 font-semibold text-indigo-200">
            {filledProgress} / {session?.dailyTarget ?? 50} Daily Target
          </span>
          <span className="rounded-full border border-slate-800 bg-slate-950 px-3 py-1 text-slate-300">
            Scanned: <strong className="text-white">{stats.scannedCount}</strong>
          </span>
          <span className="rounded-full border border-slate-800 bg-slate-950 px-3 py-1 text-slate-300">
            Matched: <strong className="text-white">{stats.matchedCount}</strong>
          </span>
          <span className="rounded-full border border-emerald-500/35 bg-emerald-950/30 px-3 py-1 text-emerald-200">
            Submitted: <strong>{stats.submittedCount}</strong>
          </span>
          <span className="rounded-full border border-slate-800 bg-slate-950 px-3 py-1 text-slate-400">
            Skipped: <strong className="text-slate-200">{stats.skippedCount}</strong>
          </span>
        </div>

        {bannerNotice && (
          <div
            role="status"
            className="rounded-xl border border-emerald-500/35 bg-emerald-950/30 px-4 py-2.5 text-xs text-emerald-200"
          >
            {bannerNotice}
          </div>
        )}
        {bannerError && (
          <div
            role="alert"
            className="rounded-xl border border-rose-500/35 bg-rose-950/30 px-4 py-2.5 text-xs text-rose-200"
          >
            {bannerError}
          </div>
        )}
      </section>

      {/* 2. Ready-For-User-Submit Action Bar */}
      {itemReadyToSubmit && session && (
        <section
          aria-label="Ready to Submit in Browser"
          className="rounded-2xl border border-emerald-500/50 bg-emerald-950/30 p-5 flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between"
        >
          <div className="space-y-1">
            <p className="text-xs font-semibold uppercase tracking-wider text-emerald-300">
              Ready in Browser — Review & Click Submit
            </p>
            <h2 className="text-base font-semibold text-white">
              {itemReadyToSubmit.company} — {itemReadyToSubmit.title}
            </h2>
            <p className="text-xs text-emerald-100">
              {itemReadyToSubmit.statusMessage ||
                'All fields are filled and your PDF resume is attached. Click Submit in the open Chromium window, then click Mark Submitted below.'}
            </p>
          </div>
          <div className="flex shrink-0 flex-wrap items-center gap-2">
            <button
              type="button"
              disabled={itemStatusMutation.isPending}
              onClick={() =>
                itemStatusMutation.mutate({
                  sessionId: session.id,
                  jobId: itemReadyToSubmit.jobId,
                  status: 'SUBMITTED',
                  statusMessage: `Submitted ${itemReadyToSubmit.company} (${itemReadyToSubmit.title}) via headful Autopilot.`,
                })
              }
              className="rounded-xl bg-emerald-600 px-4 py-2 text-xs font-semibold text-white transition hover:bg-emerald-500 disabled:opacity-50"
            >
              Mark Submitted & Next Job
            </button>
            <button
              type="button"
              disabled={itemStatusMutation.isPending}
              onClick={() =>
                itemStatusMutation.mutate({
                  sessionId: session.id,
                  jobId: itemReadyToSubmit.jobId,
                  status: 'SKIPPED_CAPTCHA_OR_AUTH',
                  statusMessage: `Candidate skipped ${itemReadyToSubmit.company}.`,
                })
              }
              className="rounded-xl border border-slate-700 bg-slate-950 px-3.5 py-2 text-xs font-medium text-slate-200 hover:bg-slate-800"
            >
              Skip Job
            </button>
          </div>
        </section>
      )}

      {/* 3. Inline Unknown Question Prompt Card (NEEDS_USER_INPUT) */}
      {itemNeedingInput && session && (
        <section
          aria-label="Autopilot Needs Your Answer"
          className="rounded-2xl border border-amber-500/50 bg-amber-950/25 p-5 space-y-4"
        >
          <div>
            <p className="text-xs font-semibold uppercase tracking-wider text-amber-300">
              Autopilot Paused — Need Your Answer
            </p>
            <h2 className="mt-1 text-base font-semibold text-white">
              {itemNeedingInput.company} — {itemNeedingInput.title}
            </h2>
            <p className="mt-0.5 text-xs text-amber-100">
              Answer once below—HireLens saves it to your memory so future applications fill this
              automatically.
            </p>
          </div>

          <form onSubmit={handleSubmitAnswers} className="space-y-3">
            {(itemNeedingInput.pendingQuestions ?? []).map((q) => (
              <div
                key={q.questionId}
                className="rounded-xl border border-slate-800 bg-slate-950/80 p-4 space-y-2"
              >
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <label
                    htmlFor={`autopilot-q-${q.questionId}`}
                    className="text-xs font-semibold text-white"
                  >
                    {q.label}
                    {q.required && <span className="ml-1 text-rose-400">*</span>}
                  </label>
                  <span className="rounded-full border border-amber-500/40 bg-amber-950/40 px-2 py-0.5 text-[10px] font-semibold text-amber-200">
                    {q.sensitivityLevel}
                  </span>
                </div>

                {Array.isArray(q.options) && q.options.length > 0 ? (
                  <select
                    id={`autopilot-q-${q.questionId}`}
                    value={answerDrafts[q.questionId] ?? ''}
                    onChange={(e) =>
                      setAnswerDrafts((prev) => ({ ...prev, [q.questionId]: e.target.value }))
                    }
                    className={inputClass}
                  >
                    <option value="">Select an option…</option>
                    {q.options.map((opt) => (
                      <option key={opt} value={opt}>
                        {opt}
                      </option>
                    ))}
                  </select>
                ) : q.inputType === 'TEXTAREA' ? (
                  <textarea
                    id={`autopilot-q-${q.questionId}`}
                    rows={3}
                    value={answerDrafts[q.questionId] ?? ''}
                    onChange={(e) =>
                      setAnswerDrafts((prev) => ({ ...prev, [q.questionId]: e.target.value }))
                    }
                    placeholder="Type your answer…"
                    className={inputClass}
                  />
                ) : (
                  <input
                    id={`autopilot-q-${q.questionId}`}
                    type="text"
                    value={answerDrafts[q.questionId] ?? ''}
                    onChange={(e) =>
                      setAnswerDrafts((prev) => ({ ...prev, [q.questionId]: e.target.value }))
                    }
                    placeholder="Type your answer…"
                    className={inputClass}
                  />
                )}

                <label className="inline-flex items-center gap-2 text-[11px] text-slate-300">
                  <input
                    type="checkbox"
                    checked={saveMemoryFlags[q.questionId] !== false}
                    onChange={(e) =>
                      setSaveMemoryFlags((prev) => ({
                        ...prev,
                        [q.questionId]: e.target.checked,
                      }))
                    }
                    className="accent-indigo-500"
                  />
                  Save to Memory for future applications
                </label>
              </div>
            ))}

            <div className="flex flex-wrap items-center justify-end gap-2">
              <button
                type="button"
                disabled={itemStatusMutation.isPending}
                onClick={() =>
                  itemStatusMutation.mutate({
                    sessionId: session.id,
                    jobId: itemNeedingInput.jobId,
                    status: 'SKIPPED_CAPTCHA_OR_AUTH',
                    statusMessage: `Candidate skipped ${itemNeedingInput.company}.`,
                  })
                }
                className="rounded-xl border border-slate-700 bg-slate-950 px-3.5 py-2 text-xs font-medium text-slate-300 hover:bg-slate-800"
              >
                Skip Job
              </button>
              <button
                type="submit"
                disabled={answerMutation.isPending}
                className="rounded-xl bg-emerald-600 px-4 py-2 text-xs font-semibold text-white transition hover:bg-emerald-500 disabled:opacity-50"
              >
                {answerMutation.isPending ? 'Saving…' : 'Save to Memory & Continue'}
              </button>
            </div>
          </form>
        </section>
      )}

      {/* 4. Live Action Feed + Active Queue */}
      <div className="grid gap-5 lg:grid-cols-12">
        <section
          aria-label="Live Pilot Activity Feed"
          className="lg:col-span-7 rounded-2xl border border-slate-800 bg-slate-900/70 p-5 space-y-3"
        >
          <h2 className="text-sm font-semibold text-white">Live Pilot Feed</h2>
          {activityFeed.length === 0 ? (
            <div className="rounded-xl border border-slate-800 bg-slate-950/60 p-5 text-xs text-slate-400 space-y-2">
              <p>Type a command above and click <strong>Start Autopilot</strong> to queue matching jobs.</p>
              <p className="text-[11px] text-slate-500">
                To drive the visible Chromium browser locally, run:{' '}
                <code className="rounded bg-slate-900 px-1.5 py-0.5 text-indigo-300">
                  gcc-job-radar autopilot --api-url http://localhost:8080 --token &lt;token&gt;
                </code>
              </p>
            </div>
          ) : (
            <ul className="max-h-96 space-y-2 overflow-y-auto pr-1">
              {[...activityFeed].reverse().map((ev, idx) => (
                <li
                  key={`${ev.timestamp}-${idx}`}
                  className="rounded-xl border border-slate-800 bg-slate-950/70 px-3.5 py-2.5 text-xs text-slate-200 flex items-start justify-between gap-3"
                >
                  <span>{ev.message}</span>
                  <span className="shrink-0 font-mono text-[10px] text-slate-500">
                    {ev.timestamp ? new Date(ev.timestamp).toLocaleTimeString() : ''}
                  </span>
                </li>
              ))}
            </ul>
          )}
        </section>

        <section
          aria-label="Autopilot Job Queue"
          className="lg:col-span-5 rounded-2xl border border-slate-800 bg-slate-900/70 p-5 space-y-3"
        >
          <div className="flex items-center justify-between">
            <h2 className="text-sm font-semibold text-white">Active Queue</h2>
            <span className="text-[11px] text-slate-400">{activeQueue.length} role(s)</span>
          </div>

          {activeQueue.length === 0 ? (
            <p className="text-xs text-slate-400">
              No roles queued yet. Start an Autopilot command above.
            </p>
          ) : (
            <ul className="max-h-96 space-y-2 overflow-y-auto pr-1">
              {activeQueue.map((item) => (
                <li
                  key={item.jobId}
                  className="rounded-xl border border-slate-800 bg-slate-950/70 p-3 space-y-1.5"
                >
                  <div className="flex items-start justify-between gap-2">
                    <div className="min-w-0">
                      <p className="truncate text-xs font-semibold text-white">{item.company}</p>
                      <p className="truncate text-[11px] text-slate-300">{item.title}</p>
                    </div>
                    <span
                      className={`shrink-0 rounded-full border px-2 py-0.5 text-[10px] font-semibold ${
                        ITEM_BADGE[item.itemStatus] ?? ITEM_BADGE.QUEUED
                      }`}
                    >
                      {item.itemStatus}
                    </span>
                  </div>
                  <div className="flex flex-wrap items-center justify-between gap-2 text-[10px] text-slate-400">
                    <span>
                      Fit {item.fitScore}/100 · {formatCompensation(item)}
                    </span>
                    {item.applyUrl && (
                      <a
                        href={item.applyUrl}
                        target="_blank"
                        rel="noopener noreferrer"
                        className="text-indigo-300 hover:underline"
                      >
                        Open ↗
                      </a>
                    )}
                  </div>
                </li>
              ))}
            </ul>
          )}
        </section>
      </div>
    </div>
  );
}
