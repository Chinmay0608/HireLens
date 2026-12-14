import { Link } from 'react-router-dom';
import { getScoreTone } from '../../utils/fileValidation.js';

export function StructuralAtsCard({ resume }) {
  const report = resume?.structuralAtsReport;
  if (!report) return null;

  const tone = getScoreTone(report.structuralScore);
  const displayLinks = buildDisplayLinks(report);

  return (
    <section className="space-y-5 rounded-xl border border-slate-800 bg-slate-900/70 p-6">
      {/* Header & Overall Score */}
      <div className="flex flex-wrap items-start justify-between gap-4 border-b border-slate-800 pb-5">
        <div className="min-w-0 flex-1">
          <div className="flex flex-wrap items-center gap-2">
            <span className="rounded border border-slate-700 bg-slate-950 px-2 py-0.5 font-mono text-[11px] text-slate-300">
              {resume.documentType}
            </span>
            <h2 className="truncate text-lg font-semibold text-white">
              {resume.originalFileName}
            </h2>
          </div>
          <p className="mt-1.5 text-xs text-slate-400">{report.disclaimer}</p>
        </div>

        <div className="flex items-center gap-3 rounded-xl border border-slate-800 bg-slate-950 px-4 py-3">
          <div className="text-right">
            <p className="text-[11px] uppercase tracking-wider text-slate-400">
              Structural Score
            </p>
            <p className={`text-xs font-medium ${tone.text}`}>{tone.label}</p>
          </div>
          <div className="flex items-baseline gap-0.5 tabular-nums">
            <span className="text-3xl font-bold text-white">{report.structuralScore}</span>
            <span className="text-xs text-slate-500">/100</span>
          </div>
        </div>
      </div>

      {/* Scanned / Formatting Warnings */}
      {(report.isLikelyScanned || (report.formattingWarnings && report.formattingWarnings.length > 0)) && (
        <div className="rounded-lg border border-amber-500/30 bg-amber-500/10 p-4">
          <p className="text-xs font-semibold uppercase tracking-wider text-amber-200">
            {report.isLikelyScanned ? 'Scanned / Image-Based PDF Detected' : 'Formatting & Extraction Warnings'}
          </p>
          <ul className="mt-2 list-disc space-y-1 pl-4 text-xs text-amber-100/90">
            {report.formattingWarnings.map((warning, idx) => (
              <li key={idx}>{warning}</li>
            ))}
          </ul>
        </div>
      )}

      {/* Key Metrics */}
      <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-6">
        <MetricTile label="Pages" value={report.pageCount} />
        <MetricTile label="Words" value={report.wordCount} />
        <MetricTile label="Profile" value={(report.seniorityProfile || 'MID_LEVEL').replace('_', ' ')} />
        <MetricTile label="Email" value={report.hasEmail ? 'Detected' : 'Not found'} positive={report.hasEmail} />
        <MetricTile label="Phone" value={report.hasPhone ? 'Detected' : 'Optional'} positive={report.hasPhone} neutralIfFalse />
        <MetricTile
          label="Links"
          value={displayLinks.length ? `${displayLinks.length} found` : 'None'}
          positive={displayLinks.length > 0}
          neutralIfFalse
        />
      </div>

      {/* 5-Component Breakdown */}
      <div>
        <h3 className="text-xs font-semibold uppercase tracking-wider text-slate-300">
          Component Breakdown (100 Points Total)
        </h3>
        <div className="mt-3 space-y-3">
          {report.componentScores?.map((component) => {
            const pct =
              component.maxPoints > 0
                ? Math.round((component.earnedPoints / component.maxPoints) * 100)
                : 0;
            const compTone = getScoreTone(pct);
            return (
              <div
                key={component.key}
                className="rounded-lg border border-slate-800 bg-slate-950/60 p-3.5"
              >
                <div className="flex items-center justify-between gap-2 text-xs">
                  <span className="font-medium text-slate-100">{component.label}</span>
                  <span className="font-mono font-semibold tabular-nums text-slate-200">
                    {component.earnedPoints} / {component.maxPoints}
                  </span>
                </div>
                <div className="mt-2 h-1.5 w-full overflow-hidden rounded-full bg-slate-800">
                  <div
                    className={`h-full rounded-full ${compTone.bar}`}
                    style={{ width: `${pct}%` }}
                  />
                </div>
                <p className="mt-1.5 text-[11px] text-slate-400">{component.summary}</p>
              </div>
            );
          })}
        </div>
      </div>

      {/* Section Detection */}
      <div className="grid gap-4 md:grid-cols-3">
        <div className="rounded-lg border border-slate-800 bg-slate-950/50 p-3.5">
          <p className="text-[11px] font-semibold uppercase tracking-wider text-emerald-300">
            Detected Sections ({report.detectedSections?.length ?? 0})
          </p>
          <div className="mt-2.5 flex flex-wrap gap-1.5">
            {report.detectedSections?.length ? (
              report.detectedSections.map((sec) => (
                <span
                  key={sec}
                  className="rounded border border-emerald-500/30 bg-emerald-500/10 px-2 py-0.5 text-[11px] text-emerald-200"
                >
                  {sec}
                </span>
              ))
            ) : (
              <span className="text-xs text-slate-500">None detected</span>
            )}
          </div>
        </div>

        <div className="rounded-lg border border-slate-800 bg-slate-950/50 p-3.5">
          <p className="text-[11px] font-semibold uppercase tracking-wider text-rose-300">
            Missing Required ({report.missingRequiredSections?.length ?? 0})
          </p>
          <div className="mt-2.5 flex flex-wrap gap-1.5">
            {report.missingRequiredSections?.length ? (
              report.missingRequiredSections.map((sec) => (
                <span
                  key={sec}
                  className="rounded border border-rose-500/30 bg-rose-500/10 px-2 py-0.5 text-[11px] text-rose-200"
                >
                  {sec}
                </span>
              ))
            ) : (
              <span className="text-xs text-slate-400">All required sections present</span>
            )}
          </div>
        </div>

        <div className="rounded-lg border border-slate-800 bg-slate-950/50 p-3.5">
          <p className="text-[11px] font-semibold uppercase tracking-wider text-slate-400">
            Optional Not Found (No Penalty)
          </p>
          <div className="mt-2.5 flex flex-wrap gap-1.5">
            {report.missingOptionalSections?.length ? (
              report.missingOptionalSections.map((sec) => (
                <span
                  key={sec}
                  className="rounded border border-slate-700 bg-slate-900 px-2 py-0.5 text-[11px] text-slate-400"
                >
                  {sec}
                </span>
              ))
            ) : (
              <span className="text-xs text-slate-400">All optional sections present</span>
            )}
          </div>
        </div>
      </div>

      {/* Deductions & Recommendations */}
      <div className="grid gap-4 md:grid-cols-2">
        <div className="rounded-lg border border-slate-800 bg-slate-950/50 p-4">
          <h3 className="text-xs font-semibold uppercase tracking-wider text-slate-300">
            Score Deductions ({report.deductions?.length ?? 0})
          </h3>
          {report.deductions?.length ? (
            <ul className="mt-2.5 space-y-2 text-xs">
              {report.deductions.map((item, idx) => (
                <li
                  key={idx}
                  className="flex items-start justify-between gap-3 rounded border border-slate-800/80 bg-slate-900/60 px-3 py-2"
                >
                  <span className="text-slate-300">{item.reason}</span>
                  <span className="shrink-0 font-mono font-semibold text-rose-300">
                    -{item.pointsDeducted}
                  </span>
                </li>
              ))}
            </ul>
          ) : (
            <p className="mt-2 text-xs text-emerald-300">
              No deductions recorded for the selected profile.
            </p>
          )}
        </div>

        <div className="rounded-lg border border-slate-800 bg-slate-950/50 p-4">
          <h3 className="text-xs font-semibold uppercase tracking-wider text-slate-300">
            Structural Recommendations
          </h3>
          {report.recommendations?.length ? (
            <ul className="mt-2.5 list-disc space-y-1.5 pl-4 text-xs text-slate-300">
              {report.recommendations.map((rec, idx) => (
                <li key={idx}>{rec}</li>
              ))}
            </ul>
          ) : (
            <p className="mt-2 text-xs text-slate-400">
              Structure is clean and parser-friendly. Ready for downstream review in Phases 3–4.
            </p>
          )}
        </div>
      </div>

      {/* Discovered Links (PDF annotations, DOCX hyperlinks & plain-text URLs) */}
      <div className="rounded-lg border border-slate-800 bg-slate-950/50 p-4">
        <div className="flex items-center justify-between gap-2">
          <h3 className="text-xs font-semibold uppercase tracking-wider text-slate-300">
            Discovered Links ({displayLinks.length})
          </h3>
          {displayLinks.some((item) => item.source === 'PDF_ANNOTATION' || item.source === 'DOCX_HYPERLINK') && (
            <span className="text-[11px] text-slate-400">
              Includes embedded document hyperlinks
            </span>
          )}
        </div>
        {displayLinks.length > 0 ? (
          <ul className="mt-2.5 flex flex-wrap gap-2">
            {displayLinks.map((item) => (
              <li
                key={item.url}
                className="flex max-w-full items-center gap-1.5 rounded-md border border-slate-800 bg-slate-900/80 px-2.5 py-1 text-[11px]"
              >
                {item.label && (
                  <span className="shrink-0 font-medium text-indigo-300">{item.label}</span>
                )}
                {item.label && <span className="text-slate-600">·</span>}
                {isSafeHttpUrl(item.url) ? (
                  <a
                    href={item.url}
                    target="_blank"
                    rel="noopener noreferrer"
                    title={item.url}
                    className="truncate text-slate-200 underline decoration-slate-600 underline-offset-2 hover:text-white hover:decoration-indigo-400"
                  >
                    {formatShortUrl(item.url)}
                  </a>
                ) : (
                  <span className="truncate text-slate-300">{item.url}</span>
                )}
                {item.pageNumber ? (
                  <span className="shrink-0 rounded bg-slate-800 px-1 py-0.5 font-mono text-[10px] text-slate-400">
                    p.{item.pageNumber}
                  </span>
                ) : null}
              </li>
            ))}
          </ul>
        ) : (
          <p className="mt-2 text-xs text-slate-500">
            No embedded hyperlinks or plain-text URLs detected.
          </p>
        )}
      </div>

      {/* Content Hash + Analyze CTA Footer */}
      <div className="flex flex-wrap items-center justify-between gap-3 border-t border-slate-800 pt-3 text-[11px] text-slate-500">
        <div className="flex flex-wrap items-center gap-3 truncate">
          <span className="font-mono">
            SHA-256: {resume.contentHash?.slice(0, 16)}…
          </span>
        </div>
        <Link
          to={`/analyze?resumeId=${encodeURIComponent(resume.id)}`}
          className="rounded-lg bg-indigo-600/90 px-3 py-1.5 text-xs font-medium text-white transition hover:bg-indigo-500"
        >
          Analyze with ATS Gatekeeper →
        </Link>
      </div>
    </section>
  );
}

