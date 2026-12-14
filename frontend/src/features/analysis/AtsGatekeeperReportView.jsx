import { useState } from 'react';
import { formatTimestamp, getScoreTone } from '../../utils/fileValidation.js';

const VERDICT_STYLES = {
  STRONG_FIT: 'border-emerald-500/30 bg-emerald-500/10 text-emerald-300',
  MODERATE_FIT: 'border-indigo-500/30 bg-indigo-500/10 text-indigo-300',
  PARTIAL_FIT: 'border-amber-500/30 bg-amber-500/10 text-amber-300',
  WEAK_FIT: 'border-rose-500/30 bg-rose-500/10 text-rose-300',
};

const RISK_STYLES = {
  LOW: 'border-emerald-500/30 bg-emerald-500/10 text-emerald-300',
  MODERATE: 'border-amber-500/30 bg-amber-500/10 text-amber-300',
  HIGH: 'border-rose-500/30 bg-rose-500/10 text-rose-300',
};

const MATCH_STYLES = {
  MATCHED: 'border-emerald-500/30 bg-emerald-500/10 text-emerald-300',
  PARTIAL: 'border-amber-500/30 bg-amber-500/10 text-amber-300',
  MISSING: 'border-rose-500/30 bg-rose-500/10 text-rose-300',
};

