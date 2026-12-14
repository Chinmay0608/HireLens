import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter } from 'react-router-dom';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AutopilotCommandPage } from './AutopilotCommandPage.jsx';
import * as autopilotApi from './api/applyAutopilotApi.js';
import * as resumeApi from '../upload/api/resumeApi.js';
import * as phase9Api from './api/applyPhase9Api.js';

vi.mock('./api/applyAutopilotApi.js', () => ({
  startAutopilot: vi.fn(),
  getActiveAutopilot: vi.fn(),
  pauseAutopilot: vi.fn(),
  resumeAutopilot: vi.fn(),
  stopAutopilot: vi.fn(),
  submitAutopilotAnswers: vi.fn(),
  updateAutopilotItemStatus: vi.fn(),
}));

vi.mock('../upload/api/resumeApi.js', () => ({
  listResumes: vi.fn(),
}));

vi.mock('./api/applyPhase9Api.js', async () => {
  const actual = await vi.importActual('./api/applyPhase9Api.js');
  return {
    ...actual,
    listApplyNotifications: vi.fn(),
    markApplyNotificationRead: vi.fn(),
    markAllApplyNotificationsRead: vi.fn(),
  };
});

function renderAutopilot() {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={['/apply']}>
        <AutopilotCommandPage />
      </MemoryRouter>
    </QueryClientProvider>
  );
}