function buildDisplayLinks(report) {
  if (Array.isArray(report?.extractedLinks) && report.extractedLinks.length > 0) {
    return report.extractedLinks.filter((link) => link && typeof link.url === 'string' && link.url.trim());
  }
  if (Array.isArray(report?.detectedLinks) && report.detectedLinks.length > 0) {
    return report.detectedLinks
      .filter((url) => typeof url === 'string' && url.trim())
      .map((url) => ({ url, label: null, source: null, pageNumber: null }));
  }
  return [];
}

function isSafeHttpUrl(url) {
  return typeof url === 'string' && /^https?:\/\//i.test(url.trim());
}

function formatShortUrl(url) {
  return url.replace(/^https?:\/\/(?:www\.)?/i, '');
}

function MetricTile({ label, value, positive, neutralIfFalse = false }) {
  let valueColor = 'text-slate-100';
  if (positive === true) {
    valueColor = 'text-emerald-300';
  } else if (positive === false && !neutralIfFalse) {
    valueColor = 'text-amber-300';
  } else if (positive === false && neutralIfFalse) {
    valueColor = 'text-slate-400';
  }

  return (
    <div className="rounded-lg border border-slate-800 bg-slate-950/60 px-3 py-2.5">
      <p className="text-[10px] uppercase tracking-wider text-slate-500">{label}</p>
      <p className={`mt-1 truncate text-xs font-semibold ${valueColor}`}>{value}</p>
    </div>
  );
}
