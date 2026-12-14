import { useEffect, useRef, useState } from 'react';
import {
  buildApplyEventsStreamUrl,
  listApplyNotifications,
} from '../api/applyPhase9Api.js';
import { getAccessToken, notifyUnauthorized } from '../../../services/tokenStorage.js';

const MAX_SSE_RECONNECTS = 2;
const DEFAULT_POLL_INTERVAL_MS = 15000;

/**
 * Subscribes to authenticated HireLens Apply SSE events using fetch + Authorization Bearer
 * and Last-Event-ID headers (zero tokens in query strings), with automatic polling fallback.
 */
export function useApplyEvents({
  enabled = true,
  onEvent,
  onPollRefresh,
  pollIntervalMs = DEFAULT_POLL_INTERVAL_MS,
  reconnectDelayMs = 1000,
} = {}) {
  const [transportMode, setTransportMode] = useState('IDLE'); // IDLE | SSE | RECONNECTING | POLLING
  const [recentEvents, setRecentEvents] = useState([]);

  const lastEventIdRef = useRef(null);
  const reconnectCountRef = useRef(0);
  const onEventRef = useRef(onEvent);
  const onPollRefreshRef = useRef(onPollRefresh);
  onEventRef.current = onEvent;
  onPollRefreshRef.current = onPollRefresh;

  useEffect(() => {
    if (!enabled) {
      setTransportMode('IDLE');
      return undefined;
    }

    let cancelled = false;
    let streamController = null;
    let pollTimer = null;
    let reconnectTimer = null;

    reconnectCountRef.current = 0;

    async function pollOnce() {
      try {
        const data = await listApplyNotifications({ page: 0, size: 10 });
        if (cancelled) return;
        onPollRefreshRef.current?.(data);
      } catch {
        // Ignore transient polling failures
      }
    }

    function startPollingFallback() {
      if (cancelled) return;
      if (streamController) {
        streamController.abort();
        streamController = null;
      }
      setTransportMode('POLLING');
      pollOnce();
      if (!pollTimer) {
        pollTimer = setInterval(pollOnce, pollIntervalMs);
      }
    }

    function handleIncomingFrame({ data: rawData, lastEventId }) {
      if (cancelled || !rawData) return;
      try {
        const parsed = JSON.parse(rawData);
        if (lastEventId || parsed.eventId) {
          lastEventIdRef.current = lastEventId || parsed.eventId;
        }
        setRecentEvents((prev) => [...prev.slice(-19), parsed]);
        onEventRef.current?.(parsed);
      } catch {
        // Ignore non-JSON heartbeat payloads
      }
    }

    function scheduleReconnectOrFallback() {
      if (cancelled) return;
      if (reconnectCountRef.current < MAX_SSE_RECONNECTS) {
        reconnectCountRef.current += 1;
        setTransportMode('RECONNECTING');
        reconnectTimer = setTimeout(connectSse, reconnectDelayMs * reconnectCountRef.current);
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

      const url = buildApplyEventsStreamUrl();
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
            handleIncomingFrame({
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

    connectSse();

    return () => {
      cancelled = true;
      cleanup();
    };
  }, [enabled, pollIntervalMs, reconnectDelayMs]);

  return {
    transportMode,
    recentEvents,
    lastEventId: lastEventIdRef.current,
  };
}
