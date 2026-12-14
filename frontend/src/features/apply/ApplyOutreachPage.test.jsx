import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter } from 'react-router-dom';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApplyOutreachPage } from './ApplyOutreachPage.jsx';
import * as outreachApi from './api/applyOutreachApi.js';
import * as resumeApi from '../upload/api/resumeApi.js';
import * as phase9Api from './api/applyPhase9Api.js';

vi.mock('./api/applyOutreachApi.js', () => ({
  autoPrepareOutreachBatch: vi.fn(),
  extractOutreachContacts: vi.fn(),
  generateOutreachDraft: vi.fn(),
  listOutreachDrafts: vi.fn(),
  updateOutreachDraft: vi.fn(),
  updateOutreachStatus: vi.fn(),
  deleteOutreachDraft: vi.fn(),
  downloadOutreachResumePdf: vi.fn(),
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

function renderOutreachPage() {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={['/apply/outreach']}>
        <ApplyOutreachPage />
      </MemoryRouter>
    </QueryClientProvider>
  );
}

describe('ApplyOutreachPage — One-Click Auto-Find & Approval Queue', () => {
  const originalFetch = globalThis.fetch;
  const originalOpen = window.open;

  beforeEach(() => {
    vi.clearAllMocks();
    globalThis.fetch = vi.fn().mockResolvedValue({ ok: false, status: 503 });
    window.open = vi.fn();
    resumeApi.listResumes.mockResolvedValue({
      items: [{ id: 'res-1', originalFileName: 'Chinmay_Maheshwari_Resume.pdf' }],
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
    window.open = originalOpen;
  });

  it('auto-discovers contacts and prepares emails in one click, shows approval preview, approves to Gmail, and marks Sent', async () => {
    const autoDraft = {
      id: 'outreach-auto-1',
      outreachType: 'COLD_EMAIL',
      status: 'DRAFT',
      company: 'AiPrise',
      roleTitle: 'Software Engineer I (Bangalore, India)',
      recipientName: 'Chaitanya Sarda & Rushabh Shah',
      recipientEmail: 'founders@aiprise.com',
      contactSource: 'DISCOVERED_ON_SITE',
      resumeId: 'res-1',
      resumeFilename: 'Chinmay_Maheshwari_Resume.pdf',
      subject: 'Software Engineer I Application at AiPrise — Chinmay Maheshwari',
      body: 'Hi Chaitanya and Rushabh, attaching my resume for the Software Engineer I role.',
      groundingHighlights: ['Built 2 Spring Boot microservices over 3 Kafka topics'],
      generationMode: 'DETERMINISTIC_TEMPLATE',
    };

    outreachApi.listOutreachDrafts
      .mockResolvedValueOnce({
        drafts: [],
        stats: { totalCount: 0, draftCount: 0, openedCount: 0, sentCount: 0, repliedCount: 0 },
      })
      .mockResolvedValue({
        drafts: [autoDraft],
        stats: { totalCount: 1, draftCount: 1, openedCount: 0, sentCount: 0, repliedCount: 0 },
      });

    outreachApi.autoPrepareOutreachBatch.mockResolvedValue({
      scannedJobsCount: 1,
      createdCount: 1,
      skippedExistingCount: 0,
      createdDrafts: [autoDraft],
    });

    outreachApi.updateOutreachStatus.mockResolvedValue({
      ...autoDraft,
      status: 'OPENED_IN_GMAIL',
    });

    renderOutreachPage();

    const autoBtn = await screen.findByRole('button', {
      name: /Auto-Find & Prepare Emails/i,
    });
    fireEvent.click(autoBtn);

    await waitFor(() =>
      expect(screen.getByText(/Approval Preview — AiPrise/i)).toBeTruthy()
    );
    expect(screen.getByLabelText(/^To Email$/i).value).toBe('founders@aiprise.com');
    expect(screen.getByText(/Built 2 Spring Boot microservices/i)).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: /Approve & Open in Gmail/i }));
    expect(window.open).toHaveBeenCalledWith(
      expect.stringContaining('https://mail.google.com/mail/?view=cm&fs=1&to=founders%40aiprise.com'),
      '_blank',
      'noopener,noreferrer'
    );
    await waitFor(() =>
      expect(outreachApi.updateOutreachStatus).toHaveBeenCalledWith(
        'outreach-auto-1',
        'OPENED_IN_GMAIL'
      )
    );

    fireEvent.click(screen.getByRole('button', { name: /^Mark Sent$/i }));
    await waitFor(() =>
      expect(outreachApi.updateOutreachStatus).toHaveBeenCalledWith('outreach-auto-1', 'SENT')
    );
  });
});
