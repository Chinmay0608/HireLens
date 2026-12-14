import { useEffect, useRef, useState } from 'react';
import { buildAnalysisStreamUrl, getAnalysisStatus } from '../api/analysisApi.js';
import { getAccessToken, notifyUnauthorized } from '../../../services/tokenStorage.js';

const TERMINAL_STATUSES = new Set(['COMPLETED', 'PROVISIONAL', 'FAILED']);
const MAX_SSE_RECONNECTS = 2;
const POLL_INTERVAL_MS = 2000;

/**
 * Tracks a running multi-agent analysis using authenticated fetch-based SSE
 * (sending Authorization Bearer + Last-Event-ID headers without leaking tokens in URLs)
 * and automatic polling fallback to /api/v1/analyses/{id}/status.
 */
export function useAnalysisProgress(analysisId, isActive, { onTerminal } = {}) {
  const [statusSnapshot, setStatusSnapshot] = useState(null);
  const [transportMode, setTransportMode] = useState('IDLE'); // IDLE | SSE | RECONNECTING | POLLING
  const [recentEvents, setRecentEvents] = useState([]);

  const lastEventIdRef = useRef(null);
  const reconnectCountRef = useRef(0);
  const onTerminalRef = useRef(onTerminal);
  onTerminalRef.current = onTerminal;

  useEffect(() => {
    if (!analysisId || !isActive) {
      setTransportMode('IDLE');
      return undefined;
    }

    let cancelled = false;
    let streamController = null;
    let pollTimer = null;
    let reconnectTimer = null;

    lastEventIdRef.current = null;
    reconnectCountRef.current = 0;
    setRecentEvents([]);

    async function fetchStatusOnce() {
      try {
        const snapshot = await getAnalysisStatus(analysisId);
        if (cancelled) return;
        setStatusSnapshot(snapshot);
        if (snapshot?.lastEventSequence) {
          lastEventIdRef.current = `${analysisId}:${snapshot.lastEventSequence}`;
        }
        if (snapshot?.terminal || TERMINAL_STATUSES.has(snapshot?.analysisStatus)) {
          cancelled = true;
          cleanup();
          onTerminalRef.current?.(snapshot);
        }
      } catch {
        // Transient network error — keep polling loop alive
      }
    }

    function startPollingFallback() {
      if (cancelled) return;
      if (streamController) {
        streamController.abort();
        streamController = null;
      }
      setTransportMode('POLLING');
      fetchStatusOnce();
      if (!pollTimer) {
        pollTimer = setInterval(fetchStatusOnce, POLL_INTERVAL_MS);
      }
    }

    function handleIncomingEvent({ data: rawData, lastEventId }) {
      if (cancelled || !rawData) return;
      try {
        const data = JSON.parse(rawData);
        if (lastEventId || data.eventId) {
          lastEventIdRef.current = lastEventId || data.eventId;
        }
        setRecentEvents((prev) => [...prev.slice(-14), data]);

        if (data.agentType && data.agentStatus) {
          setStatusSnapshot((prev) => {
            const prevExecs = prev?.agentExecutions ?? {};
            const existing = prevExecs[data.agentType] ?? { agentType: data.agentType };
            return {
              ...(prev ?? { id: analysisId }),
              analysisStatus: data.analysisStatus ?? prev?.analysisStatus ?? 'PROCESSING',
              lastEventSequence: data.sequence ?? prev?.lastEventSequence ?? 0,
              agentExecutions: {
                ...prevExecs,
                [data.agentType]: {
                  ...existing,
                  status: data.agentStatus,
                  score: data.score ?? existing.score ?? null,
                },
              },
            };
          });
        } else if (data.analysisStatus) {
          setStatusSnapshot((prev) => ({
            ...(prev ?? { id: analysisId }),
            analysisStatus: data.analysisStatus,
            lastEventSequence: data.sequence ?? prev?.lastEventSequence ?? 0,
          }));
        }

        if (TERMINAL_STATUSES.has(data.analysisStatus)) {
          cancelled = true;
          cleanup();
          onTerminalRef.current?.(data);
        }
      } catch {
        // Ignore non-JSON heartbeat payloads
      }
    }

    function scheduleReconnectOrFallback() {
      if (cancelled) return;
      if (reconnectCountRef.current < MAX_SSE_RECONNECTS) {
        reconnectCountRef.current += 1;
        setTransportMode('RECONNECTING');
        reconnectTimer = setTimeout(connectSse, 1000 * reconnectCountRef.current);
      } else {
        startPollingFallback();
      }
    }

    async function connectSse() {
      if (cancelled) return;
      if (typeof fetch !== 'function' || typeof ReadableStream === 'undefined') {
        startPollingFallback();
        return;
      }

      const url = buildAnalysisStreamUrl(analysisId, lastEventIdRef.current);
      setTransportMode(reconnectCountRef.current > 0 ? 'RECONNECTING' : 'SSE');

      streamController = new AbortController();
      const token = getAccessToken();
      const headers = {
        Accept: 'text/event-stream',
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
        ...(lastEventIdRef.current ? { 'Last-Event-ID': lastEventIdRef.current } : {}),
      };

      try {
        const response = await fetch(url, {
          method: 'GET',
          headers,
          signal: streamController.signal,
        });

        if (cancelled) return;

        if (response.status === 401) {
          notifyUnauthorized();
          cleanup();
          return;
        }

        if (!response.ok || !response.body || typeof response.body.getReader !== 'function') {
          scheduleReconnectOrFallback();
          return;
        }

        setTransportMode('SSE');
        reconnectCountRef.current = 0;

        const reader = response.body.getReader();
        const decoder = new TextDecoder('utf-8');
        let buffer = '';
        let currentEventId = null;
        let currentDataLines = [];

        const flushFrame = () => {
          if (currentDataLines.length > 0) {
            handleIncomingEvent({
              data: currentDataLines.join('\n'),
              lastEventId: currentEventId,
            });
          }
          currentEventId = null;
          currentDataLines = [];
        };

        while (!cancelled) {
          const { value, done } = await reader.read();
          if (done) break;
          buffer += decoder.decode(value, { stream: true });
          const lines = buffer.split(/\r?\n/);
          buffer = lines.pop() ?? '';

          for (const line of lines) {
            if (line === '') {
              flushFrame();
            } else if (line.startsWith(':')) {
              // SSE comment / heartbeat
            } else if (line.startsWith('id:')) {
              currentEventId = line.slice(3).trim();
            } else if (line.startsWith('data:')) {
              currentDataLines.push(line.slice(5).trimStart());
            }
          }
        }

        flushFrame();
        if (!cancelled) {
          scheduleReconnectOrFallback();
        }
      } catch (err) {
        if (cancelled || err?.name === 'AbortError') return;
        scheduleReconnectOrFallback();
      }
    }

    function cleanup() {
      if (streamController) {
        streamController.abort();
        streamController = null;
      }
      if (pollTimer) {
        clearInterval(pollTimer);
        pollTimer = null;
      }
      if (reconnectTimer) {
        clearTimeout(reconnectTimer);
        reconnectTimer = null;
      }
    }

    // Initial snapshot hydrate + live authenticated SSE subscription
    fetchStatusOnce();
    connectSse();

    return () => {
      cancelled = true;
      cleanup();
    };
  }, [analysisId, isActive]);

  return { statusSnapshot, transportMode, recentEvents };
}
