import { useState } from 'react';
import { Link } from 'react-router-dom';
import { REVIEW_AGENTS } from '../../constants/agents.js';
import { formatTimestamp, getScoreTone } from '../../utils/fileValidation.js';
import { AtsGatekeeperReportView } from './AtsGatekeeperReportView.jsx';

const FIT_BADGE = {
  STRONG_MATCH: 'border-emerald-500/30 bg-emerald-500/10 text-emerald-300',
  GOOD_MATCH: 'border-indigo-500/30 bg-indigo-500/10 text-indigo-300',
  PARTIAL_MATCH: 'border-amber-500/30 bg-amber-500/10 text-amber-300',
  WEAK_MATCH: 'border-rose-500/30 bg-rose-500/10 text-rose-300',
};

export function FinalHiringReportView({ analysis }) {
  const [selectedAgentId, setSelectedAgentId] = useState('ATS_GATEKEEPER');
  const [showWeights, setShowWeights] = useState(false);

  const finalReport = analysis?.finalHiringReport;
  const executions = analysis?.agentExecutions || {};
  const reports = analysis?.agentReports || {};

  if (!finalReport) return null;

  const scoreTone = getScoreTone(finalReport.weightedScore ?? 0);
  const fitClass =
    FIT_BADGE[finalReport.fitClassification] ?? 'border-slate-700 bg-slate-800 text-slate-300';

  const activeExec = executions[selectedAgentId];
  const activeReport = reports[selectedAgentId];

  return (
    <div className="space-y-5">
      {/* Provisional Warning Banner */}
      {finalReport.provisional && (
        <div
          role="alert"
          className="rounded-xl border border-amber-500/40 bg-amber-500/10 p-4 text-xs text-amber-100"
        >
          <p className="font-semibold uppercase tracking-wider text-amber-200">
            Provisional Result — Critical Reviewer Unavailable
          </p>
          <p className="mt-1 leading-relaxed text-amber-100/90">
            {finalReport.provisionalReason}
          </p>
        </div>
      )}

      {/* Non-Critical Missing Agents Notice */}
      {!finalReport.provisional && finalReport.missingAgents?.length > 0 && finalReport.quorumMet && (
        <div
          role="status"
          className="rounded-xl border border-amber-500/30 bg-amber-500/10 px-4 py-3 text-xs text-amber-200"
        >
          Partial completion ({finalReport.succeededAgentCount}/7 reviewers): missing{' '}
          <span className="font-medium">{finalReport.missingAgents.join(', ')}</span>. Weights were
          transparently renormalized across completed reviewers (failed agents are never scored as 0).
        </div>
      )}

      {/* Quorum Failure Banner */}
      {!finalReport.quorumMet && (
        <div
          role="alert"
          className="rounded-xl border border-rose-500/40 bg-rose-500/10 p-4 text-xs text-rose-100"
        >
          <p className="font-semibold uppercase tracking-wider text-rose-200">
            Analysis Failed — Minimum Quorum Not Reached ({finalReport.succeededAgentCount}/
            {finalReport.minimumQuorumRequired} Required)
          </p>
          <p className="mt-1">{finalReport.executiveSummary}</p>
        </div>
      )}

      {/* Final Aggregate Verdict Card */}
      <section className="rounded-xl border border-slate-800 bg-slate-900/70 p-6">
        <div className="flex flex-wrap items-start justify-between gap-4 border-b border-slate-800 pb-5">
          <div className="min-w-0 flex-1">
            <div className="flex flex-wrap items-center gap-2">
              <span className="rounded border border-indigo-500/30 bg-indigo-500/10 px-2 py-0.5 text-[11px] font-medium text-indigo-300">
                7-Agent Final Hiring Analysis
              </span>
              {finalReport.provisional && (
                <span className="rounded border border-amber-500/40 bg-amber-500/15 px-2 py-0.5 text-[11px] font-semibold text-amber-200">
                  PROVISIONAL
                </span>
              )}
              {analysis.resumeDeleted && (
                <span className="rounded border border-amber-500/30 bg-amber-500/10 px-2 py-0.5 text-[11px] text-amber-200">
                  Source Resume Deleted (Report Preserved)
                </span>
              )}
            </div>
            <h2 className="mt-2 text-lg font-semibold text-white">
              {analysis.jobTitle || 'Multi-Agent Role Assessment'}
            </h2>
            <p className="mt-0.5 text-xs text-slate-400">
              Resume: <span className="text-slate-200">{analysis.resumeFileName}</span> · Completed{' '}
              {formatTimestamp(analysis.completedAt || analysis.createdAt)}
            </p>
          </div>

          <div className="flex items-center gap-4 rounded-xl border border-slate-800 bg-slate-950 px-4 py-3">
            <div className="space-y-1 text-right">
              <p className="text-[10px] uppercase tracking-wider text-slate-400">
                {finalReport.provisional ? 'Provisional Fit' : 'Final Aggregate Fit'}
              </p>
              {finalReport.fitClassification ? (
                <span className={`inline-block rounded-full border px-2.5 py-0.5 text-[10px] font-semibold ${fitClass}`}>
                  {finalReport.fitClassification.replace('_', ' ')}
                </span>
              ) : (
                <span className="inline-block rounded-full border border-rose-500/30 bg-rose-500/10 px-2.5 py-0.5 text-[10px] font-semibold text-rose-300">
                  UNAVAILABLE
                </span>
              )}
            </div>
            <div className="flex items-baseline gap-0.5 tabular-nums">
              <span className={`text-3xl font-bold ${finalReport.weightedScore != null ? scoreTone.text : 'text-slate-500'}`}>
                {finalReport.weightedScore != null ? finalReport.weightedScore : '--'}
              </span>
              <span className="text-xs text-slate-500">/100</span>
            </div>
          </div>
        </div>

        <p className="mt-4 text-sm leading-relaxed text-slate-200">{finalReport.executiveSummary}</p>

        {finalReport.quorumMet && !analysis.resumeDeleted && analysis.id && (
          <div className="mt-4 flex flex-wrap items-center justify-between gap-3 rounded-lg border border-indigo-500/30 bg-indigo-500/10 px-4 py-3">
            <div>
              <p className="text-xs font-semibold text-indigo-200">
                Ready to improve this resume without fabricating experience?
              </p>
              <p className="mt-0.5 text-[11px] text-slate-300">
                Launch the AI Resume Fixer to review evidence-backed rewrites, approve or edit changes, and export PDF or DOCX.
              </p>
            </div>
            <Link
              to={`/fixer?analysisId=${analysis.id}`}
              className="rounded-lg bg-indigo-600 px-3.5 py-2 text-xs font-semibold text-white transition hover:bg-indigo-500"
            >
              Open AI Resume Fixer →
            </Link>
          </div>
        )}

        {finalReport.classificationCapReason && (
          <p className="mt-2 rounded-lg border border-amber-500/30 bg-amber-500/10 px-3 py-2 text-xs text-amber-200">
            Guardrail Applied: {finalReport.classificationCapReason}
          </p>
        )}

        {/* Summary KPI Strip */}
        <div className="mt-5 grid grid-cols-2 gap-3 sm:grid-cols-4">
          <MetricBox
            label="Reviewers Succeeded"
            value={`${finalReport.succeededAgentCount} / 7`}
            tone={finalReport.succeededAgentCount === 7 ? 'text-emerald-300' : 'text-amber-300'}
          />
          <MetricBox
            label="Aggregate Confidence"
            value={
              finalReport.aggregateConfidenceScore != null
                ? `${finalReport.aggregateConfidenceScore}%`
                : '--'
            }
            tone="text-indigo-300"
          />
          <MetricBox
            label="Disagreements"
            value={finalReport.majorDisagreements?.length ?? 0}
            tone={finalReport.majorDisagreements?.length ? 'text-amber-300' : 'text-emerald-300'}
          />
          <MetricBox
            label="Status"
            value={analysis.analysisStatus}
            tone={
              analysis.analysisStatus === 'COMPLETED'
                ? 'text-emerald-300'
                : analysis.analysisStatus === 'PROVISIONAL'
                  ? 'text-amber-300'
                  : 'text-rose-300'
            }
          />
        </div>

        {/* Transparent Scoring Breakdown Toggle */}
        {finalReport.scoringBreakdown && (
          <div className="mt-4 border-t border-slate-800 pt-3">
            <button
              type="button"
              onClick={() => setShowWeights((prev) => !prev)}
              className="text-xs font-medium text-indigo-300 hover:text-indigo-200"
            >
              {showWeights ? 'Hide' : 'Show'} Transparent Scoring Weights &amp; Formula
            </button>
            {showWeights && (
              <div className="mt-3 rounded-lg border border-slate-800 bg-slate-950/70 p-3.5 text-xs">
                <div className="grid gap-2 sm:grid-cols-2 lg:grid-cols-4">
                  {REVIEW_AGENTS.map((agent) => {
                    const cfg = finalReport.scoringBreakdown.configuredWeights?.[agent.id];
                    const eff = finalReport.scoringBreakdown.effectiveWeightsUsed?.[agent.id];
                    const sc = finalReport.scoringBreakdown.agentScoresIncluded?.[agent.id];
                    return (
                      <div key={agent.id} className="rounded border border-slate-800 bg-slate-900/70 p-2.5">
                        <p className="font-medium text-slate-200">{agent.name}</p>
                        <p className="mt-1 font-mono text-[11px] text-slate-400">
                          Score: {sc != null ? `${sc}/100` : 'Missing'}
                        </p>
                        <p className="font-mono text-[11px] text-slate-500">
                          Weight: {cfg}% {eff != null ? `(eff ${(eff * 100).toFixed(1)}%)` : '(excluded)'}
                        </p>
                      </div>
                    );
                  })}
                </div>
                {finalReport.scoringBreakdown.atsStructuralScore != null && (
                  <p className="mt-2.5 text-[11px] text-slate-400">
                    ATS Gatekeeper composite ({finalReport.scoringBreakdown.atsCompositeScore}/100) =
                    35% Deterministic Structural ({finalReport.scoringBreakdown.atsStructuralScore}) +
                    65% Gemini Semantic ({finalReport.scoringBreakdown.atsSemanticScore}).
                  </p>
                )}
              </div>
            )}
          </div>
        )}
      </section>

      {/* Major Cross-Agent Disagreements */}
      {finalReport.majorDisagreements?.length > 0 && (
        <section className="rounded-xl border border-amber-500/30 bg-amber-500/5 p-5">
          <h3 className="text-xs font-semibold uppercase tracking-wider text-amber-200">
            Major Cross-Agent Disagreements ({finalReport.majorDisagreements.length})
          </h3>
          <div className="mt-3 space-y-2.5">
            {finalReport.majorDisagreements.map((d, idx) => (
              <div
                key={idx}
                className="rounded-lg border border-amber-500/20 bg-slate-950/70 p-3.5 text-xs"
              >
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <span className="font-semibold text-amber-200">
                    {d.highPerspective} ({d.highScore}) vs. {d.lowPerspective} ({d.lowScore})
                  </span>
                  <span className="font-mono text-[11px] text-amber-300">
                    Spread: {d.spread} pts
                  </span>
                </div>
                <p className="mt-1.5 leading-relaxed text-slate-300">{d.explanation}</p>
              </div>
            ))}
          </div>
        </section>
      )}

      {/* Top Strengths, Concerns & Prioritized Recommendations */}
      <div className="grid gap-5 md:grid-cols-3">
        <AggregateListCard title="Top Strengths" items={finalReport.topStrengths} accent="text-emerald-300" />
        <AggregateListCard title="Key Concerns & Gaps" items={finalReport.topConcernsAndGaps} accent="text-amber-300" />
        <AggregateListCard title="Recommendations" items={finalReport.prioritizedRecommendations} accent="text-indigo-300" />
      </div>

      {/* Seven Independent Reviewers Explorer */}
      <section className="rounded-xl border border-slate-800 bg-slate-900/70 p-6">
        <h3 className="text-sm font-semibold text-white">Individual Reviewer Perspectives (7 Agents)</h3>
        <p className="mt-0.5 text-xs text-slate-400">
          Each reviewer evaluated the original resume and job description independently.
        </p>

        <div className="mt-4 grid gap-2 sm:grid-cols-2 lg:grid-cols-4" role="tablist">
          {REVIEW_AGENTS.map((agent) => {
            const exec = executions[agent.id];
            const isSelected = selectedAgentId === agent.id;
            const failed = exec?.status === 'FAILED';
            const tone = getScoreTone(exec?.score ?? 0);
            return (
              <button
                key={agent.id}
                type="button"
                role="tab"
                aria-selected={isSelected}
                onClick={() => setSelectedAgentId(agent.id)}
                className={`rounded-lg border p-3 text-left transition ${
                  isSelected
                    ? 'border-indigo-500 bg-slate-950'
                    : 'border-slate-800 bg-slate-950/50 hover:border-slate-700'
                }`}
              >
                <div className="flex items-center justify-between gap-2">
                  <span className="truncate text-xs font-semibold text-slate-100">{agent.name}</span>
                  {failed ? (
                    <span className="rounded border border-rose-500/40 bg-rose-500/10 px-1.5 py-0.5 text-[10px] font-medium text-rose-300">
                      FAILED
                    </span>
                  ) : exec?.score != null ? (
                    <span className={`font-mono text-xs font-bold tabular-nums ${tone.text}`}>
                      {exec.score}
                    </span>
                  ) : (
                    <span className="text-[10px] text-slate-500">{exec?.status || 'N/A'}</span>
                  )}
                </div>
                <p className="mt-1 truncate text-[10px] text-slate-500">
                  {exec?.verdict ? exec.verdict.replace('_', ' ') : exec?.errorCode || agent.focus}
                </p>
              </button>
            );
          })}
        </div>

        {/* Selected Agent Detail Body */}
        <div className="mt-5 border-t border-slate-800 pt-5">
          {activeExec?.status === 'FAILED' ? (
            <div className="rounded-lg border border-rose-500/30 bg-rose-500/10 p-4 text-xs text-rose-200">
              <p className="font-semibold text-rose-100">
                {selectedAgentId} failed during execution ({activeExec.errorCode || 'ERROR'})
              </p>
              <p className="mt-1">{activeExec.errorMessage}</p>
            </div>
          ) : selectedAgentId === 'ATS_GATEKEEPER' && analysis.atsGatekeeperReport ? (
            <AtsGatekeeperReportView analysis={analysis} />
          ) : activeReport ? (
            <StandardAgentReportDetail
              agentId={selectedAgentId}
              execution={activeExec}
              report={activeReport}
            />
          ) : (
            <p className="text-xs text-slate-400">No report available for this reviewer.</p>
          )}
        </div>
      </section>
    </div>
  );
}

