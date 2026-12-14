import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { act, fireEvent, render, renderHook, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApplyTrackerPage } from './ApplyTrackerPage.jsx';
import { ApplyErrorBoundaryRoute } from './ApplyErrorBoundaryRoute.jsx';
import { useApplyEvents } from './hooks/useApplyEvents.js';
import * as applyPhase9Api from './api/applyPhase9Api.js';
import * as tokenStorage from '../../services/tokenStorage.js';

vi.mock('./api/applyPhase9Api.js', async () => {
  const actual = await vi.importActual('./api/applyPhase9Api.js');
  return {
    ...actual,
    listApplyNotifications: vi.fn(),
    markApplyNotificationRead: vi.fn(),
    markAllApplyNotificationsRead: vi.fn(),
    listTrackedApplications: vi.fn(),
    updateTrackedApplicationOutcome: vi.fn(),
  };
});

vi.mock('./api/applyJobsApi.js', () => ({
  recomputeApplyEvaluations: vi.fn(),
}));

const SAMPLE_RECEIPT = {
  id: 'rec-901',
  draftId: '6751a0000000000000000901',
  approvalTokenId: 'tok-abc-123',
  approvedVersion: 3,
  approvedContentHash: 'a'.repeat(64),
  canonicalJobFingerprint: 'fp-stripe-901',
  company: 'Stripe India',
  jobTitle: 'Software Engineer (2027 Grad)',
  channel: 'MANUAL_PORTAL_CONFIRMED',
  confirmationUrl: 'https://boards.greenhouse.io/stripe/jobs/901/confirmation',
  confirmationCode: 'STRP-901',
  confirmationTextSnippet: 'Thank you for applying to Stripe India.',
  submittedAt: '2026-12-08T00:10:00Z',
  recordedAt: '2026-12-08T00:10:00Z',
  outcomeStatus: 'SUBMITTED_AWAITING_RESPONSE',
  outcomeUpdatedAt: '2026-12-08T00:10:00Z',
  nextActionDate: null,
  candidateNotes: null,
};

function renderTracker() {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={['/apply/tracker']}>
        <Routes>
          <Route path="/apply/tracker" element={<ApplyTrackerPage />} />
          <Route path="/apply/drafts/:draftId" element={<div>Draft Detail Mock</div>} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>
  );
}

