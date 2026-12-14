import { useState } from 'react';

export function ExtractedTextPreview({ extractedText, extractedTextPreview }) {
  const [showFull, setShowFull] = useState(false);
  const [copied, setCopied] = useState(false);

  const text = extractedText || '';
  const hasMore = text.length > (extractedTextPreview?.length || 0);
  const displayed = showFull ? text : extractedTextPreview || text;

  async function handleCopy() {
    if (!text || !navigator.clipboard) return;
    try {
      await navigator.clipboard.writeText(text);
      setCopied(true);
      setTimeout(() => setCopied(false), 1800);
    } catch {
      // Clipboard API unavailable in restricted contexts
    }
  }

  return (
    <section className="rounded-xl border border-slate-800 bg-slate-900/70 p-6">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div>
          <h3 className="text-sm font-semibold text-white">Extracted Text Preview</h3>
          <p className="mt-0.5 text-xs text-slate-400">
            Exact plain text extracted by the backend parser ({text.length.toLocaleString()} characters)
          </p>
        </div>

        <div className="flex items-center gap-2">
          {hasMore && (
            <button
              type="button"
              onClick={() => setShowFull((prev) => !prev)}
              className="rounded-md border border-slate-700 bg-slate-950 px-2.5 py-1 text-xs text-slate-200 hover:bg-slate-800"
            >
              {showFull ? 'Show Preview' : 'Expand Full Text'}
            </button>
          )}
          <button
            type="button"
            onClick={handleCopy}
            className="rounded-md border border-slate-700 bg-slate-950 px-2.5 py-1 text-xs text-slate-200 hover:bg-slate-800"
          >
            {copied ? 'Copied' : 'Copy Text'}
          </button>
        </div>
      </div>

      <pre className="mt-4 max-h-96 overflow-auto whitespace-pre-wrap break-words rounded-lg border border-slate-800 bg-slate-950 p-4 font-mono text-xs leading-relaxed text-slate-300">
        {displayed || 'No text available.'}
      </pre>
    </section>
  );
}
