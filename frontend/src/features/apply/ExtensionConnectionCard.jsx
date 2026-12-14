import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  listExtensionTokens,
  mintExtensionToken,
  revokeExtensionToken,
} from './api/applyProfileApi.js';

export function ExtensionConnectionCard() {
  const queryClient = useQueryClient();
  const [label, setLabel] = useState('Chrome Extension');
  const [mintedToken, setMintedToken] = useState(null);
  const [copied, setCopied] = useState(false);
  const [errorMsg, setErrorMsg] = useState(null);

  const sessionsQuery = useQuery({
    queryKey: ['apply-extension-tokens'],
    queryFn: listExtensionTokens,
  });

  const mintMutation = useMutation({
    mutationFn: (sessionLabel) => mintExtensionToken(sessionLabel),
    onSuccess: (data) => {
      setErrorMsg(null);
      setCopied(false);
      setMintedToken(data);
      queryClient.invalidateQueries({ queryKey: ['apply-extension-tokens'] });
    },
    onError: (err) => {
      setErrorMsg(err?.message || 'Could not generate extension token.');
    },
  });

  const revokeMutation = useMutation({
    mutationFn: (jti) => revokeExtensionToken(jti),
    onSuccess: (_, revokedJti) => {
      setErrorMsg(null);
      if (mintedToken?.jti === revokedJti) {
        setMintedToken(null);
      }
      queryClient.invalidateQueries({ queryKey: ['apply-extension-tokens'] });
    },
    onError: (err) => {
      setErrorMsg(err?.message || 'Could not revoke extension token.');
    },
  });

  const sessions = sessionsQuery.data?.items ?? [];
  const activeCount = sessions.filter((s) => s.active).length;

  async function handleCopyToken() {
    if (!mintedToken?.token) return;
    try {
      if (navigator?.clipboard?.writeText) {
        await navigator.clipboard.writeText(mintedToken.token);
      }
      setCopied(true);
    } catch {
      setCopied(false);
    }
  }

  return (
    <section
      aria-label="Browser Extension Connection"
      className="rounded-2xl border border-slate-800 bg-slate-900/60 p-4 space-y-4"
    >
      <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
        <div>
          <div className="flex items-center gap-2">
            <h2 className="text-sm font-semibold text-white">Browser Extension Connection</h2>
            <span className="rounded-full border border-indigo-500/35 bg-indigo-950/50 px-2 py-0.5 text-[10px] font-semibold text-indigo-200">
              {activeCount} active session{activeCount === 1 ? '' : 's'}
            </span>
          </div>
          <p className="mt-1 text-xs text-slate-400">
            Generate a short-lived, revocable JWT scoped strictly to extension autofill endpoints (
            <code className="text-slate-300">apply:extension</code>). It cannot modify your profile,
            delete resumes, or approve submissions.
          </p>
        </div>

        <form
          onSubmit={(e) => {
            e.preventDefault();
            setErrorMsg(null);
            mintMutation.mutate(label.trim() || 'Chrome Extension');
          }}
          className="flex flex-wrap items-center gap-2"
        >
          <input
            type="text"
            aria-label="Extension session label"
            value={label}
            onChange={(e) => setLabel(e.target.value)}
            placeholder="Chrome Extension"
            maxLength={80}
            className="w-44 rounded-lg border border-slate-700 bg-slate-950/90 px-2.5 py-1.5 text-xs text-slate-100 placeholder-slate-500 focus:border-indigo-500 focus:outline-none"
          />
          <button
            type="submit"
            disabled={mintMutation.isPending}
            className="rounded-lg bg-indigo-600 px-3 py-1.5 text-xs font-semibold text-white transition hover:bg-indigo-500 disabled:opacity-50"
          >
            {mintMutation.isPending ? 'Generating…' : 'Generate Extension Token'}
          </button>
        </form>
      </div>

      {errorMsg && (
        <div
          role="alert"
          className="rounded-xl border border-rose-500/35 bg-rose-950/30 px-3.5 py-2 text-xs text-rose-200"
        >
          {errorMsg}
        </div>
      )}

      {mintedToken && (
        <div
          role="status"
          className="rounded-xl border border-emerald-500/35 bg-emerald-950/25 p-3.5 space-y-2"
        >
          <div className="flex flex-wrap items-center justify-between gap-2">
            <p className="text-xs font-semibold text-emerald-200">
              New Extension Access Token (shown once — expires{' '}
              {new Date(mintedToken.expiresAt).toLocaleTimeString()})
            </p>
            <button
              type="button"
              onClick={handleCopyToken}
              className="rounded-lg border border-emerald-500/40 bg-emerald-900/50 px-2.5 py-1 text-xs font-semibold text-emerald-100 hover:bg-emerald-800/60"
            >
              {copied ? 'Copied!' : 'Copy Token'}
            </button>
          </div>
          <input
            type="text"
            readOnly
            aria-label="Generated extension token"
            value={mintedToken.token}
            className="w-full rounded-lg border border-slate-800 bg-slate-950 px-3 py-1.5 font-mono text-[11px] text-emerald-200"
          />
          <p className="text-[11px] text-slate-400">
            Paste this token into the HireLens Apply Chrome Extension Side Panel. It is stored only
            in browser session memory and can be revoked below at any time.
          </p>
        </div>
      )}

      {sessions.length > 0 && (
        <div className="space-y-2">
          <p className="text-[11px] font-semibold uppercase tracking-wider text-slate-400">
            Extension Sessions
          </p>
          <ul className="divide-y divide-slate-800/80 rounded-xl border border-slate-800 bg-slate-950/60">
            {sessions.map((session) => (
              <li
                key={session.jti}
                className="flex flex-wrap items-center justify-between gap-2 px-3.5 py-2.5 text-xs"
              >
                <div className="min-w-0 space-y-0.5">
                  <div className="flex items-center gap-2">
                    <span className="font-medium text-white">{session.label}</span>
                    {session.active ? (
                      <span className="rounded-full border border-emerald-500/35 bg-emerald-950/40 px-2 py-0.5 text-[10px] font-semibold text-emerald-200">
                        Active
                      </span>
                    ) : session.revoked ? (
                      <span className="rounded-full border border-rose-500/35 bg-rose-950/40 px-2 py-0.5 text-[10px] font-semibold text-rose-200">
                        Revoked
                      </span>
                    ) : (
                      <span className="rounded-full border border-slate-700 bg-slate-900 px-2 py-0.5 text-[10px] text-slate-400">
                        Expired
                      </span>
                    )}
                  </div>
                  <p className="font-mono text-[11px] text-slate-400">
                    jti: {session.jti.slice(0, 12)}… · Expires{' '}
                    {new Date(session.expiresAt).toLocaleString()}
                  </p>
                </div>

                {session.active && (
                  <button
                    type="button"
                    disabled={revokeMutation.isPending}
                    onClick={() => revokeMutation.mutate(session.jti)}
                    className="rounded-lg border border-rose-500/40 bg-rose-950/40 px-2.5 py-1 text-xs font-medium text-rose-200 transition hover:bg-rose-900/50 disabled:opacity-50"
                  >
                    Revoke
                  </button>
                )}
              </li>
            ))}
          </ul>
        </div>
      )}
    </section>
  );
}
