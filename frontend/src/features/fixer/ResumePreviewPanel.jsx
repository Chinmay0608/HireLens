import { useState } from 'react';

export function ResumePreviewPanel({
  preview,
  isLoading,
  error,
  exportMode = 'PRESERVE_ORIGINAL_DESIGN',
  onExportModeChange,
  onExportPdf,
  onExportDocx,
  onDownloadOriginal,
  onPatchLatex,
  exportingFormat,
  exportError,
}) {
  const [viewMode, setViewMode] = useState('formatted');
  const [showLatexTool, setShowLatexTool] = useState(false);
  const [latexInput, setLatexInput] = useState('');
  const [latexResult, setLatexResult] = useState(null);
  const [latexError, setLatexError] = useState(null);
  const [latexPatching, setLatexPatching] = useState(false);

  if (isLoading) {
    return (
      <div className="rounded-xl border border-slate-800 bg-slate-900/70 p-6 text-sm text-slate-400">
        Validating layout preservation and assembling live resume preview...
      </div>
    );
  }

  if (error) {
    return (
      <div role="alert" className="rounded-xl border border-rose-500/40 bg-rose-500/10 p-4 text-xs text-rose-200">
        Could not load resume preview: {error.message}
      </div>
    );
  }

  if (!preview) {
    return null;
  }

  const report = preview.preservationReport;
  const isPreserveMode = exportMode === 'PRESERVE_ORIGINAL_DESIGN';
  const manualReviewChecks = (report?.suggestionChecks ?? []).filter(
    (c) => c.status === 'MANUAL_REVIEW_REQUIRED'
  );
  const pdfDisabled =
    Boolean(exportingFormat) ||
    (isPreserveMode && report && !report.canExportPdfPreserved);
  const docxDisabled =
    Boolean(exportingFormat) ||
    (isPreserveMode && report && !report.canExportDocxPreserved);

  async function handlePatchLatex() {
    if (!onPatchLatex || !latexInput.trim()) return;
    setLatexError(null);
    setLatexPatching(true);
    try {
      const result = await onPatchLatex(latexInput);
      setLatexResult(result);
    } catch (err) {
      setLatexError(err?.message || 'Failed to patch LaTeX source.');
    } finally {
      setLatexPatching(false);
    }
  }

  function handleDownloadPatchedTex() {
    if (!latexResult?.patchedLatexSource) return;
    const blob = new Blob([latexResult.patchedLatexSource], { type: 'text/plain;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `${(preview.originalFileName || 'resume').replace(/\.(pdf|docx)$/i, '')}_patched.tex`;
    document.body.appendChild(a);
    a.click();
    a.remove();
    URL.revokeObjectURL(url);
  }

  return (
    <section className="space-y-4 rounded-xl border border-slate-800 bg-slate-900/70 p-6">
      {/* Header & Export Actions */}
      <div className="flex flex-wrap items-start justify-between gap-4 border-b border-slate-800 pb-4">
        <div>
          <div className="flex flex-wrap items-center gap-2">
            <h2 className="text-base font-semibold text-white">Approved Resume Preview</h2>
            <span className="rounded-full border border-emerald-500/30 bg-emerald-500/10 px-2.5 py-0.5 text-[11px] font-medium text-emerald-300">
              Original Resume Preserved
            </span>
          </div>
          <p className="mt-1 text-xs text-slate-400">
            Showing <strong className="text-slate-200">{preview.appliedSuggestionCount}</strong>{' '}
            applied change{preview.appliedSuggestionCount === 1 ? '' : 's'} ({preview.approvedCount}{' '}
            approved · {preview.pendingCount} pending · {preview.rejectedCount} rejected). Unapproved
            suggestions are strictly excluded from preview and exports.
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            disabled={pdfDisabled}
            onClick={onExportPdf}
            className="rounded-lg bg-indigo-600 px-3.5 py-2 text-xs font-semibold text-white transition hover:bg-indigo-500 disabled:cursor-not-allowed disabled:opacity-45"
          >
            {exportingFormat === 'pdf' ? 'Exporting PDF...' : 'Export PDF'}
          </button>
          <button
            type="button"
            disabled={docxDisabled}
            onClick={onExportDocx}
            className="rounded-lg border border-indigo-500/40 bg-indigo-500/15 px-3.5 py-2 text-xs font-semibold text-indigo-200 transition hover:bg-indigo-500/25 disabled:cursor-not-allowed disabled:opacity-45"
          >
            {exportingFormat === 'docx' ? 'Exporting DOCX...' : 'Export DOCX'}
          </button>
          {report?.originalSourceAvailable && onDownloadOriginal && (
            <button
              type="button"
              disabled={Boolean(exportingFormat)}
              onClick={onDownloadOriginal}
              className="rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-xs font-medium text-slate-300 transition hover:border-slate-500 hover:text-white disabled:opacity-45"
            >
              {exportingFormat === 'original' ? 'Downloading...' : 'Keep Original File'}
            </button>
          )}
        </div>
      </div>

      {/* Export Mode Selector (Mode A default vs Mode B optional) */}
      {onExportModeChange && (
        <div className="grid gap-3 md:grid-cols-2" role="radiogroup" aria-label="Export Mode">
          <button
            type="button"
            role="radio"
            aria-checked={isPreserveMode}
            onClick={() => onExportModeChange('PRESERVE_ORIGINAL_DESIGN')}
            className={`rounded-lg border p-3.5 text-left transition ${
              isPreserveMode
                ? 'border-emerald-500/60 bg-emerald-500/10'
                : 'border-slate-800 bg-slate-950/60 hover:border-slate-700'
            }`}
          >
            <div className="flex items-center justify-between gap-2">
              <span className="text-xs font-semibold text-white">
                Mode A: Preserve Original Design
              </span>
              <span className="rounded bg-emerald-500/20 px-1.5 py-0.5 text-[10px] font-semibold uppercase text-emerald-300">
                Default
              </span>
            </div>
            <p className="mt-1 text-[11px] leading-relaxed text-slate-300">
              Retains your original typography, alignment, right-aligned dates, section rules, page
              count, and clickable hyperlinks. Flags edits that cannot fit safely for manual review
              instead of silently altering layout.
            </p>
          </button>

          <button
            type="button"
            role="radio"
            aria-checked={!isPreserveMode}
            onClick={() => onExportModeChange('ATS_FRIENDLY_TEMPLATE')}
            className={`rounded-lg border p-3.5 text-left transition ${
              !isPreserveMode
                ? 'border-amber-500/60 bg-amber-500/10'
                : 'border-slate-800 bg-slate-950/60 hover:border-slate-700'
            }`}
          >
            <div className="flex items-center justify-between gap-2">
              <span className="text-xs font-semibold text-white">
                Mode B: ATS-Friendly Template
              </span>
              <span className="rounded bg-slate-800 px-1.5 py-0.5 text-[10px] font-semibold uppercase text-slate-300">
                Optional
              </span>
            </div>
            <p className="mt-1 text-[11px] leading-relaxed text-slate-400">
              Rebuilds the resume into a clean single-column standard template (PDF or DOCX).
              Original visual layout, custom fonts, and embedded link annotations will not be
              preserved.
            </p>
          </button>
        </div>
      )}

      {/* Explicit Mode B Warning Banner */}
      {!isPreserveMode && (
        <div
          role="alert"
          className="rounded-lg border border-amber-500/40 bg-amber-500/10 px-4 py-3 text-xs text-amber-100"
        >
          <p className="font-semibold text-amber-200">
            Original Layout Will Not Be Preserved (ATS-Friendly Template Mode)
          </p>
          <p className="mt-1 text-amber-100/90">
            This optional mode regenerates your resume from text into a standard single-column
            layout. Inspect the preview and page-count check below before downloading, or switch
            back to Mode A to preserve your original design.
          </p>
        </div>
      )}

      {/* Pre-Export Layout, Page Count, Overflow & Hyperlink Validation */}
      {report && (
        <div className="space-y-3 rounded-lg border border-slate-800 bg-slate-950/70 p-4 text-xs">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <span className="font-semibold uppercase tracking-wider text-slate-300">
              Pre-Export Layout &amp; Fidelity Check
            </span>
            <span
              className={`rounded px-2 py-0.5 text-[11px] font-semibold ${
                report.status === 'FULL_PRESERVATION'
                  ? 'border border-emerald-500/40 bg-emerald-500/15 text-emerald-200'
                  : report.status === 'MANUAL_REVIEW_REQUIRED'
                  ? 'border border-amber-500/40 bg-amber-500/15 text-amber-200'
                  : 'border border-slate-700 bg-slate-900 text-slate-300'
              }`}
            >
              {report.status.replace(/_/g, ' ')}
            </span>
          </div>

          <div className="grid gap-2 sm:grid-cols-3">
            <div className="rounded border border-slate-800 bg-slate-900/70 px-3 py-2">
              <p className="text-[10px] uppercase tracking-wider text-slate-500">Page Count</p>
              <p
                className={`mt-0.5 font-semibold ${
                  report.pageCountChanged ? 'text-amber-300' : 'text-emerald-300'
                }`}
              >
                {report.originalPageCount} → {report.estimatedOutputPageCount} page
                {report.estimatedOutputPageCount === 1 ? '' : 's'}
                {report.pageCountChanged ? ' (Changed!)' : ' (Unchanged)'}
              </p>
            </div>

            <div className="rounded border border-slate-800 bg-slate-900/70 px-3 py-2">
              <p className="text-[10px] uppercase tracking-wider text-slate-500">Hyperlinks</p>
              <p
                className={`mt-0.5 font-semibold ${
                  report.hyperlinkAudit?.brokenLinkRisk ? 'text-amber-300' : 'text-emerald-300'
                }`}
              >
                {report.hyperlinkAudit
                  ? `${report.hyperlinkAudit.preservedLinkCount} / ${report.hyperlinkAudit.originalLinkCount} preserved`
                  : 'Checked'}
              </p>
            </div>

            <div className="rounded border border-slate-800 bg-slate-900/70 px-3 py-2">
              <p className="text-[10px] uppercase tracking-wider text-slate-500">
                Unapproved Sections
              </p>
              <p className="mt-0.5 font-semibold text-emerald-300">
                {report.unapprovedContentUnchanged ? 'Verified Unchanged' : 'Review Required'}
              </p>
            </div>
          </div>

          {report.layoutWarnings?.length > 0 && (
            <div
              role="alert"
              className="rounded-lg border border-amber-500/35 bg-amber-500/10 p-3 text-xs text-amber-100"
            >
              <p className="font-semibold text-amber-200">Layout &amp; Compatibility Warnings</p>
              <ul className="mt-1.5 list-disc space-y-1 pl-4 text-amber-100/90">
                {report.layoutWarnings.map((warning, i) => (
                  <li key={i}>{warning}</li>
                ))}
              </ul>
            </div>
          )}

          {manualReviewChecks.length > 0 && (
            <div className="space-y-2 rounded-lg border border-amber-500/30 bg-slate-900/80 p-3">
              <p className="font-semibold text-amber-200">
                Edits Flagged for Manual Application ({manualReviewChecks.length})
              </p>
              <p className="text-[11px] text-slate-400">
                To avoid corrupting your original design, copy these approved edits into your
                original LaTeX/DOCX source (or use the optional LaTeX patcher below):
              </p>
              {manualReviewChecks.map((item) => (
                <div
                  key={item.suggestionId}
                  className="rounded border border-slate-800 bg-slate-950 p-2.5 text-[11px]"
                >
                  <p className="font-medium text-amber-300">
                    {item.sectionId} ({item.suggestionId}): {item.reason}
                  </p>
                  {item.originalText && (
                    <p className="mt-1 text-slate-400">
                      <strong className="text-slate-300">Original:</strong> {item.originalText}
                    </p>
                  )}
                  {item.approvedText && (
                    <p className="mt-0.5 text-emerald-300">
                      <strong className="text-emerald-200">Approved:</strong> {item.approvedText}
                    </p>
                  )}
                </div>
              ))}
            </div>
          )}

          {/* Optional LaTeX (.tex) Source Workflow for LaTeX-generated PDFs */}
          {report.sourceDocumentType === 'PDF' && onPatchLatex && (
            <div className="border-t border-slate-800 pt-3">
              <button
                type="button"
                onClick={() => setShowLatexTool((v) => !v)}
                className="text-xs font-medium text-indigo-300 hover:text-indigo-200"
              >
                {showLatexTool
                  ? 'Hide Optional LaTeX (.tex) Source Patcher'
                  : 'Have the original LaTeX (.tex) source? Patch it with 100% layout fidelity →'}
              </button>
              {showLatexTool && (
                <div className="mt-3 space-y-2.5">
                  <textarea
                    rows={6}
                    value={latexInput}
                    onChange={(e) => setLatexInput(e.target.value)}
                    placeholder="Paste your original resume .tex source here. Only approved suggestions will be applied; preamble, fonts, \\href links, and right-aligned dates remain untouched."
                    className="w-full rounded-lg border border-slate-700 bg-slate-950 p-2.5 font-mono text-[11px] text-slate-200 focus:border-indigo-500 focus:outline-none"
                  />
                  <div className="flex flex-wrap items-center gap-2">
                    <button
                      type="button"
                      disabled={latexPatching || !latexInput.trim()}
                      onClick={handlePatchLatex}
                      className="rounded-lg bg-indigo-600 px-3 py-1.5 text-xs font-semibold text-white hover:bg-indigo-500 disabled:opacity-45"
                    >
                      {latexPatching ? 'Patching .tex...' : 'Apply Approved Edits to .tex'}
                    </button>
                    {latexResult && (
                      <button
                        type="button"
                        onClick={handleDownloadPatchedTex}
                        className="rounded-lg border border-emerald-500/40 bg-emerald-500/15 px-3 py-1.5 text-xs font-semibold text-emerald-200 hover:bg-emerald-500/25"
                      >
                        Download Patched .tex ({latexResult.appliedCount} applied)
                      </button>
                    )}
                  </div>
                  {latexError && (
                    <p role="alert" className="text-xs text-rose-300">
                      {latexError}
                    </p>
                  )}
                  {latexResult && (
                    <p className="text-[11px] text-emerald-300">
                      Applied {latexResult.appliedCount} approved edit(s) to LaTeX source (
                      {latexResult.manualReviewCount} flagged for manual review). Compile in
                      Overleaf or pdflatex to keep pixel-exact formatting.
                    </p>
                  )}
                </div>
              )}
            </div>
          )}
        </div>
      )}

      {exportError && (
        <div role="alert" className="rounded-lg border border-rose-500/40 bg-rose-500/10 px-3.5 py-2.5 text-xs text-rose-200">
          {exportError}
        </div>
      )}

      {preview.approvedCount === 0 && (
        <div role="status" className="rounded-lg border border-amber-500/30 bg-amber-500/10 px-3.5 py-2.5 text-xs text-amber-200">
          No suggestions approved yet. In Mode A, exporting returns your untouched original file
          byte-for-byte.
        </div>
      )}

      {/* View Mode Switch */}
      <div className="flex flex-wrap items-center justify-between gap-2">
        <span className="text-xs text-slate-400">
          Revision <strong className="text-slate-200">v{preview.revisionNumber}</strong> · Source:{' '}
          <span className="text-slate-300">{preview.originalFileName}</span>
        </span>
        <div className="flex rounded-lg border border-slate-800 bg-slate-950 p-0.5 text-xs">
          <button
            type="button"
            onClick={() => setViewMode('formatted')}
            className={`rounded-md px-2.5 py-1 font-medium ${
              viewMode === 'formatted' ? 'bg-slate-800 text-white' : 'text-slate-400 hover:text-slate-200'
            }`}
          >
            Structured View
          </button>
          {preview.originalResumeText && (
            <button
              type="button"
              onClick={() => setViewMode('compare')}
              className={`rounded-md px-2.5 py-1 font-medium ${
                viewMode === 'compare' ? 'bg-slate-800 text-white' : 'text-slate-400 hover:text-slate-200'
              }`}
            >
              Before / After
            </button>
          )}
          <button
            type="button"
            onClick={() => setViewMode('plain')}
            className={`rounded-md px-2.5 py-1 font-medium ${
              viewMode === 'plain' ? 'bg-slate-800 text-white' : 'text-slate-400 hover:text-slate-200'
            }`}
          >
            Plain Text
          </button>
        </div>
      </div>

      {/* Document Preview Content */}
      {viewMode === 'compare' && preview.originalResumeText ? (
        <div className="grid gap-4 md:grid-cols-2">
          <div className="rounded-xl border border-slate-800 bg-slate-950 p-4">
            <p className="text-[11px] font-semibold uppercase tracking-wider text-slate-400">
              Before (Immutable Original)
            </p>
            <pre className="mt-2 max-h-[32rem] overflow-auto whitespace-pre-wrap font-mono text-xs leading-relaxed text-slate-300">
              {preview.originalResumeText}
            </pre>
          </div>
          <div className="rounded-xl border border-emerald-500/30 bg-slate-950 p-4">
            <p className="text-[11px] font-semibold uppercase tracking-wider text-emerald-300">
              After (Approved Changes Only)
            </p>
            <pre className="mt-2 max-h-[32rem] overflow-auto whitespace-pre-wrap font-mono text-xs leading-relaxed text-emerald-100">
              {preview.previewText}
            </pre>
          </div>
        </div>
      ) : viewMode === 'formatted' && preview.sections?.length > 0 ? (
        <div className="space-y-5 rounded-xl border border-slate-300/20 bg-white p-6 text-slate-900 shadow-inner">
          {preview.sections.map((section, idx) => (
            <div key={`${section.heading}-${idx}`}>
              {section.heading === 'HEADER' ? (
                <div className="border-b border-slate-200 pb-3">
                  {section.lines.map((line, lIdx) => (
                    <p
                      key={lIdx}
                      className={
                        lIdx === 0
                          ? 'text-xl font-bold tracking-tight text-slate-900'
                          : 'mt-0.5 text-xs text-slate-600'
                      }
                    >
                      {line}
                    </p>
                  ))}
                </div>
              ) : (
                <div>
                  <h3 className="border-b border-slate-300 pb-1 text-xs font-bold uppercase tracking-wider text-slate-800">
                    {section.heading}
                  </h3>
                  <div className="mt-2 space-y-1.5 text-xs leading-relaxed text-slate-800">
                    {section.lines.map((line, lIdx) => {
                      const isBullet = /^[-*•–]\s*/.test(line);
                      return (
                        <p key={lIdx} className={isBullet ? 'pl-4 -indent-3' : ''}>
                          {line}
                        </p>
                      );
                    })}
                  </div>
                </div>
              )}
            </div>
          ))}
        </div>
      ) : (
        <pre className="max-h-[36rem] overflow-auto whitespace-pre-wrap rounded-xl border border-slate-800 bg-slate-950 p-4 font-mono text-xs leading-relaxed text-slate-200">
          {preview.previewText}
        </pre>
      )}
    </section>
  );
}
