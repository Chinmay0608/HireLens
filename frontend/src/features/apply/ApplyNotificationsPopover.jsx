import { useCallback, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  listApplyNotifications,
  markAllApplyNotificationsRead,
  markApplyNotificationRead,
} from './api/applyPhase9Api.js';
import { useApplyEvents } from './hooks/useApplyEvents.js';

export function ApplyNotificationsPopover({ enableLiveStream = true }) {
  const queryClient = useQueryClient();
  const [open, setOpen] = useState(false);

  const notificationsQuery = useQuery({
    queryKey: ['apply-notifications'],
    queryFn: () => listApplyNotifications({ page: 0, size: 20 }),
  });

  const handleLiveEvent = useCallback(
    (ev) => {
      queryClient.invalidateQueries({ queryKey: ['apply-notifications'] });
      if (
        ev?.eventType === 'DISCOVERY_BATCH_INGESTED' ||
        ev?.eventType === 'EVALUATIONS_UPDATED'
      ) {
        queryClient.invalidateQueries({ queryKey: ['apply-jobs'] });
        queryClient.invalidateQueries({ queryKey: ['apply-discovery-runs'] });
      }
      if (ev?.eventType === 'DRAFT_STATUS_CHANGED') {
        queryClient.invalidateQueries({ queryKey: ['apply-drafts'] });
        queryClient.invalidateQueries({ queryKey: ['apply-tracker'] });
      }
    },
    [queryClient]
  );

  const handlePollRefresh = useCallback(
    (data) => {
      if (data) {
        queryClient.setQueryData(['apply-notifications'], data);
      }
    },
    [queryClient]
  );

  const { transportMode } = useApplyEvents({
    enabled: enableLiveStream,
    onEvent: handleLiveEvent,
    onPollRefresh: handlePollRefresh,
  });

  const markReadMutation = useMutation({
    mutationFn: (id) => markApplyNotificationRead(id),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['apply-notifications'] });
    },
  });

  const markAllReadMutation = useMutation({
    mutationFn: () => markAllApplyNotificationsRead(),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['apply-notifications'] });
    },
  });

  const items = notificationsQuery.data?.items ?? [];
  const unreadCount = notificationsQuery.data?.unreadCount ?? 0;

  return (
    <div className="relative">
      <button
        type="button"
        aria-label="Apply Notifications"
        aria-expanded={open}
        onClick={() => setOpen((prev) => !prev)}
        className="inline-flex items-center gap-1.5 rounded-lg border border-slate-700 bg-slate-950/90 px-3 py-1.5 text-xs font-medium text-slate-200 transition hover:border-slate-500 hover:bg-slate-800"
      >
        <span
          title={`Live stream mode: ${transportMode}`}
          className={`h-2 w-2 rounded-full ${
            transportMode === 'SSE'
              ? 'bg-emerald-400'
              : transportMode === 'POLLING'
                ? 'bg-sky-400'
                : 'bg-slate-500'
          }`}
        />
        <span>Notifications</span>
        {unreadCount > 0 && (
          <span
            aria-label={`${unreadCount} unread notifications`}
            className="rounded-full bg-indigo-600 px-1.5 py-0.5 text-[10px] font-bold text-white"
          >
            {unreadCount}
          </span>
        )}
      </button>

      {open && (
        <div
          role="dialog"
          aria-label="Apply Notifications Panel"
          className="absolute right-0 z-30 mt-2 w-96 max-w-[calc(100vw-2rem)] rounded-2xl border border-slate-700 bg-slate-950 p-4 shadow-2xl space-y-3"
        >
          <div className="flex items-center justify-between gap-2 border-b border-slate-800 pb-2.5">
            <div>
              <h3 className="text-xs font-semibold uppercase tracking-wider text-white">
                Apply Digest Notifications
              </h3>
              <p className="text-[10px] text-slate-400">
                Live channel: <span className="font-mono text-slate-300">{transportMode}</span>
              </p>
            </div>
            {unreadCount > 0 && (
              <button
                type="button"
                disabled={markAllReadMutation.isPending}
                onClick={() => markAllReadMutation.mutate()}
                className="text-[11px] font-medium text-indigo-300 hover:text-indigo-200 disabled:opacity-50"
              >
                Mark All Read
              </button>
            )}
          </div>

          {notificationsQuery.isLoading ? (
            <p className="text-xs text-slate-400">Loading notifications…</p>
          ) : items.length === 0 ? (
            <p className="py-4 text-center text-xs text-slate-400">
              No digest alerts yet. New qualifying discovery batches will appear here.
            </p>
          ) : (
            <ul className="max-h-80 space-y-2.5 overflow-y-auto pr-1">
              {items.map((item) => (
                <li
                  key={item.id}
                  className={`rounded-xl border p-3 space-y-2 ${
                    item.read
                      ? 'border-slate-800 bg-slate-900/50 text-slate-400'
                      : 'border-indigo-500/40 bg-indigo-950/25 text-slate-100'
                  }`}
                >
                  <div className="flex items-start justify-between gap-2">
                    <div>
                      <p className="text-xs font-semibold text-white">{item.title}</p>
                      <p className="text-[10px] text-slate-400">Digest Date: {item.digestDate}</p>
                    </div>
                    {!item.read && (
                      <button
                        type="button"
                        disabled={markReadMutation.isPending}
                        onClick={() => markReadMutation.mutate(item.id)}
                        className="shrink-0 rounded border border-slate-700 bg-slate-900 px-2 py-0.5 text-[10px] font-medium text-indigo-300 hover:border-indigo-400"
                      >
                        Mark Read
                      </button>
                    )}
                  </div>

                  {/* Explicitly separated compensation verification counts */}
                  <div className="flex flex-wrap gap-1.5 text-[10px] font-semibold">
                    <span className="rounded-full border border-emerald-500/40 bg-emerald-950/50 px-2 py-0.5 text-emerald-200">
                      Verified ≥ ₹10 LPA: {item.verifiedAtOrAboveMinCount}
                    </span>
                    <span className="rounded-full border border-sky-500/40 bg-sky-950/50 px-2 py-0.5 text-sky-200">
                      Range Overlaps: {item.rangeOverlapsMinCount}
                    </span>
                    <span className="rounded-full border border-amber-500/40 bg-amber-950/50 px-2 py-0.5 text-amber-200">
                      Undisclosed Review: {item.undisclosedManualReviewCount}
                    </span>
                  </div>

                  {Array.isArray(item.topHighlights) && item.topHighlights.length > 0 && (
                    <ul className="space-y-0.5 border-t border-slate-800/80 pt-1.5 text-[11px] text-slate-300">
                      {item.topHighlights.slice(0, 3).map((hl) => (
                        <li key={hl.jobId} className="truncate">
                          <span className="font-medium text-white">{hl.company}</span> — {hl.title}{' '}
                          <span className="text-indigo-300">({hl.fitScore}%)</span>
                        </li>
                      ))}
                    </ul>
                  )}
                </li>
              ))}
            </ul>
          )}
        </div>
      )}
    </div>
  );
}
