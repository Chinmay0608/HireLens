import { useEffect, useMemo, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import {
  analyzeDraftQuestions,
  draftAiAnswers,
  updateDraftAnswers,
} from './api/applyDraftsApi.js';

const INPUT_TYPES = [
  'TEXT',
  'TEXTAREA',
  'SELECT',
  'RADIO',
  'CHECKBOX',
  'NUMBER',
  'DATE',
  'URL',
];

const SOURCE_BADGES = {
  PROFILE_FACT: {
    label: 'PROFILE_FACT',
    cls: 'border-emerald-500/40 bg-emerald-950/50 text-emerald-200',
  },
  ANSWER_BANK: {
    label: 'ANSWER_BANK',
    cls: 'border-sky-500/40 bg-sky-950/50 text-sky-200',
  },
  AI_DRAFTED: {
    label: 'AI_DRAFTED',
    cls: 'border-indigo-500/40 bg-indigo-950/50 text-indigo-200',
  },
  CANDIDATE_MANUAL: {
    label: 'CANDIDATE_MANUAL',
    cls: 'border-slate-600 bg-slate-800/80 text-slate-200',
  },
  UNANSWERED: {
    label: 'UNANSWERED',
    cls: 'border-rose-500/40 bg-rose-950/50 text-rose-200',
  },
};

const SENSITIVITY_BADGES = {
  STANDARD: 'border-slate-700 bg-slate-950 text-slate-300',
  SENSITIVE: 'border-amber-500/40 bg-amber-950/50 text-amber-200',
  LEGAL: 'border-rose-500/40 bg-rose-950/50 text-rose-200',
};

const EMPTY_LIST = [];

function createEmptyQuestionRow() {
  return {
    label: '',
    inputType: 'TEXT',
    required: true,
    optionsText: '',
  };
}

export function DraftQuestionsSection({ draft, isLocked = false }) {
  const queryClient = useQueryClient();
  const locked =
    isLocked ||
    draft?.workflowStatus === 'SUBMITTED_CONFIRMED' ||
    draft?.workflowStatus === 'SUBMISSION_IN_PROGRESS';

  const [questionRows, setQuestionRows] = useState([createEmptyQuestionRow()]);
  const [localEdits, setLocalEdits] = useState({});
  const [saveToBank, setSaveToBank] = useState(false);
  const [sectionError, setSectionError] = useState(null);
  const [sectionNotice, setSectionNotice] = useState(null);

  const questionAnswers = draft?.questionAnswers ?? EMPTY_LIST;
  const reviewBlockers = draft?.reviewBlockers ?? EMPTY_LIST;

  useEffect(() => {
    const next = {};
    for (const qa of questionAnswers) {
      next[qa.questionId] = {
        answerText: qa.answerText ?? '',
        confirmedByCandidate: Boolean(qa.confirmedByCandidate),
      };
    }
    setLocalEdits(next);
  }, [draft?.version, draft?.id, questionAnswers]);

  const eligibleAiQuestionIds = useMemo(
    () =>
      questionAnswers
        .filter(
          (qa) =>
            qa.sensitivityLevel === 'STANDARD' &&
            (qa.inputType === 'TEXTAREA' ||
              (qa.inputType === 'TEXT' && (!qa.options || qa.options.length === 0))) &&
            (qa.source === 'UNANSWERED' || qa.source === 'AI_DRAFTED')
        )
        .map((qa) => qa.questionId),
    [questionAnswers]
  );

  const analyzeMutation = useMutation({
    mutationFn: (questions) => analyzeDraftQuestions(draft.id, questions),
    onSuccess: (updated) => {
      setSectionError(null);
      setSectionNotice(
        `Analyzed and mapped ${updated.questionAnswers?.length ?? 0} screening question(s) (v${updated.version}).`
      );
      setQuestionRows([createEmptyQuestionRow()]);
      queryClient.setQueryData(['apply-draft', draft.id], updated);
      queryClient.invalidateQueries({ queryKey: ['apply-drafts'] });
      queryClient.invalidateQueries({ queryKey: ['apply-draft-audit', draft.id] });
    },
    onError: (err) => {
      setSectionNotice(null);
      setSectionError(err?.message || 'Could not analyze screening questions.');
    },
  });

  const aiDraftMutation = useMutation({
    mutationFn: (questionIds) => draftAiAnswers(draft.id, questionIds),
    onSuccess: (updated) => {
      setSectionError(null);
      setSectionNotice(
        `Generated evidence-grounded AI draft(s) (v${updated.version}). Review citations and confirm each answer before marking ready.`
      );
      queryClient.setQueryData(['apply-draft', draft.id], updated);
      queryClient.invalidateQueries({ queryKey: ['apply-drafts'] });
      queryClient.invalidateQueries({ queryKey: ['apply-draft-audit', draft.id] });
    },
    onError: (err) => {
      setSectionNotice(null);
      setSectionError(err?.message || 'Could not generate AI-drafted answers.');
    },
  });

  const saveAnswersMutation = useMutation({
    mutationFn: (payload) => updateDraftAnswers(draft.id, payload),
    onSuccess: (updated) => {
      setSectionError(null);
      setSectionNotice(
        updated.workflowStatus === 'READY_FOR_REVIEW'
          ? `Saved answers (v${updated.version}). All blockers resolved — draft is Ready for Review.`
          : `Saved answers (v${updated.version}). Resolve remaining blockers below.`
      );
      queryClient.setQueryData(['apply-draft', draft.id], updated);
      queryClient.invalidateQueries({ queryKey: ['apply-drafts'] });
      queryClient.invalidateQueries({ queryKey: ['apply-draft-audit', draft.id] });
    },
    onError: (err) => {
      setSectionNotice(null);
      setSectionError(err?.message || 'Could not save answer edits and confirmations.');
    },
  });

  function handleAnalyzeSubmit(e) {
    e.preventDefault();
    setSectionError(null);
    setSectionNotice(null);

    const payloadQuestions = questionRows
      .filter((row) => row.label.trim())
      .map((row) => ({
        label: row.label.trim(),
        inputType: row.inputType,
        required: Boolean(row.required),
        options: row.optionsText
          .split(',')
          .map((o) => o.trim())
          .filter(Boolean),
      }));

    if (payloadQuestions.length === 0) {
      setSectionError('Enter at least one screening question label to analyze.');
      return;
    }

    // Preserve already-analyzed questions when appending new ones
    const existingPayload = questionAnswers.map((qa) => ({
      questionKey: qa.questionKey,
      label: qa.label,
      inputType: qa.inputType,
      required: qa.required,
      options: qa.options ?? [],
    }));

    analyzeMutation.mutate([...existingPayload, ...payloadQuestions]);
  }

  function handleSaveAnswers(e) {
    e.preventDefault();
    setSectionError(null);
    setSectionNotice(null);

    const patches = questionAnswers.map((qa) => {
      const edit = localEdits[qa.questionId] ?? {
        answerText: qa.answerText ?? '',
        confirmedByCandidate: Boolean(qa.confirmedByCandidate),
      };
      return {
        questionId: qa.questionId,
        answerText: edit.answerText,
        confirmedByCandidate: edit.confirmedByCandidate,
      };
    });

    if (patches.length === 0) return;
    saveAnswersMutation.mutate({
      answers: patches,
      saveVerifiedToAnswerBank: saveToBank,
    });
  }

  function updateRow(index, patch) {
    setQuestionRows((prev) =>
      prev.map((row, idx) => (idx === index ? { ...row, ...patch } : row))
    );
  }

  function updateLocalAnswer(questionId, patch) {
    setLocalEdits((prev) => ({
      ...prev,
      [questionId]: {
        ...(prev[questionId] ?? { answerText: '', confirmedByCandidate: false }),
        ...patch,
      },
    }));
  }

  const inputClass =
    'w-full rounded-lg border border-slate-700 bg-slate-950/90 px-3 py-2 text-xs text-slate-100 placeholder-slate-500 focus:border-indigo-500 focus:outline-none focus:ring-1 focus:ring-indigo-500';

  return (
    <section
      aria-label="Application Screening Questions and Answers"
      className="rounded-2xl border border-slate-800 bg-slate-900/70 p-6 space-y-5"
    >
      <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
        <div>
          <h2 className="text-base font-semibold text-white">
            Application Questions & Grounded Answers
          </h2>
          <p className="mt-0.5 text-xs text-slate-400">
            Factual fields map deterministically from your Candidate Profile and verified Answer
            Bank. Unknown factual/legal fields are never guessed; AI drafting applies only to
            open-ended standard questions with verbatim resume citations.
          </p>
        </div>

        {questionAnswers.length > 0 && (
          <button
            type="button"
            disabled={locked || aiDraftMutation.isPending || eligibleAiQuestionIds.length === 0}
            onClick={() => {
              setSectionError(null);
              setSectionNotice(null);
              aiDraftMutation.mutate(eligibleAiQuestionIds);
            }}
            className="shrink-0 rounded-lg border border-indigo-500/40 bg-indigo-950/60 px-3.5 py-2 text-xs font-semibold text-indigo-200 transition hover:bg-indigo-900/60 disabled:cursor-not-allowed disabled:opacity-50"
          >
            {aiDraftMutation.isPending
              ? 'Drafting with AI…'
              : `Draft Open-Ended Answers with AI (${eligibleAiQuestionIds.length})`}
          </button>
        )}
      </div>

      {/* Review Blockers / Ready Banner */}
      {reviewBlockers.length > 0 ? (
        <div
          role="note"
          aria-label="Draft review blockers"
          className="rounded-xl border border-amber-500/40 bg-amber-950/30 p-4 space-y-2"
        >
          <p className="text-xs font-semibold text-amber-200">
            Needs Candidate Input — {reviewBlockers.length} Blocker
            {reviewBlockers.length === 1 ? '' : 's'} Remaining
          </p>
          <ul className="list-disc space-y-1 pl-4 text-xs text-amber-100">
            {reviewBlockers.map((blocker, idx) => (
              <li key={`${blocker}-${idx}`}>{blocker}</li>
            ))}
          </ul>
        </div>
      ) : draft?.workflowStatus === 'READY_FOR_REVIEW' ? (
        <div
          role="status"
          className="rounded-xl border border-emerald-500/40 bg-emerald-950/25 px-4 py-3 text-xs text-emerald-200"
        >
          <span className="font-semibold">Ready for Review:</span> All required screening questions
          are answered and every sensitive, legal, and AI-drafted answer is explicitly confirmed.
        </div>
      ) : null}

      {sectionNotice && (
        <div
          role="status"
          className="rounded-xl border border-emerald-500/35 bg-emerald-950/30 px-4 py-2.5 text-xs text-emerald-200"
        >
          {sectionNotice}
        </div>
      )}

      {sectionError && (
        <div
          role="alert"
          className="rounded-xl border border-rose-500/35 bg-rose-950/30 px-4 py-2.5 text-xs text-rose-200"
        >
          {sectionError}
        </div>
      )}

      {/* Load / Analyze Application Questions Panel */}
      {locked ? (
        <div className="rounded-xl border border-slate-800 bg-slate-950/60 px-4 py-3 text-xs text-slate-300">
          Screening questions and answers are locked while this draft is{' '}
          <span className="font-semibold text-white">{draft?.workflowStatus}</span>.
        </div>
      ) : (
      <form
        onSubmit={handleAnalyzeSubmit}
        className="rounded-xl border border-slate-800 bg-slate-950/60 p-4 space-y-3"
      >
        <div className="flex items-center justify-between">
          <h3 className="text-xs font-semibold uppercase tracking-wider text-slate-300">
            Load / Analyze Application Questions
          </h3>
          <button
            type="button"
            onClick={() => setQuestionRows((prev) => [...prev, createEmptyQuestionRow()])}
            className="text-xs font-medium text-indigo-300 hover:text-indigo-200"
          >
            + Add Question Row
          </button>
        </div>

        <div className="space-y-2.5">
          {questionRows.map((row, idx) => (
            <div
              key={idx}
              className="grid gap-2 rounded-lg border border-slate-800/80 bg-slate-900/50 p-3 sm:grid-cols-12"
            >
              <div className="sm:col-span-6">
                <label
                  htmlFor={`incoming-q-label-${idx}`}
                  className="block text-[11px] text-slate-400"
                >
                  Question Label
                </label>
                <input
                  id={`incoming-q-label-${idx}`}
                  type="text"
                  value={row.label}
                  onChange={(e) => updateRow(idx, { label: e.target.value })}
                  placeholder="e.g. Why are you interested in this role? or LinkedIn URL"
                  className={`mt-1 ${inputClass}`}
                />
              </div>

              <div className="sm:col-span-3">
                <label
                  htmlFor={`incoming-q-type-${idx}`}
                  className="block text-[11px] text-slate-400"
                >
                  Input Type
                </label>
                <select
                  id={`incoming-q-type-${idx}`}
                  value={row.inputType}
                  onChange={(e) => updateRow(idx, { inputType: e.target.value })}
                  className={`mt-1 ${inputClass}`}
                >
                  {INPUT_TYPES.map((t) => (
                    <option key={t} value={t}>
                      {t}
                    </option>
                  ))}
                </select>
              </div>

              <div className="sm:col-span-3 flex items-end justify-between gap-2 pb-1">
                <label className="inline-flex items-center gap-1.5 text-xs text-slate-300">
                  <input
                    type="checkbox"
                    checked={row.required}
                    onChange={(e) => updateRow(idx, { required: e.target.checked })}
                    className="accent-indigo-500"
                  />
                  Required
                </label>
                {questionRows.length > 1 && (
                  <button
                    type="button"
                    onClick={() =>
                      setQuestionRows((prev) => prev.filter((_, i) => i !== idx))
                    }
                    className="text-[11px] text-rose-300 hover:text-rose-200"
                  >
                    Remove
                  </button>
                )}
              </div>

              {(row.inputType === 'SELECT' || row.inputType === 'RADIO') && (
                <div className="sm:col-span-12">
                  <label
                    htmlFor={`incoming-q-options-${idx}`}
                    className="block text-[11px] text-slate-400"
                  >
                    Allowed Options (comma-separated)
                  </label>
                  <input
                    id={`incoming-q-options-${idx}`}
                    type="text"
                    value={row.optionsText}
                    onChange={(e) => updateRow(idx, { optionsText: e.target.value })}
                    placeholder="Yes, No"
                    className={`mt-1 ${inputClass}`}
                  />
                </div>
              )}
            </div>
          ))}
        </div>

        <div className="flex justify-end">
          <button
            type="submit"
            disabled={locked || analyzeMutation.isPending}
            className="rounded-lg bg-indigo-600 px-3.5 py-2 text-xs font-semibold text-white transition hover:bg-indigo-500 disabled:opacity-50"
          >
            {analyzeMutation.isPending ? 'Analyzing Questions…' : 'Analyze & Map Questions'}
          </button>
        </div>
      </form>
      )}

      {/* Mapped & Drafted Question Answer Cards */}
      {questionAnswers.length > 0 && (
        <form onSubmit={handleSaveAnswers} className="space-y-3">
          {questionAnswers.map((qa) => {
            const edit = localEdits[qa.questionId] ?? {
              answerText: qa.answerText ?? '',
              confirmedByCandidate: Boolean(qa.confirmedByCandidate),
            };
            const sourceBadge = SOURCE_BADGES[qa.source] ?? SOURCE_BADGES.UNANSWERED;
            const sensClass = SENSITIVITY_BADGES[qa.sensitivityLevel] ?? SENSITIVITY_BADGES.STANDARD;
            const requiresExplicitConfirm =
              qa.sensitivityLevel !== 'STANDARD' || qa.source === 'AI_DRAFTED';

            return (
              <div
                key={qa.questionId}
                className="rounded-xl border border-slate-800 bg-slate-950/70 p-4 space-y-3"
              >
                <div className="flex flex-wrap items-start justify-between gap-2">
                  <div className="space-y-1">
                    <label
                      htmlFor={`answer-input-${qa.questionId}`}
                      className="block text-sm font-semibold text-white"
                    >
                      {qa.label}
                      {qa.required && <span className="ml-1 text-rose-400">*</span>}
                    </label>
                    <div className="flex flex-wrap items-center gap-1.5">
                      <span
                        className={`rounded-full border px-2 py-0.5 text-[10px] font-semibold ${sourceBadge.cls}`}
                      >
                        {sourceBadge.label}
                      </span>
                      <span
                        className={`rounded-full border px-2 py-0.5 text-[10px] font-semibold ${sensClass}`}
                      >
                        {qa.sensitivityLevel}
                      </span>
                      <span className="rounded-md border border-slate-800 bg-slate-900 px-1.5 py-0.5 text-[10px] text-slate-400">
                        {qa.inputType}
                      </span>
                    </div>
                  </div>

                  <label
                    className={`inline-flex items-center gap-2 rounded-lg border px-2.5 py-1.5 text-xs font-medium ${
                      requiresExplicitConfirm && !edit.confirmedByCandidate
                        ? 'border-amber-500/50 bg-amber-950/40 text-amber-200'
                        : 'border-slate-700 bg-slate-900 text-slate-200'
                    }`}
                  >
                    <input
                      type="checkbox"
                      aria-label={`Confirm Answer: ${qa.label}`}
                      checked={edit.confirmedByCandidate}
                      disabled={locked || !edit.answerText.trim()}
                      onChange={(e) =>
                        updateLocalAnswer(qa.questionId, {
                          confirmedByCandidate: e.target.checked,
                        })
                      }
                      className="accent-emerald-500"
                    />
                    Confirm Answer
                  </label>
                </div>

                {qa.needsCandidateReason && (
                  <p className="text-xs text-amber-200">{qa.needsCandidateReason}</p>
                )}

                {qa.inputType === 'TEXTAREA' ? (
                  <textarea
                    id={`answer-input-${qa.questionId}`}
                    rows={4}
                    disabled={locked}
                    value={edit.answerText}
                    onChange={(e) =>
                      updateLocalAnswer(qa.questionId, { answerText: e.target.value })
                    }
                    placeholder="Enter your verified answer…"
                    className={inputClass}
                  />
                ) : (qa.inputType === 'SELECT' || qa.inputType === 'RADIO') &&
                  Array.isArray(qa.options) &&
                  qa.options.length > 0 ? (
                  <select
                    id={`answer-input-${qa.questionId}`}
                    disabled={locked}
                    value={edit.answerText}
                    onChange={(e) =>
                      updateLocalAnswer(qa.questionId, { answerText: e.target.value })
                    }
                    className={inputClass}
                  >
                    <option value="">Select an option…</option>
                    {qa.options.map((opt) => (
                      <option key={opt} value={opt}>
                        {opt}
                      </option>
                    ))}
                  </select>
                ) : (
                  <input
                    id={`answer-input-${qa.questionId}`}
                    type="text"
                    disabled={locked}
                    value={edit.answerText}
                    onChange={(e) =>
                      updateLocalAnswer(qa.questionId, { answerText: e.target.value })
                    }
                    placeholder="Enter your verified answer…"
                    className={inputClass}
                  />
                )}

                {qa.source === 'AI_DRAFTED' &&
                  Array.isArray(qa.groundingCitations) &&
                  qa.groundingCitations.length > 0 && (
                    <div className="rounded-lg border border-indigo-500/30 bg-indigo-950/25 p-3 space-y-1">
                      <p className="text-[11px] font-semibold text-indigo-200">
                        Verified Resume / Profile Citations
                      </p>
                      <ul className="list-disc space-y-0.5 pl-4 text-xs text-slate-300">
                        {qa.groundingCitations.map((cite, idx) => (
                          <li key={`${cite}-${idx}`}>“{cite}”</li>
                        ))}
                      </ul>
                    </div>
                  )}
              </div>
            );
          })}

          {!locked && (
          <div className="flex flex-col gap-3 rounded-xl border border-slate-800 bg-slate-950/60 px-4 py-3 sm:flex-row sm:items-center sm:justify-between">
            <label className="inline-flex items-center gap-2 text-xs text-slate-300">
              <input
                type="checkbox"
                checked={saveToBank}
                onChange={(e) => setSaveToBank(e.target.checked)}
                className="accent-indigo-500"
              />
              Save confirmed STANDARD answers to Reusable Answer Bank
            </label>

            <button
              type="submit"
              disabled={saveAnswersMutation.isPending}
              className="rounded-lg bg-emerald-600 px-4 py-2 text-xs font-semibold text-white transition hover:bg-emerald-500 disabled:opacity-50"
            >
              {saveAnswersMutation.isPending ? 'Saving Answers…' : 'Save Answers & Confirmations'}
            </button>
          </div>
          )}
        </form>
      )}
    </section>
  );
}