describe('AutopilotCommandPage — Single-Command Autonomous Job-Hunting Pilot', () => {
  const originalFetch = globalThis.fetch;

  beforeEach(() => {
    vi.clearAllMocks();
    globalThis.fetch = vi.fn().mockResolvedValue({ ok: false, status: 503 });
    resumeApi.listResumes.mockResolvedValue({
      items: [{ id: 'res-1', originalFileName: 'java_resume_2027.pdf' }],
      totalCount: 1,
    });
    phase9Api.listApplyNotifications.mockResolvedValue({
      items: [],
      unreadCount: 0,
      totalCount: 0,
      page: 0,
      size: 20,
      hasMore: false,
    });
  });

  afterEach(() => {
    globalThis.fetch = originalFetch;
  });

  it('starts a single-command Autopilot session and displays daily progress pills and live queue', async () => {
    autopilotApi.getActiveAutopilot.mockResolvedValue({
      hasActiveSession: false,
      session: null,
    });
    autopilotApi.startAutopilot.mockResolvedValue({
      id: 'sess-1',
      commandPrompt: 'Start job hunting for Java / Spring Boot 10+ LPA roles',
      resumeId: 'res-1',
      dailyTarget: 50,
      includeUndisclosed: true,
      status: 'RUNNING',
      stats: {
        scannedCount: 25,
        matchedCount: 1,
        inProgressCount: 0,
        readyToSubmitCount: 0,
        submittedCount: 0,
        skippedCount: 0,
      },
      activeQueue: [
        {
          jobId: 'job-1',
          company: 'Databricks India',
          title: 'Software Engineer (Java Backend)',
          applyUrl: 'https://boards.greenhouse.io/databricks/jobs/1',
          fitScore: 93,
          salaryClassification: 'VERIFIED_AT_OR_ABOVE_MINIMUM',
          parsedMinInrLpa: 18,
          parsedMaxInrLpa: 22,
          itemStatus: 'QUEUED',
          pendingQuestions: [],
        },
      ],
      activityFeed: [
        {
          timestamp: '2026-12-08T11:00:00Z',
          level: 'INFO',
          message: 'Autopilot started: queued 1 matching role(s) toward your 50/day target.',
          jobId: null,
        },
      ],
    });

    renderAutopilot();

    expect(await screen.findByText('HireLens Apply Autopilot')).toBeInTheDocument();
    await screen.findByText('java_resume_2027.pdf');
    fireEvent.click(screen.getByRole('button', { name: 'Start Autopilot' }));

    await waitFor(() =>
      expect(autopilotApi.startAutopilot).toHaveBeenCalledWith(
        expect.objectContaining({
          command: 'Start job hunting for Java / Spring Boot 10+ LPA roles',
          dailyTarget: 50,
          resumeId: 'res-1',
        })
      )
    );

    expect(await screen.findByText('Databricks India')).toBeInTheDocument();
    expect(screen.getByText(/0 \/ 50 Daily Target/i)).toBeInTheDocument();
  });

  it('renders inline unknown question prompt when NEEDS_USER_INPUT and saves answer to memory', async () => {
    const pausedSession = {
      id: 'sess-2',
      commandPrompt: 'Start job hunting for Java roles',
      dailyTarget: 50,
      status: 'PAUSED_FOR_INPUT',
      stats: {
        scannedCount: 10,
        matchedCount: 1,
        inProgressCount: 1,
        readyToSubmitCount: 0,
        submittedCount: 0,
        skippedCount: 0,
      },
      activeQueue: [
        {
          jobId: 'job-2',
          company: 'Stripe India',
          title: 'Software Engineer, New Grad',
          applyUrl: 'https://boards.greenhouse.io/stripe/jobs/2',
          fitScore: 90,
          salaryClassification: 'VERIFIED_AT_OR_ABOVE_MINIMUM',
          itemStatus: 'NEEDS_USER_INPUT',
          pendingQuestions: [
            {
              questionId: 'notice_period',
              fieldKey: 'notice_period',
              label: 'What is your earliest joining date?',
              inputType: 'TEXT',
              options: [],
              sensitivityLevel: 'SENSITIVE',
              suggestedAnswer: null,
              required: true,
            },
          ],
          statusMessage: 'Autofilled 9/10 fields — waiting on 1 answer.',
        },
      ],
      activityFeed: [],
    };

    const readySession = {
      ...pausedSession,
      status: 'RUNNING',
      stats: { ...pausedSession.stats, inProgressCount: 0, readyToSubmitCount: 1 },
      activeQueue: [
        {
          ...pausedSession.activeQueue[0],
          itemStatus: 'READY_FOR_USER_SUBMIT',
          pendingQuestions: [],
          statusMessage: 'All fields filled — review in browser and click Submit!',
        },
      ],
    };

    autopilotApi.getActiveAutopilot.mockResolvedValue({
      hasActiveSession: true,
      session: pausedSession,
    });
    autopilotApi.submitAutopilotAnswers.mockResolvedValue(readySession);
    autopilotApi.updateAutopilotItemStatus.mockResolvedValue({
      ...readySession,
      status: 'COMPLETED',
      stats: { ...readySession.stats, readyToSubmitCount: 0, submittedCount: 1 },
      activeQueue: [{ ...readySession.activeQueue[0], itemStatus: 'SUBMITTED' }],
    });

    renderAutopilot();

    expect(await screen.findByText(/Autopilot Paused — Need Your Answer/i)).toBeInTheDocument();
    fireEvent.change(screen.getByLabelText(/What is your earliest joining date\?/i), {
      target: { value: 'June 2027' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Save to Memory & Continue' }));

    await waitFor(() =>
      expect(autopilotApi.submitAutopilotAnswers).toHaveBeenCalledWith('sess-2', {
        jobId: 'job-2',
        answers: [
          {
            questionId: 'notice_period',
            fieldKey: 'notice_period',
            label: 'What is your earliest joining date?',
            answerValue: 'June 2027',
            saveToMemory: true,
          },
        ],
      })
    );

    // Ready-for-user-submit bar appears -> click Mark Submitted & Next Job
    expect(await screen.findByText(/Ready in Browser — Review & Click Submit/i)).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Mark Submitted & Next Job' }));

    await waitFor(() =>
      expect(autopilotApi.updateAutopilotItemStatus).toHaveBeenCalledWith(
        'sess-2',
        'job-2',
        expect.objectContaining({ status: 'SUBMITTED' })
      )
    );
  });
});