export function AtsGatekeeperReportView({ analysis }) {
  const [activeSkillTab, setActiveSkillTab] = useState('MATCHED');
  const [showEvidenceRefs, setShowEvidenceRefs] = useState(false);

  const report = analysis?.atsGatekeeperReport;
  if (!report) return null;

  const overall = report.overallAssessment;
  const scoreTone = getScoreTone(overall?.alignmentScore ?? 0);
  const verdictBadge = VERDICT_STYLES[overall?.verdict] ?? 'border-slate-700 bg-slate-800 text-slate-200';
  const riskBadge = RISK_STYLES[overall?.atsScreeningRisk] ?? 'border-slate-700 bg-slate-800 text-slate-200';

  const skillTabs = [
    { key: 'MATCHED', label: 'Matched', items: report.matchedSkills ?? [] },
    { key: 'PARTIAL', label: 'Partial', items: report.partiallyMatchedSkills ?? [] },
    { key: 'MISSING', label: 'Missing', items: report.missingSkills ?? [] },
  ];
  const currentTab = skillTabs.find((t) => t.key === activeSkillTab) ?? skillTabs[0];

  return (
    <div className="space-y-5">
      {/* Overall Assessment */}
      <section className="rounded-xl border border-slate-800 bg-slate-900/70 p-6">
        <div className="flex flex-wrap items-start justify-between gap-4 border-b border-slate-800 pb-5">
          <div className="min-w-0 flex-1">
            <div className="flex flex-wrap items-center gap-2">
              <span className="rounded border border-indigo-500/30 bg-indigo-500/10 px-2 py-0.5 text-[11px] font-medium text-indigo-300">
                ATS Gatekeeper
              </span>
              {analysis.resumeDeleted && (
                <span className="rounded border border-amber-500/30 bg-amber-500/10 px-2 py-0.5 text-[11px] text-amber-200">
                  Source Resume Deleted (Report Preserved)
                </span>
              )}
            </div>
            <h2 className="mt-2 text-lg font-semibold text-white">
              {analysis.jobTitle || 'Target Role Evaluation'}
            </h2>
            <p className="mt-0.5 text-xs text-slate-400">
              Resume: <span className="text-slate-200">{analysis.resumeFileName}</span> · Evaluated{' '}
              {formatTimestamp(analysis.completedAt || analysis.createdAt)}
            </p>
          </div>

          <div className="flex items-center gap-4 rounded-xl border border-slate-800 bg-slate-950 px-4 py-3">
            <div className="space-y-1 text-right">
              <p className="text-[10px] uppercase tracking-wider text-slate-400">ATS Alignment</p>
              <div className="flex flex-wrap justify-end gap-1.5">
                <span className={`rounded-full border px-2 py-0.5 text-[10px] font-medium ${verdictBadge}`}>
                  {(overall?.verdict || 'UNKNOWN').replace('_', ' ')}
                </span>
                <span className={`rounded-full border px-2 py-0.5 text-[10px] font-medium ${riskBadge}`}>
                  Risk: {overall?.atsScreeningRisk || 'UNKNOWN'}
                </span>
              </div>
            </div>
            <div className="flex items-baseline gap-0.5 tabular-nums">
              <span className={`text-3xl font-bold ${scoreTone.text}`}>
                {overall?.alignmentScore ?? 0}
              </span>
              <span className="text-xs text-slate-500">/100</span>
            </div>
          </div>
        </div>

        <p className="mt-4 text-sm leading-relaxed text-slate-200">{overall?.summary}</p>

        {/* Summary Counters */}
        <div className="mt-5 grid grid-cols-2 gap-3 sm:grid-cols-4">
          <StatBox label="Matched Skills" value={report.matchedSkills?.length ?? 0} tone="text-emerald-300" />
          <StatBox label="Partial Matches" value={report.partiallyMatchedSkills?.length ?? 0} tone="text-amber-300" />
          <StatBox label="Missing Skills" value={report.missingSkills?.length ?? 0} tone="text-rose-300" />
          <StatBox
            label="Keyword Coverage"
            value={`${report.keywordAnalysis?.estimatedCoveragePercent ?? 0}%`}
            tone="text-indigo-300"
          />
        </div>
      </section>

      {/* Evidence-Based Skill Findings */}
      <section className="rounded-xl border border-slate-800 bg-slate-900/70 p-6">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h3 className="text-sm font-semibold text-white">Evidence-Based Skill Evaluation</h3>
            <p className="mt-0.5 text-xs text-slate-400">
              Every matched or partial skill cites verbatim supporting evidence from your resume.
            </p>
          </div>

          <div className="flex rounded-lg border border-slate-800 bg-slate-950 p-1" role="tablist">
            {skillTabs.map((tab) => (
              <button
                key={tab.key}
                type="button"
                role="tab"
                aria-selected={activeSkillTab === tab.key}
                onClick={() => setActiveSkillTab(tab.key)}
                className={`rounded-md px-3 py-1.5 text-xs font-medium transition ${
                  activeSkillTab === tab.key
                    ? 'bg-slate-800 text-white'
                    : 'text-slate-400 hover:text-slate-200'
                }`}
              >
                {tab.label} ({tab.items.length})
              </button>
            ))}
          </div>
        </div>

        <div className="mt-4 space-y-3">
          {currentTab.items.length === 0 ? (
            <p className="rounded-lg border border-dashed border-slate-800 bg-slate-950/40 px-4 py-6 text-center text-xs text-slate-400">
              No {currentTab.label.toLowerCase()} skill findings recorded.
            </p>
          ) : (
            currentTab.items.map((finding, idx) => (
              <div
                key={`${finding.skill}-${idx}`}
                className="rounded-lg border border-slate-800 bg-slate-950/60 p-4"
              >
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="text-sm font-semibold text-white">{finding.skill}</span>
                    {finding.requirementType && (
                      <span className="rounded border border-slate-700 bg-slate-900 px-1.5 py-0.5 text-[10px] font-medium text-slate-300">
                        {finding.requirementType}
                      </span>
                    )}
                  </div>
                  <div className="flex items-center gap-1.5">
                    <span
                      className={`rounded-full border px-2 py-0.5 text-[10px] font-medium ${
                        MATCH_STYLES[finding.matchStatus] ?? 'border-slate-700 text-slate-300'
                      }`}
                    >
                      {finding.matchStatus}
                    </span>
                    <span className="rounded-full border border-slate-800 bg-slate-900 px-2 py-0.5 text-[10px] text-slate-400">
                      Confidence: {finding.confidence}
                    </span>
                  </div>
                </div>

                <p className="mt-2 text-xs leading-relaxed text-slate-300">{finding.explanation}</p>

                {finding.resumeEvidence && (
                  <blockquote className="mt-2.5 rounded border-l-2 border-indigo-500 bg-slate-900/80 px-3 py-2 font-mono text-[11px] text-slate-300">
                    &ldquo;{finding.resumeEvidence}&rdquo;
                  </blockquote>
                )}
              </div>
            ))
          )}
        </div>
      </section>

      {/* Experience & Education Alignment */}
      <div className="grid gap-5 md:grid-cols-2">
        <section className="rounded-xl border border-slate-800 bg-slate-900/70 p-5">
          <div className="flex items-center justify-between gap-2">
            <h3 className="text-xs font-semibold uppercase tracking-wider text-slate-300">
              Experience &amp; Responsibility Alignment
            </h3>
            <span className="rounded border border-slate-700 bg-slate-950 px-2 py-0.5 text-[10px] font-medium text-slate-200">
              {report.experienceAlignment?.alignmentLevel}
            </span>
          </div>
          <p className="mt-2.5 text-xs leading-relaxed text-slate-300">
            {report.experienceAlignment?.relevantExperienceSummary}
          </p>
          {report.experienceAlignment?.responsibilityAlignmentSummary && (
            <p className="mt-2 text-xs leading-relaxed text-slate-400">
              {report.experienceAlignment.responsibilityAlignmentSummary}
            </p>
          )}
          {report.experienceAlignment?.alignedResponsibilities?.length > 0 && (
            <div className="mt-3">
              <p className="text-[11px] font-medium text-emerald-300">Aligned Responsibilities</p>
              <ul className="mt-1 list-disc space-y-1 pl-4 text-xs text-slate-300">
                {report.experienceAlignment.alignedResponsibilities.map((item, i) => (
                  <li key={i}>{item}</li>
                ))}
              </ul>
            </div>
          )}
          {report.experienceAlignment?.experienceGaps?.length > 0 && (
            <div className="mt-3">
              <p className="text-[11px] font-medium text-amber-300">Experience Gaps</p>
              <ul className="mt-1 list-disc space-y-1 pl-4 text-xs text-slate-300">
                {report.experienceAlignment.experienceGaps.map((item, i) => (
                  <li key={i}>{item}</li>
                ))}
              </ul>
            </div>
          )}
        </section>

        <section className="rounded-xl border border-slate-800 bg-slate-900/70 p-5">
          <div className="flex items-center justify-between gap-2">
            <h3 className="text-xs font-semibold uppercase tracking-wider text-slate-300">
              Education &amp; Qualifications
            </h3>
            <span className="rounded border border-slate-700 bg-slate-950 px-2 py-0.5 text-[10px] font-medium text-slate-200">
              {report.educationAlignment?.alignmentLevel}
            </span>
          </div>
          <dl className="mt-3 space-y-2 text-xs">
            <div>
              <dt className="text-[11px] text-slate-500">JD Expectation</dt>
              <dd className="text-slate-200">
                {report.educationAlignment?.requiredQualifications || 'Not explicitly specified'}
              </dd>
            </div>
            <div>
              <dt className="text-[11px] text-slate-500">Observed in Resume</dt>
              <dd className="text-slate-200">
                {report.educationAlignment?.observedQualifications || 'None explicitly cited'}
              </dd>
            </div>
          </dl>
          <p className="mt-2.5 text-xs leading-relaxed text-slate-300">
            {report.educationAlignment?.explanation}
          </p>
          {report.educationAlignment?.evidenceQuote && (
            <blockquote className="mt-2.5 rounded border-l-2 border-slate-600 bg-slate-950 px-3 py-2 font-mono text-[11px] text-slate-300">
              &ldquo;{report.educationAlignment.evidenceQuote}&rdquo;
            </blockquote>
          )}
        </section>
      </div>

      {/* Contextual Keyword Analysis */}
      <section className="rounded-xl border border-slate-800 bg-slate-900/70 p-5">
        <div className="flex items-center justify-between gap-2">
          <h3 className="text-xs font-semibold uppercase tracking-wider text-slate-300">
            Contextual Keyword Analysis
          </h3>
          <span className="font-mono text-xs font-semibold text-indigo-300">
            {report.keywordAnalysis?.estimatedCoveragePercent ?? 0}% contextual coverage
          </span>
        </div>
        {report.keywordAnalysis?.contextNotes && (
          <p className="mt-2 text-xs text-slate-300">{report.keywordAnalysis.contextNotes}</p>
        )}
        <div className="mt-3 grid gap-3 sm:grid-cols-2">
          <div className="rounded-lg border border-slate-800 bg-slate-950/50 p-3">
            <p className="text-[11px] font-medium text-emerald-300">Contextually Matched Terms</p>
            <div className="mt-2 flex flex-wrap gap-1.5">
              {report.keywordAnalysis?.contextuallyMatchedKeywords?.length ? (
                report.keywordAnalysis.contextuallyMatchedKeywords.map((kw, idx) => (
                  <span
                    key={idx}
                    className="rounded border border-emerald-500/30 bg-emerald-500/10 px-2 py-0.5 text-[11px] text-emerald-200"
                  >
                    {kw}
                  </span>
                ))
              ) : (
                <span className="text-xs text-slate-500">None listed</span>
              )}
            </div>
          </div>
          <div className="rounded-lg border border-slate-800 bg-slate-950/50 p-3">
            <p className="text-[11px] font-medium text-rose-300">Missing Priority Keywords</p>
            <div className="mt-2 flex flex-wrap gap-1.5">
              {report.keywordAnalysis?.missingPriorityKeywords?.length ? (
                report.keywordAnalysis.missingPriorityKeywords.map((kw, idx) => (
                  <span
                    key={idx}
                    className="rounded border border-rose-500/30 bg-rose-500/10 px-2 py-0.5 text-[11px] text-rose-200"
                  >
                    {kw}
                  </span>
                ))
              ) : (
                <span className="text-xs text-slate-400">No high-priority keyword gaps</span>
              )}
            </div>
          </div>
        </div>
      </section>

      {/* Strengths, Improvement Areas & Recommendations */}
      <div className="grid gap-5 md:grid-cols-3">
        <ListCard title="Strengths" items={report.strengths} accent="text-emerald-300" />
        <ListCard title="Improvement Areas" items={report.improvementAreas} accent="text-amber-300" />
        <ListCard title="Recommendations" items={report.recommendations} accent="text-indigo-300" />
      </div>

      {/* Evidence References & Model Telemetry */}
      <section className="rounded-xl border border-slate-800 bg-slate-900/60 p-4">
        <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
          <button
            type="button"
            onClick={() => setShowEvidenceRefs((prev) => !prev)}
            className="font-medium text-slate-300 hover:text-white"
          >
            {showEvidenceRefs ? 'Hide' : 'Show'} Evidence References ({report.evidenceReferences?.length ?? 0})
          </button>

          {analysis.modelMetadata && (
            <div className="flex flex-wrap items-center gap-x-3 gap-y-1 font-mono text-[11px] text-slate-500">
              <span>Model: {analysis.modelMetadata.modelName}</span>
              <span>Latency: {analysis.modelMetadata.latencyMs}ms</span>
              {analysis.modelMetadata.totalTokens != null && (
                <span>Tokens: {analysis.modelMetadata.totalTokens}</span>
              )}
              <span>Prompt: {analysis.modelMetadata.promptVersion}</span>
            </div>
          )}
        </div>

        {showEvidenceRefs && report.evidenceReferences?.length > 0 && (
          <div className="mt-3 space-y-2 border-t border-slate-800 pt-3">
            {report.evidenceReferences.map((ref, idx) => (
              <div key={idx} className="rounded border border-slate-800 bg-slate-950/60 p-2.5 text-xs">
                <div className="flex items-center justify-between gap-2">
                  <span className="font-medium text-slate-200">{ref.claim}</span>
                  {ref.sectionHint && (
                    <span className="text-[10px] text-slate-500">{ref.sectionHint}</span>
                  )}
                </div>
                <p className="mt-1 font-mono text-[11px] text-slate-400">
                  &ldquo;{ref.resumeExcerpt}&rdquo;
                </p>
              </div>
            ))}
          </div>
        )}
      </section>
    </div>
  );
}

function StatBox({ label, value, tone }) {
  return (
    <div className="rounded-lg border border-slate-800 bg-slate-950/60 px-3 py-2.5">
      <p className="text-[10px] uppercase tracking-wider text-slate-500">{label}</p>
      <p className={`mt-1 text-lg font-semibold tabular-nums ${tone}`}>{value}</p>
    </div>
  );
}

function ListCard({ title, items, accent }) {
  return (
    <section className="rounded-xl border border-slate-800 bg-slate-900/70 p-4">
      <h3 className={`text-xs font-semibold uppercase tracking-wider ${accent}`}>{title}</h3>
      {items?.length ? (
        <ul className="mt-2.5 list-disc space-y-1.5 pl-4 text-xs leading-relaxed text-slate-300">
          {items.map((item, idx) => (
            <li key={idx}>{item}</li>
          ))}
        </ul>
      ) : (
        <p className="mt-2 text-xs text-slate-500">None reported.</p>
      )}
    </section>
  );
}