function StandardAgentReportDetail({ agentId, execution, report }) {
  const scoreTone = getScoreTone(report.overallFitScore ?? 0);
  const verdictBadge = FIT_BADGE[report.verdict] ?? 'border-slate-700 bg-slate-800 text-slate-300';

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <h4 className="text-base font-semibold text-white">
            {REVIEW_AGENTS.find((a) => a.id === agentId)?.name || agentId}
          </h4>
          <p className="mt-1 text-xs leading-relaxed text-slate-300">
            {report.evaluationExplanation}
          </p>
        </div>
        <div className="flex items-center gap-3 rounded-lg border border-slate-800 bg-slate-950 px-3.5 py-2.5">
          <div className="text-right">
            <span className={`inline-block rounded-full border px-2 py-0.5 text-[10px] font-medium ${verdictBadge}`}>
              {(report.verdict || '').replace('_', ' ')}
            </span>
            <p className="mt-1 font-mono text-[10px] text-slate-400">
              Confidence: {report.confidenceScore}%
              {execution?.durationMs != null ? ` · ${(execution.durationMs / 1000).toFixed(1)}s` : ''}
            </p>
          </div>
          <span className={`font-mono text-2xl font-bold tabular-nums ${scoreTone.text}`}>
            {report.overallFitScore}
          </span>
        </div>
      </div>

      {/* Competitive Benchmark explicit disclaimer & assumptions */}
      {report.benchmarkDisclaimer && (
        <div className="rounded-lg border border-slate-700 bg-slate-950/70 p-3 text-xs text-slate-300">
          <p className="font-medium text-slate-200">Benchmark Scope</p>
          <p className="mt-0.5 text-slate-400">{report.benchmarkDisclaimer}</p>
          {report.explicitAssumptionsAndEstimates?.length > 0 && (
            <ul className="mt-2 list-disc space-y-1 pl-4 text-[11px] text-slate-400">
              {report.explicitAssumptionsAndEstimates.map((a, i) => (
                <li key={i}>{a}</li>
              ))}
            </ul>
          )}
        </div>
      )}

      {/* Technical Lead Verified Technologies */}
      {report.verifiedTechnologies?.length > 0 && (
        <div className="rounded-lg border border-slate-800 bg-slate-950/60 p-3.5">
          <p className="text-[11px] font-semibold uppercase tracking-wider text-indigo-300">
            Verified Technologies
          </p>
          <div className="mt-2 space-y-2">
            {report.verifiedTechnologies.map((t, i) => (
              <div key={i} className="rounded border border-slate-800 bg-slate-900/70 p-2.5 text-xs">
                <div className="flex items-center justify-between gap-2">
                  <span className="font-semibold text-white">{t.technology}</span>
                  <span className="rounded border border-slate-700 px-1.5 py-0.5 text-[10px] text-slate-300">
                    {t.depthLevel}
                  </span>
                </div>
                <p className="mt-1 font-mono text-[11px] text-slate-400">&ldquo;{t.resumeEvidence}&rdquo;</p>
              </div>
            ))}
          </div>
        </div>
      )}

      {/* Strengths, Concerns & Recommendations */}
      <div className="grid gap-4 md:grid-cols-3">
        <AggregateListCard title="Key Strengths" items={report.keyStrengths} accent="text-emerald-300" />
        <AggregateListCard title="Concerns & Gaps" items={report.keyConcernsAndGaps} accent="text-amber-300" />
        <AggregateListCard title="Recommendations" items={report.actionableRecommendations} accent="text-indigo-300" />
      </div>

      {/* Grounded Resume Evidence & Missing Evidence */}
      <div className="grid gap-4 md:grid-cols-2">
        <div className="rounded-lg border border-slate-800 bg-slate-950/60 p-4">
          <p className="text-[11px] font-semibold uppercase tracking-wider text-slate-300">
            Grounded Resume Evidence ({report.resumeEvidence?.length ?? 0})
          </p>
          {report.resumeEvidence?.length ? (
            <div className="mt-2.5 space-y-2">
              {report.resumeEvidence.map((ev, i) => (
                <div key={i} className="rounded border border-slate-800 bg-slate-900/60 p-2.5 text-xs">
                  <p className="font-medium text-slate-200">{ev.claim}</p>
                  <p className="mt-1 font-mono text-[11px] text-slate-400">
                    &ldquo;{ev.resumeExcerpt}&rdquo;
                  </p>
                </div>
              ))}
            </div>
          ) : (
            <p className="mt-2 text-xs text-slate-500">No evidence excerpts cited.</p>
          )}
        </div>

        <div className="rounded-lg border border-slate-800 bg-slate-950/60 p-4">
          <p className="text-[11px] font-semibold uppercase tracking-wider text-slate-300">
            Missing or Insufficient Evidence ({report.missingOrInsufficientEvidence?.length ?? 0})
          </p>
          {report.missingOrInsufficientEvidence?.length ? (
            <ul className="mt-2.5 list-disc space-y-1.5 pl-4 text-xs text-slate-300">
              {report.missingOrInsufficientEvidence.map((item, i) => (
                <li key={i}>{item}</li>
              ))}
            </ul>
          ) : (
            <p className="mt-2 text-xs text-slate-500">No missing evidence flagged.</p>
          )}
        </div>
      </div>
    </div>
  );
}

function MetricBox({ label, value, tone }) {
  return (
    <div className="rounded-lg border border-slate-800 bg-slate-950/60 px-3 py-2.5">
      <p className="text-[10px] uppercase tracking-wider text-slate-500">{label}</p>
      <p className={`mt-1 text-base font-semibold tabular-nums ${tone}`}>{value}</p>
    </div>
  );
}

function AggregateListCard({ title, items, accent }) {
  return (
    <div className="rounded-lg border border-slate-800 bg-slate-950/60 p-4">
      <h4 className={`text-[11px] font-semibold uppercase tracking-wider ${accent}`}>{title}</h4>
      {items?.length ? (
        <ul className="mt-2 list-disc space-y-1.5 pl-4 text-xs leading-relaxed text-slate-300">
          {items.map((item, i) => (
            <li key={i}>{item}</li>
          ))}
        </ul>
      ) : (
        <p className="mt-2 text-xs text-slate-500">None reported.</p>
      )}
    </div>
  );
}
