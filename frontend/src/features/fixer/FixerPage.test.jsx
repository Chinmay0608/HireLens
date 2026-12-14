import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { FixerPage } from './FixerPage.jsx';

vi.mock('../analysis/api/analysisApi.js', () => ({
  listAnalyses: vi.fn(),
}));

vi.mock('./api/fixerApi.js', () => ({
  createFixerSession: vi.fn(),
  listFixerSessions: vi.fn(),
  getFixerSession: vi.fn(),
  approveSuggestion: vi.fn(),
  rejectSuggestion: vi.fn(),
  updateSuggestion: vi.fn(),
  previewFixerSession: vi.fn(),
  exportFixerResume: vi.fn(),
  patchLatexResume: vi.fn(),
}));

import { listAnalyses } from '../analysis/api/analysisApi.js';
import {
  approveSuggestion,
  createFixerSession,
  exportFixerResume,
  getFixerSession,
  listFixerSessions,
  previewFixerSession,
  rejectSuggestion,
  updateSuggestion,
} from './api/fixerApi.js';

function renderFixer(initialRoute = '/fixer') {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <MemoryRouter initialEntries={[initialRoute]}>
        <Routes>
          <Route path="/fixer" element={<FixerPage />} />
          <Route path="/fixer/:sessionId" element={<FixerPage />} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>
  );
}

function buildSession({ sug1Status = 'PENDING', sug2Status = 'PENDING', sug1Text, edited = false } = {}) {
  const s1Active =
    sug1Text || '- Architected distributed REST APIs using Java 21, Spring Boot, and MongoDB.';
  const approved = (sug1Status === 'APPROVED' ? 1 : 0) + (sug2Status === 'APPROVED' ? 1 : 0);
  const rejected = (sug1Status === 'REJECTED' ? 1 : 0) + (sug2Status === 'REJECTED' ? 1 : 0);
  return {
    id: '677000000000000000000010',
    analysisId: '677000000000000000000001',
    resumeId: '677000000000000000000002',
    originalFileName: 'alex_resume.pdf',
    jobTitle: 'Senior Java Backend Engineer',
    optimizationSummary: 'Tightened experience wording and flagged missing Kafka requirement.',
    rejectedByGuardrailCount: 1,
    revisionNumber: approved + rejected + (edited ? 1 : 0) + 1,
    originalResumeUnchanged: true,
    progress: {
      total: 2,
      approved,
      pending: 2 - approved - rejected,
      rejected,
      safeToAutoApplyCount: 1,
      requiresConfirmationCount: 1,
    },
    suggestions: [
      {
        id: 'sug-1',
        sectionId: 'EXPERIENCE',
        originalText: '- Built REST APIs using Java 21, Spring Boot, and MongoDB.',
        proposedText: '- Architected distributed REST APIs using Java 21, Spring Boot, and MongoDB.',
        activeText: s1Active,
        manuallyEdited: edited,
        reason: 'Uses a stronger action verb while preserving grounded technologies.',
        relatedJobRequirement: '4+ years building Java 21 and Spring Boot APIs',
        supportingEvidence: 'Built REST APIs using Java 21, Spring Boot, and MongoDB.',
        changeType: 'EXPERIENCE_BULLET_REWRITE',
        confidenceScore: 92,
        safeToAutoApply: true,
        requiresCandidateConfirmation: false,
        status: sug1Status,
        revisionHistory: [
          { version: 1, action: 'GENERATED', timestamp: '2026-12-02T14:00:00Z' },
        ],
      },
      {
        id: 'sug-2',
        sectionId: 'SUMMARY',
        originalText: 'Java backend engineer.',
        proposedText: 'Backend Software Engineer experienced with Java 21 and Spring Boot.',
        activeText: 'Backend Software Engineer experienced with Java 21 and Spring Boot.',
        manuallyEdited: false,
        reason: 'Clarifies primary stack in summary.',
        relatedJobRequirement: 'Spring Boot backend engineering',
        supportingEvidence: 'Java backend engineer.',
        changeType: 'SUMMARY_IMPROVEMENT',
        confidenceScore: 86,
        safeToAutoApply: false,
        requiresCandidateConfirmation: true,
        status: sug2Status,
        revisionHistory: [
          { version: 1, action: 'GENERATED', timestamp: '2026-12-02T14:00:00Z' },
        ],
      },
    ],
    missingSkillRecommendations: [
      {
        skillName: 'Apache Kafka',
        relatedJobRequirement: 'Preferred: event-driven architectures',
        recommendation: 'Add only if you have hands-on experience; otherwise build a project.',
        candidateActionNote: 'Never fabricated automatically.',
      },
    ],
    createdAt: '2026-12-02T14:00:00Z',
    updatedAt: '2026-12-02T14:00:00Z',
  };
}