describe('HireLens Apply Phase 9 — Tracker, Notifications & Live SSE Hook', () => {
  const originalFetch = globalThis.fetch;

  beforeEach(() => {
    vi.clearAllMocks();
    // Default fetch stub returns 503 so SSE cleanly falls back during page component tests
    globalThis.fetch = vi.fn().mockResolvedValue({ ok: false, status: 503 });

    applyPhase9Api.listApplyNotifications.mockResolvedValue({
      items: [
        {
          id: 'notif-1',
          dedupKey: 'digest:2026-12-08:abc',
          type: 'DISCOVERY_DIGEST',
          title: '3 new qualifying job matches found',
          summary: 'Verified >= 10 LPA: 2 | Range Overlaps 10 LPA: 0 | Undisclosed (Manual Review): 1',
          batchId: 'batch-9',
          digestDate: '2026-12-08',
          verifiedAtOrAboveMinCount: 2,
          rangeOverlapsMinCount: 0,
          undisclosedManualReviewCount: 1,
          topHighlights: [
            {
              jobId: 'job-1',
              company: 'Stripe India',
              title: 'Software Engineer',
              fitScore: 94,
              salaryClassification: 'VERIFIED_AT_OR_ABOVE_MINIMUM',
            },
          ],
          read: false,
          readAt: null,
          createdAt: '2026-12-08T00:30:00Z',
        },
      ],
      unreadCount: 1,
      totalCount: 1,
      page: 0,
      size: 20,
      hasMore: false,
    });
    applyPhase9Api.markApplyNotificationRead.mockResolvedValue({ id: 'notif-1', read: true });
    applyPhase9Api.markAllApplyNotificationsRead.mockResolvedValue({
      markedReadCount: 1,
      unreadCount: 0,
    });

    applyPhase9Api.listTrackedApplications.mockResolvedValue({
      items: [SAMPLE_RECEIPT],
      funnelCounts: {
        totalApplications: 4,
        submittedCount: 1,
        assessmentCount: 1,
        interviewingCount: 1,
        offerCount: 1,
        rejectedCount: 0,
        withdrawnCount: 0,
      },
      totalCount: 1,
      page: 0,
      size: 20,
      hasMore: false,
    });

    applyPhase9Api.updateTrackedApplicationOutcome.mockResolvedValue({
      ...SAMPLE_RECEIPT,
      outcomeStatus: 'ASSESSMENT_OA',
      nextActionDate: '2026-12-20',
      candidateNotes: 'HackerRank OA scheduled',
    });
  });

  afterEach(() => {
    globalThis.fetch = originalFetch;
  });

  it('renders funnel summary counts, confirmed receipts, and saves outcome stage updates', async () => {
    renderTracker();

    expect(await screen.findByText('Application Outcome Tracker')).toBeInTheDocument();
    expect(await screen.findByText('Stripe India')).toBeInTheDocument();
    expect(screen.getByText('Ref: STRP-901')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /Confirmation Link/i })).toHaveAttribute(
      'href',
      SAMPLE_RECEIPT.confirmationUrl
    );

    // Update outcome stage to ASSESSMENT_OA with date & notes
    fireEvent.change(screen.getByLabelText('Outcome Stage'), {
      target: { value: 'ASSESSMENT_OA' },
    });
    fireEvent.change(screen.getByLabelText('Next Action Date'), {
      target: { value: '2026-12-20' },
    });
    fireEvent.change(screen.getByLabelText('Candidate Notes'), {
      target: { value: 'HackerRank OA scheduled' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Save Outcome' }));

    await waitFor(() =>
      expect(applyPhase9Api.updateTrackedApplicationOutcome).toHaveBeenCalledWith(
        SAMPLE_RECEIPT.draftId,
        {
          outcomeStatus: 'ASSESSMENT_OA',
          nextActionDate: '2026-12-20',
          candidateNotes: 'HackerRank OA scheduled',
        }
      )
    );

    expect(
      await screen.findByText(/Updated outcome for Stripe India .* to ASSESSMENT_OA/i)
    ).toBeInTheDocument();
  });

  it('opens Apply Notifications popover with separated Verified >= 10 LPA and Undisclosed Review badges and marks read', async () => {
    renderTracker();

    const notifButton = await screen.findByRole('button', { name: 'Apply Notifications' });
    expect(await screen.findByLabelText('1 unread notifications')).toBeInTheDocument();

    fireEvent.click(notifButton);
    expect(
      await screen.findByRole('dialog', { name: 'Apply Notifications Panel' })
    ).toBeInTheDocument();

    expect(screen.getByText('3 new qualifying job matches found')).toBeInTheDocument();
    expect(screen.getByText('Verified ≥ ₹10 LPA: 2')).toBeInTheDocument();
    expect(screen.getByText('Undisclosed Review: 1')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Mark Read' }));
    await waitFor(() =>
      expect(applyPhase9Api.markApplyNotificationRead).toHaveBeenCalledWith('notif-1')
    );

    fireEvent.click(screen.getByRole('button', { name: 'Mark All Read' }));
    await waitFor(() => expect(applyPhase9Api.markAllApplyNotificationsRead).toHaveBeenCalled());
  });

  it('useApplyEvents streams authenticated SSE with Authorization header, replays Last-Event-ID, and falls back to polling', async () => {
    const tokenSpy = vi.spyOn(tokenStorage, 'getAccessToken').mockReturnValue('test-user-jwt-token');
    const onEvent = vi.fn();

    const encoder = new TextEncoder();
    const ssePayload =
      'id: owner1:5001\n' +
      'event: DIGEST_READY\n' +
      'data: {"eventId":"owner1:5001","sequence":5001,"eventType":"DIGEST_READY","summary":"1 new match"}\n\n';

    let callCount = 0;
    globalThis.fetch = vi.fn().mockImplementation(async () => {
      callCount += 1;
      if (callCount === 1) {
        let sent = false;
        return {
          ok: true,
          status: 200,
          body: {
            getReader: () => ({
              read: async () => {
                if (!sent) {
                  sent = true;
                  return { done: false, value: encoder.encode(ssePayload) };
                }
                return { done: true, value: undefined };
              },
            }),
          },
        };
      }
      return { ok: false, status: 503 };
    });

    const { result, unmount } = renderHook(() =>
      useApplyEvents({
        enabled: true,
        onEvent,
        reconnectDelayMs: 10,
        pollIntervalMs: 5000,
      })
    );

    await waitFor(() => expect(onEvent).toHaveBeenCalledTimes(1));
    expect(onEvent).toHaveBeenCalledWith(
      expect.objectContaining({
        eventId: 'owner1:5001',
        eventType: 'DIGEST_READY',
      })
    );

    // Verify ZERO tokens in URL query string and Authorization header present
    const [firstUrl, firstInit] = globalThis.fetch.mock.calls[0];
    expect(firstUrl).toContain('/api/v1/apply/events/stream');
    expect(firstUrl).not.toContain('token=');
    expect(firstInit.headers.Authorization).toBe('Bearer test-user-jwt-token');

    // Reconnect attempt carries Last-Event-ID header and eventually falls back to POLLING
    await waitFor(() => expect(result.current.transportMode).toBe('POLLING'), { timeout: 2000 });
    const [, secondInit] = globalThis.fetch.mock.calls[1];
    expect(secondInit.headers['Last-Event-ID']).toBe('owner1:5001');

    act(() => unmount());
    tokenSpy.mockRestore();
  });

  it('ApplyErrorBoundaryRoute catches render crashes and offers Apply workspace recovery actions', () => {
    const errSpy = vi.spyOn(console, 'error').mockImplementation(() => {});
    const suppressReact19DevRethrow = (event) => {
      event.preventDefault();
    };
    window.addEventListener('error', suppressReact19DevRethrow);
    function BrokenApplyChild() {
      throw new Error('Secret internal stack trace');
    }

    try {
      render(
        <MemoryRouter initialEntries={['/apply/tracker']}>
          <Routes>
            <Route element={<ApplyErrorBoundaryRoute />}>
              <Route path="/apply" element={<div>Job Radar Safe Landing</div>} />
              <Route path="/apply/tracker" element={<BrokenApplyChild />} />
            </Route>
          </Routes>
        </MemoryRouter>
      );

      const alert = screen.getByRole('alert');
      expect(alert).toHaveTextContent('Apply Workspace Encountered an Error');
      expect(alert).not.toHaveTextContent('Secret internal stack trace');
      expect(screen.getByRole('button', { name: 'Reload Apply Workspace' })).toBeInTheDocument();

      fireEvent.click(screen.getByRole('button', { name: 'Return to Autopilot' }));
      expect(screen.getByText('Job Radar Safe Landing')).toBeInTheDocument();
    } finally {
      window.removeEventListener('error', suppressReact19DevRethrow);
      errSpy.mockRestore();
    }
  });
});