describe('FixerPage (Phase 6 AI Resume Fixer)', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    listAnalyses.mockResolvedValue({
      items: [
        {
          id: '677000000000000000000001',
          jobTitle: 'Senior Java Backend Engineer',
          resumeFileName: 'alex_resume.pdf',
          analysisStatus: 'COMPLETED',
          weightedScore: 85,
          resumeDeleted: false,
        },
      ],
    });
    listFixerSessions.mockResolvedValue({ items: [], totalCount: 0 });
  });

  it('generates grounded suggestions, displays evidence and missing-skill guidance, and supports approve/reject', async () => {
    const initialSession = buildSession();
    const afterApprove = buildSession({ sug1Status: 'APPROVED' });
    const afterReject = buildSession({ sug1Status: 'APPROVED', sug2Status: 'REJECTED' });

    createFixerSession.mockResolvedValue(initialSession);
    getFixerSession.mockResolvedValue(initialSession);
    approveSuggestion.mockResolvedValue(afterApprove);
    rejectSuggestion.mockResolvedValue(afterReject);
    previewFixerSession.mockResolvedValue({
      sessionId: initialSession.id,
      originalFileName: 'alex_resume.pdf',
      revisionNumber: 2,
      previewText: 'Alex Mercer\nEXPERIENCE\n- Architected distributed REST APIs using Java 21, Spring Boot, and MongoDB.',
      sections: [
        { heading: 'HEADER', lines: ['Alex Mercer'] },
        {
          heading: 'EXPERIENCE',
          lines: ['- Architected distributed REST APIs using Java 21, Spring Boot, and MongoDB.'],
        },
      ],
      totalSuggestions: 2,
      approvedCount: 1,
      pendingCount: 0,
      rejectedCount: 1,
      appliedSuggestionCount: 1,
      appliedSuggestionIds: ['sug-1'],
      originalResumeUnchanged: true,
    });

    renderFixer('/fixer');

    const generateBtn = await screen.findByRole('button', { name: /Generate Suggestions/i });
    fireEvent.click(generateBtn);

    await waitFor(() => {
      expect(createFixerSession).toHaveBeenCalledWith('677000000000000000000001');
    });
    expect(
      await screen.findByText('- Built REST APIs using Java 21, Spring Boot, and MongoDB.')
    ).toBeInTheDocument();
    expect(screen.getByText(/4\+ years building Java 21 and Spring Boot APIs/i)).toBeInTheDocument();
    expect(screen.getByText(/Apache Kafka/i)).toBeInTheDocument();
    expect(screen.getByText(/1 ungrounded AI draft auto-blocked/i)).toBeInTheDocument();

    // Approve first suggestion
    const approveButtons = screen.getAllByRole('button', { name: /^Approve$/i });
    fireEvent.click(approveButtons[0]);
    await waitFor(() => {
      expect(approveSuggestion).toHaveBeenCalledWith('677000000000000000000010', 'sug-1');
    });

    // Reject second suggestion
    const rejectButtons = screen.getAllByRole('button', { name: /^Reject$/i });
    fireEvent.click(rejectButtons[1]);
    await waitFor(() => {
      expect(rejectSuggestion).toHaveBeenCalledWith('677000000000000000000010', 'sug-2');
    });
  });

  it('supports manual editing, live approved-only preview, and PDF/DOCX exports', async () => {
    const initialSession = buildSession();
    const editedSession = buildSession({
      sug1Status: 'APPROVED',
      sug1Text: '- Delivered resilient REST APIs using Java 21 and Spring Boot.',
      edited: true,
    });

    getFixerSession.mockResolvedValue(initialSession);
    updateSuggestion.mockResolvedValue(editedSession);
    previewFixerSession.mockResolvedValue({
      sessionId: initialSession.id,
      originalFileName: 'alex_resume.pdf',
      revisionNumber: 3,
      previewText: 'Alex Mercer\nEXPERIENCE\n- Delivered resilient REST APIs using Java 21 and Spring Boot.',
      sections: [
        { heading: 'HEADER', lines: ['Alex Mercer'] },
        {
          heading: 'EXPERIENCE',
          lines: ['- Delivered resilient REST APIs using Java 21 and Spring Boot.'],
        },
      ],
      totalSuggestions: 2,
      approvedCount: 1,
      pendingCount: 1,
      rejectedCount: 0,
      appliedSuggestionCount: 1,
      appliedSuggestionIds: ['sug-1'],
      originalResumeUnchanged: true,
    });
    exportFixerResume.mockResolvedValue({ fileName: 'alex_resume_optimized.pdf', size: 1200 });

    renderFixer(`/fixer/${initialSession.id}`);

    const editBtns = await screen.findAllByRole('button', { name: /Edit Manually/i });
    fireEvent.click(editBtns[0]);

    const textarea = screen.getByLabelText('Edit proposed text for sug-1');
    fireEvent.change(textarea, {
      target: { value: '- Delivered resilient REST APIs using Java 21 and Spring Boot.' },
    });
    fireEvent.click(screen.getByRole('button', { name: /Save & Approve/i }));

    await waitFor(() => {
      expect(updateSuggestion).toHaveBeenCalledWith('677000000000000000000010', 'sug-1', {
        updatedText: '- Delivered resilient REST APIs using Java 21 and Spring Boot.',
        approve: true,
      });
    });

    // Switch to Live Preview & Export tab
    fireEvent.click(screen.getByRole('tab', { name: /Live Preview & Export/i }));
    expect(await screen.findByText(/Approved Resume Preview/i)).toBeInTheDocument();
    expect(screen.getByText(/Original Resume Preserved/i)).toBeInTheDocument();
    expect(
      screen.getByText('- Delivered resilient REST APIs using Java 21 and Spring Boot.')
    ).toBeInTheDocument();

    const pdfButtons = screen.getAllByRole('button', { name: /Export PDF/i });
    fireEvent.click(pdfButtons[0]);
    await waitFor(() => {
      expect(exportFixerResume).toHaveBeenCalledWith('677000000000000000000010', 'pdf');
    });

    const docxButtons = await screen.findAllByRole('button', { name: /Export DOCX/i });
    await waitFor(() => {
      expect(docxButtons[0]).not.toBeDisabled();
    });
    fireEvent.click(docxButtons[0]);
    await waitFor(() => {
      expect(exportFixerResume).toHaveBeenCalledWith('677000000000000000000010', 'docx');
    });
  });

  it('displays invalidation notice and disables mutations, preview, and exports when source resume was deleted', async () => {
    const invalidatedSession = {
      ...buildSession({ sug1Status: 'APPROVED' }),
      sessionStatus: 'INVALIDATED',
      resumeDeleted: true,
      invalidatedAt: '2026-12-02T17:30:00Z',
      invalidationReason:
        'Source resume was deleted; resume-derived text and revision payloads were scrubbed for privacy.',
      optimizationSummary: null,
      suggestions: [
        {
          id: 'sug-1',
          sectionId: 'EXPERIENCE',
          originalText: null,
          proposedText: null,
          activeText: null,
          manuallyEdited: false,
          reason: null,
          relatedJobRequirement: 'Java 21 APIs',
          supportingEvidence: null,
          changeType: 'EXPERIENCE_BULLET_REWRITE',
          confidenceScore: 92,
          safeToAutoApply: true,
          requiresCandidateConfirmation: false,
          status: 'APPROVED',
          revisionHistory: [{ version: 1, action: 'GENERATED', timestamp: '2026-12-02T14:00:00Z' }],
        },
      ],
    };
    getFixerSession.mockResolvedValue(invalidatedSession);

    renderFixer(`/fixer/${invalidatedSession.id}`);

    expect(
      await screen.findByText(/Session Invalidated — Source Resume Deleted/i)
    ).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Export PDF/i })).toBeDisabled();
    expect(screen.getByRole('button', { name: /Export DOCX/i })).toBeDisabled();
    expect(screen.getByRole('button', { name: /Edit Manually/i })).toBeDisabled();
    expect(screen.getByRole('tab', { name: /Live Preview & Export/i })).toBeDisabled();
    expect(previewFixerSession).not.toHaveBeenCalled();
  });

  it('renders alignmentScore in analysis selector and shows session load error banner on failure', async () => {
    listAnalyses.mockResolvedValue({
      items: [
        {
          id: '677000000000000000000099',
          jobTitle: 'Staff Platform Engineer',
          resumeFileName: 'platform_cv.pdf',
          analysisStatus: 'COMPLETED',
          alignmentScore: 79,
          resumeDeleted: false,
        },
      ],
    });
    getFixerSession.mockRejectedValue(new Error('Fixer session could not be loaded (503).'));

    renderFixer('/fixer/677000000000000000000088');

    expect(
      await screen.findByText(/Staff Platform Engineer · platform_cv\.pdf \(79\/100\)/i)
    ).toBeInTheDocument();
    expect(await screen.findByRole('alert')).toHaveTextContent(
      /Fixer session could not be loaded \(503\)/i
    );
  });

  it('defaults to Preserve Original Design, shows overflow/manual-review warnings, and warns explicitly when switching to ATS-Friendly Template', async () => {
    const session = buildSession({ sug1Status: 'APPROVED' });
    getFixerSession.mockResolvedValue(session);

    previewFixerSession.mockImplementation(async (_sessionId, mode) => {
      if (mode === 'ATS_FRIENDLY_TEMPLATE') {
        return {
          sessionId: session.id,
          originalFileName: 'alex_resume.pdf',
          revisionNumber: 2,
          originalResumeText: 'Original resume text before edit.',
          previewText: 'Updated resume text after edit.',
          sections: [{ heading: 'EXPERIENCE', lines: ['- Updated bullet.'] }],
          totalSuggestions: 2,
          approvedCount: 1,
          pendingCount: 1,
          rejectedCount: 0,
          appliedSuggestionCount: 1,
          appliedSuggestionIds: ['sug-1'],
          originalResumeUnchanged: true,
          exportMode: 'ATS_FRIENDLY_TEMPLATE',
          preservationReport: {
            exportMode: 'ATS_FRIENDLY_TEMPLATE',
            sourceDocumentType: 'PDF',
            originalSourceAvailable: true,
            status: 'ATS_TEMPLATE_REBUILD',
            canExportDirectly: true,
            canExportPdfPreserved: false,
            canExportDocxPreserved: false,
            originalPageCount: 1,
            estimatedOutputPageCount: 2,
            pageCountChanged: true,
            overflowDetected: true,
            unapprovedContentUnchanged: true,
            hyperlinkAudit: { originalLinkCount: 7, preservedLinkCount: 0, brokenLinkRisk: true },
            layoutWarnings: ['Page count changes from 1 page(s) to 2 page(s) in ATS-Friendly Template mode.'],
            suggestionChecks: [],
          },
        };
      }
      return {
        sessionId: session.id,
        originalFileName: 'alex_resume.pdf',
        revisionNumber: 2,
        originalResumeText: 'Original resume text before edit.',
        previewText: 'Updated resume text after edit.',
        sections: [{ heading: 'EXPERIENCE', lines: ['- Updated bullet.'] }],
        totalSuggestions: 2,
        approvedCount: 1,
        pendingCount: 1,
        rejectedCount: 0,
        appliedSuggestionCount: 1,
        appliedSuggestionIds: ['sug-1'],
        originalResumeUnchanged: true,
        exportMode: 'PRESERVE_ORIGINAL_DESIGN',
        preservationReport: {
          exportMode: 'PRESERVE_ORIGINAL_DESIGN',
          sourceDocumentType: 'PDF',
          originalSourceAvailable: true,
          status: 'MANUAL_REVIEW_REQUIRED',
          canExportDirectly: false,
          canExportPdfPreserved: false,
          canExportDocxPreserved: false,
          originalPageCount: 1,
          estimatedOutputPageCount: 1,
          pageCountChanged: false,
          overflowDetected: true,
          unapprovedContentUnchanged: true,
          hyperlinkAudit: { originalLinkCount: 7, preservedLinkCount: 7, brokenLinkRisk: false },
          layoutWarnings: ['Overflow detected on page 1; apply in original LaTeX source.'],
          suggestionChecks: [
            {
              suggestionId: 'sug-1',
              sectionId: 'EXPERIENCE',
              originalText: 'Old bullet',
              approvedText: 'New longer bullet',
              status: 'MANUAL_REVIEW_REQUIRED',
              reason: 'Exceeds single-line width on page 1.',
            },
          ],
        },
      };
    });

    exportFixerResume.mockResolvedValue({ fileName: 'alex_resume_ats_template.pdf', size: 1200 });

    renderFixer(`/fixer/${session.id}`);
    fireEvent.click(await screen.findByRole('tab', { name: /Live Preview & Export/i }));

    // Mode A is selected by default; shows 7/7 links preserved, overflow warning, and manual review item
    expect(await screen.findByRole('radio', { name: /Mode A: Preserve Original Design/i })).toHaveAttribute(
      'aria-checked',
      'true'
    );
    expect(screen.getByText(/7 \/ 7 preserved/i)).toBeInTheDocument();
    expect(screen.getByText(/Edits Flagged for Manual Application \(1\)/i)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Keep Original File/i })).toBeInTheDocument();

    // Before / After comparison tab works
    fireEvent.click(screen.getByRole('button', { name: /Before \/ After/i }));
    expect(screen.getByText('Original resume text before edit.')).toBeInTheDocument();
    expect(screen.getByText('Updated resume text after edit.')).toBeInTheDocument();

    // Switching to Mode B displays explicit layout-loss + page-count-change warning and passes mode on export
    fireEvent.click(screen.getByRole('radio', { name: /Mode B: ATS-Friendly Template/i }));
    expect(
      await screen.findByText(/Original Layout Will Not Be Preserved \(ATS-Friendly Template Mode\)/i)
    ).toBeInTheDocument();
    expect(await screen.findByText(/1 → 2 pages \(Changed!\)/i)).toBeInTheDocument();

    const pdfButtons = screen.getAllByRole('button', { name: /Export PDF/i });
    fireEvent.click(pdfButtons[pdfButtons.length - 1]);
    await waitFor(() => {
      expect(exportFixerResume).toHaveBeenCalledWith(session.id, 'pdf', 'ATS_FRIENDLY_TEMPLATE');
    });
  });
});
