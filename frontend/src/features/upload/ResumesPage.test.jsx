import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter } from 'react-router-dom';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ResumesPage } from './ResumesPage.jsx';
import * as resumeApi from './api/resumeApi.js';
import { ApiError } from '../../services/apiClient.js';

vi.mock('./api/resumeApi.js', () => ({
  listResumes: vi.fn(),
  getResume: vi.fn(),
  uploadResume: vi.fn(),
  deleteResume: vi.fn(),
}));

function createDetailFixture(overrides = {}) {
  return {
    id: '6751a0000000000000000001',
    originalFileName: 'fixture_resume.pdf',
    documentType: 'PDF',
    mimeType: 'application/pdf',
    fileSizeBytes: 24576,
    contentHash: 'abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789',
    duplicateContentDetected: false,
    extractedTextPreview: 'Alex Mercer\nWork Experience\nBuilt backend APIs',
    extractedText: 'Alex Mercer\nWork Experience\nBuilt backend APIs',
    createdAt: '2026-12-01T18:00:00Z',
    structuralAtsReport: {
      structuralScore: 92,
      pageCount: 2,
      wordCount: 540,
      detectedSections: ['EXPERIENCE', 'SKILLS', 'EDUCATION'],
      missingRequiredSections: [],
      missingOptionalSections: ['SUMMARY', 'CERTIFICATIONS'],
      hasEmail: true,
      hasPhone: false,
      detectedLinks: ['https://linkedin.com/in/alex-mercer-fixture'],
      isLikelyScanned: false,
      formattingWarnings: [],
      seniorityProfile: 'SENIOR',
      disclaimer: 'Heuristic structural readability score only.',
      componentScores: [
        { key: 'extractable_text_quality', label: 'Extractable Text Quality', earnedPoints: 25, maxPoints: 25, summary: 'Clean text.' },
        { key: 'essential_section_coverage', label: 'Essential Section Coverage', earnedPoints: 25, maxPoints: 25, summary: 'All core sections found.' },
        { key: 'contact_presence', label: 'Contact Presence', earnedPoints: 15, maxPoints: 15, summary: 'Reachability verified.' },
        { key: 'length_and_density', label: 'Length and Content Density', earnedPoints: 20, maxPoints: 20, summary: 'Fits SENIOR profile.' },
        { key: 'formatting_cleanliness', label: 'Formatting Cleanliness', earnedPoints: 7, maxPoints: 15, summary: 'Minor warnings.' },
      ],
      deductions: [
        { componentKey: 'formatting_cleanliness', pointsDeducted: 8, reason: 'Sample deduction explanation', severity: 'LOW' },
      ],
      recommendations: ['Use standard bullet points.'],
    },
    ...overrides,
  };
}

function renderWithQueryClient() {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  const utils = render(
    <QueryClientProvider client={client}>
      <MemoryRouter>
        <ResumesPage />
      </MemoryRouter>
    </QueryClientProvider>
  );
  return { ...utils, client };
}

describe('ResumesPage', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('renders library items and displays selected resume structural ATS report', async () => {
    const detail = createDetailFixture();
    resumeApi.listResumes.mockResolvedValue({
      totalCount: 1,
      items: [
        {
          id: detail.id,
          originalFileName: detail.originalFileName,
          documentType: detail.documentType,
          mimeType: detail.mimeType,
          fileSizeBytes: detail.fileSizeBytes,
          contentHash: detail.contentHash,
          structuralScore: 92,
          pageCount: 2,
          wordCount: 540,
          isLikelyScanned: false,
          detectedSectionsCount: 3,
          formattingWarningsCount: 0,
          seniorityProfile: 'SENIOR',
          createdAt: detail.createdAt,
        },
      ],
    });
    resumeApi.getResume.mockResolvedValue(detail);

    renderWithQueryClient();

    expect(await screen.findByText('92/100')).toBeInTheDocument();
    expect(await screen.findByText('Extractable Text Quality')).toBeInTheDocument();
    expect(screen.getByText('Sample deduction explanation')).toBeInTheDocument();
    expect(screen.getByText(/Alex Mercer/)).toBeInTheDocument();
  });

  it('shows client-side validation error for unsupported file extensions without calling API', async () => {
    resumeApi.listResumes.mockResolvedValue({ totalCount: 0, items: [] });

    renderWithQueryClient();
    await screen.findByText('No resumes uploaded yet');

    const input = screen.getByLabelText('Select resume file');
    const badFile = new File(['plain text'], 'notes.txt', { type: 'text/plain' });
    fireEvent.change(input, { target: { files: [badFile] } });

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Only .pdf and .docx resumes are accepted'
    );
    expect(resumeApi.uploadResume).not.toHaveBeenCalled();
  });

  it('handles loading progress and upload success state', async () => {
    const uploaded = createDetailFixture({ originalFileName: 'uploaded_fixture.docx', documentType: 'DOCX' });
    resumeApi.listResumes
      .mockResolvedValueOnce({ totalCount: 0, items: [] })
      .mockResolvedValue({
        totalCount: 1,
        items: [
          {
            id: uploaded.id,
            originalFileName: uploaded.originalFileName,
            documentType: uploaded.documentType,
            mimeType: uploaded.mimeType,
            fileSizeBytes: uploaded.fileSizeBytes,
            contentHash: uploaded.contentHash,
            structuralScore: 92,
            pageCount: 2,
            wordCount: 540,
            isLikelyScanned: false,
            detectedSectionsCount: 3,
            formattingWarningsCount: 0,
            seniorityProfile: 'MID_LEVEL',
            createdAt: uploaded.createdAt,
          },
        ],
      });
    resumeApi.getResume.mockResolvedValue(uploaded);

    let resolveUpload;
    resumeApi.uploadResume.mockImplementation((_file, { onProgress }) => {
      onProgress?.(45);
      return new Promise((resolve) => {
        resolveUpload = resolve;
      });
    });

    renderWithQueryClient();
    await screen.findByText('No resumes uploaded yet');

    const input = screen.getByLabelText('Select resume file');
    const validFile = new File(['%PDF-1.7'], 'uploaded_fixture.docx', {
      type: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
    });
    fireEvent.change(input, { target: { files: [validFile] } });

    expect(await screen.findByText('45%')).toBeInTheDocument();

    resolveUpload(uploaded);

    expect(await screen.findByText(/Parsed “uploaded_fixture\.docx”/)).toBeInTheDocument();
  });

  it('renders backend RFC 7807 error details on upload failure', async () => {
    resumeApi.listResumes.mockResolvedValue({ totalCount: 0, items: [] });
    resumeApi.uploadResume.mockRejectedValue(
      new ApiError('Unsupported file signature. Only genuine PDF and DOCX files are accepted.', {
        status: 415,
        errorCode: 'UNSUPPORTED_MEDIA_TYPE',
        correlationId: 'corr-test-123',
      })
    );

    renderWithQueryClient();
    await screen.findByText('No resumes uploaded yet');

    const input = screen.getByLabelText('Select resume file');
    const spoofed = new File(['fake'], 'spoof.pdf', { type: 'application/pdf' });
    fireEvent.change(input, { target: { files: [spoofed] } });

    await waitFor(() => {
      expect(screen.getByText('Upload rejected')).toBeInTheDocument();
      expect(screen.getByText(/Unsupported file signature/)).toBeInTheDocument();
      expect(screen.getByText(/corr-test-123/)).toBeInTheDocument();
    });
  });

  it('supports Delete Resume Only (cascade=false), invalidates all 6 caches, and shows accurate confirmation', async () => {
    const detail = createDetailFixture();
    const summary = {
      id: detail.id,
      originalFileName: detail.originalFileName,
      documentType: detail.documentType,
      mimeType: detail.mimeType,
      fileSizeBytes: detail.fileSizeBytes,
      contentHash: detail.contentHash,
      structuralScore: 92,
      pageCount: 2,
      wordCount: 540,
      isLikelyScanned: false,
      detectedSectionsCount: 3,
      formattingWarningsCount: 0,
      seniorityProfile: 'SENIOR',
      createdAt: detail.createdAt,
    };

    resumeApi.listResumes
      .mockResolvedValueOnce({ totalCount: 1, items: [summary] })
      .mockResolvedValue({ totalCount: 0, items: [] });
    resumeApi.getResume.mockResolvedValue(detail);
    resumeApi.deleteResume.mockResolvedValue({
      deletedResumeId: detail.id,
      deletionMode: 'PRESERVE_ANALYSES',
      affectedAnalysesCount: 2,
      affectedFixerSessionsCount: 1,
      deletedAt: '2026-12-03T15:00:00Z',
    });

    const { client } = renderWithQueryClient();
    const invalidateSpy = vi.spyOn(client, 'invalidateQueries');

    expect(await screen.findByText('fixture_resume.pdf')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /^Delete$/i }));
    fireEvent.click(screen.getByRole('button', { name: /Delete Resume Only/i }));

    await waitFor(() => {
      expect(resumeApi.deleteResume).toHaveBeenCalledWith(detail.id, { cascade: false });
    });

    expect(await screen.findByRole('status')).toHaveTextContent(
      /2 completed reports preserved; 1 Resume Fixer session invalidated and scrubbed/i
    );

    const invalidatedKeys = invalidateSpy.mock.calls.map(([arg]) => arg?.queryKey?.[0]);
    expect(invalidatedKeys).toEqual(
      expect.arrayContaining([
        'resumes',
        'analyses',
        'analysis',
        'fixer-sessions',
        'fixer-session',
        'fixer-preview',
      ])
    );
  });

  it('supports Delete All Related Data (cascade=true) and invalidates all 6 caches', async () => {
    const detail = createDetailFixture();
    const summary = {
      id: detail.id,
      originalFileName: detail.originalFileName,
      documentType: detail.documentType,
      mimeType: detail.mimeType,
      fileSizeBytes: detail.fileSizeBytes,
      contentHash: detail.contentHash,
      structuralScore: 92,
      pageCount: 2,
      wordCount: 540,
      isLikelyScanned: false,
      detectedSectionsCount: 3,
      formattingWarningsCount: 0,
      seniorityProfile: 'SENIOR',
      createdAt: detail.createdAt,
    };

    resumeApi.listResumes
      .mockResolvedValueOnce({ totalCount: 1, items: [summary] })
      .mockResolvedValue({ totalCount: 0, items: [] });
    resumeApi.getResume.mockResolvedValue(detail);
    resumeApi.deleteResume.mockResolvedValue({
      deletedResumeId: detail.id,
      deletionMode: 'CASCADE',
      affectedAnalysesCount: 3,
      affectedFixerSessionsCount: 2,
      deletedAt: '2026-12-03T15:00:00Z',
    });

    const { client } = renderWithQueryClient();
    const invalidateSpy = vi.spyOn(client, 'invalidateQueries');

    expect(await screen.findByText('fixture_resume.pdf')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /^Delete$/i }));
    fireEvent.click(screen.getByRole('button', { name: /Delete All Related Data/i }));

    await waitFor(() => {
      expect(resumeApi.deleteResume).toHaveBeenCalledWith(detail.id, { cascade: true });
    });

    expect(await screen.findByRole('status')).toHaveTextContent(
      /Permanently deleted resume and all related data \(3 analyses and 2 Resume Fixer sessions removed\)/i
    );

    const invalidatedKeys = invalidateSpy.mock.calls.map(([arg]) => arg?.queryKey?.[0]);
    expect(invalidatedKeys).toEqual(
      expect.arrayContaining([
        'resumes',
        'analyses',
        'analysis',
        'fixer-sessions',
        'fixer-session',
        'fixer-preview',
      ])
    );
  });

  it('does not claim deletion succeeded when backend delete request fails', async () => {
    const detail = createDetailFixture();
    const summary = {
      id: detail.id,
      originalFileName: detail.originalFileName,
      documentType: detail.documentType,
      mimeType: detail.mimeType,
      fileSizeBytes: detail.fileSizeBytes,
      contentHash: detail.contentHash,
      structuralScore: 92,
      pageCount: 2,
      wordCount: 540,
      isLikelyScanned: false,
      detectedSectionsCount: 3,
      formattingWarningsCount: 0,
      seniorityProfile: 'SENIOR',
      createdAt: detail.createdAt,
    };

    resumeApi.listResumes.mockResolvedValue({ totalCount: 1, items: [summary] });
    resumeApi.getResume.mockResolvedValue(detail);
    resumeApi.deleteResume.mockRejectedValue(
      new ApiError('Database unavailable during cleanup.', { status: 503 })
    );

    renderWithQueryClient();

    expect(await screen.findByText('fixture_resume.pdf')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /^Delete$/i }));
    fireEvent.click(screen.getByRole('button', { name: /Delete All Related Data/i }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Database unavailable during cleanup.');
    expect(screen.queryByRole('status')).not.toBeInTheDocument();
    expect(screen.getByText('fixture_resume.pdf')).toBeInTheDocument();
  });

  it('shows pagination controls when hasMore is true and fetches the next page', async () => {
    const detail1 = createDetailFixture({ id: '6751a0000000000000000011', originalFileName: 'page0_cv.pdf' });
    const detail2 = createDetailFixture({ id: '6751a0000000000000000012', originalFileName: 'page1_cv.pdf' });

    resumeApi.listResumes.mockImplementation(async ({ page = 0 } = {}) => {
      if (page === 0) {
        return {
          totalCount: 25,
          page: 0,
          size: 20,
          hasMore: true,
          items: [
            {
              id: detail1.id,
              originalFileName: detail1.originalFileName,
              documentType: 'PDF',
              mimeType: 'application/pdf',
              fileSizeBytes: 2048,
              contentHash: 'h1',
              structuralScore: 92,
              pageCount: 1,
              wordCount: 400,
              isLikelyScanned: false,
              detectedSectionsCount: 3,
              formattingWarningsCount: 0,
              seniorityProfile: 'SENIOR',
              createdAt: detail1.createdAt,
            },
          ],
        };
      }
      return {
        totalCount: 25,
        page: 1,
        size: 20,
        hasMore: false,
        items: [
          {
            id: detail2.id,
            originalFileName: detail2.originalFileName,
            documentType: 'PDF',
            mimeType: 'application/pdf',
            fileSizeBytes: 2048,
            contentHash: 'h2',
            structuralScore: 88,
            pageCount: 1,
            wordCount: 380,
            isLikelyScanned: false,
            detectedSectionsCount: 3,
            formattingWarningsCount: 0,
            seniorityProfile: 'SENIOR',
            createdAt: detail2.createdAt,
          },
        ],
      };
    });
    resumeApi.getResume.mockImplementation(async (id) =>
      id === detail2.id ? detail2 : detail1
    );

    renderWithQueryClient();

    expect(await screen.findByText('page0_cv.pdf')).toBeInTheDocument();
    expect(screen.getByText('Page 1 · 25 total')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /^Next$/i }));

    expect(await screen.findByText('page1_cv.pdf')).toBeInTheDocument();
    expect(resumeApi.listResumes).toHaveBeenCalledWith({ page: 1 });
    expect(screen.getByText('Page 2 · 25 total')).toBeInTheDocument();
  });

  it('navigates back to previous page and preserves pagination metadata when deleting the last item on page 2', async () => {
    const detail1 = createDetailFixture({ id: '6751a0000000000000000021', originalFileName: 'page0_cv.pdf' });
    const detail2 = createDetailFixture({ id: '6751a0000000000000000022', originalFileName: 'page1_last_cv.pdf' });

    let page1Deleted = false;
    resumeApi.listResumes.mockImplementation(async ({ page = 0 } = {}) => {
      if (page === 0) {
        return {
          totalCount: page1Deleted ? 20 : 21,
          page: 0,
          size: 20,
          hasMore: !page1Deleted,
          items: [
            {
              id: detail1.id,
              originalFileName: detail1.originalFileName,
              documentType: 'PDF',
              mimeType: 'application/pdf',
              fileSizeBytes: 2048,
              contentHash: 'h1',
              structuralScore: 92,
              pageCount: 1,
              wordCount: 400,
              isLikelyScanned: false,
              detectedSectionsCount: 3,
              formattingWarningsCount: 0,
              seniorityProfile: 'SENIOR',
              createdAt: detail1.createdAt,
            },
          ],
        };
      }
      return {
        totalCount: page1Deleted ? 20 : 21,
        page: 1,
        size: 20,
        hasMore: false,
        items: page1Deleted
          ? []
          : [
              {
                id: detail2.id,
                originalFileName: detail2.originalFileName,
                documentType: 'PDF',
                mimeType: 'application/pdf',
                fileSizeBytes: 2048,
                contentHash: 'h2',
                structuralScore: 88,
                pageCount: 1,
                wordCount: 380,
                isLikelyScanned: false,
                detectedSectionsCount: 3,
                formattingWarningsCount: 0,
                seniorityProfile: 'SENIOR',
                createdAt: detail2.createdAt,
              },
            ],
      };
    });
    resumeApi.getResume.mockImplementation(async (id) =>
      id === detail2.id ? detail2 : detail1
    );
    resumeApi.deleteResume.mockImplementation(async () => {
      page1Deleted = true;
      return {
        deletedResumeId: detail2.id,
        deletionMode: 'CASCADE',
        affectedAnalysesCount: 0,
        affectedFixerSessionsCount: 0,
        deletedAt: '2026-12-04T10:00:00Z',
      };
    });

    renderWithQueryClient();

    expect(await screen.findByText('page0_cv.pdf')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /^Next$/i }));
    expect(await screen.findByText('page1_last_cv.pdf')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /^Delete$/i }));
    fireEvent.click(screen.getByRole('button', { name: /Delete All Related Data/i }));

    // Automatically returns to page 0 after deleting the last resume on page 1
    expect((await screen.findAllByText('page0_cv.pdf')).length).toBeGreaterThanOrEqual(1);
    await waitFor(() => {
      expect(screen.queryByText(/Page 2/i)).not.toBeInTheDocument();
    });
  });

  it('displays structured annotation-extracted links with labels, safe hrefs, and page badges', async () => {
    const detail = createDetailFixture({
      structuralAtsReport: {
        ...createDetailFixture().structuralAtsReport,
        detectedLinks: [
          'https://linkedin.com/in/alex-mercer-fixture',
          'https://arxiv.org/abs/2501.00001',
        ],
        extractedLinks: [
          {
            url: 'https://linkedin.com/in/alex-mercer-fixture',
            label: 'LinkedIn',
            source: 'PDF_ANNOTATION',
            pageNumber: 1,
          },
          {
            url: 'https://arxiv.org/abs/2501.00001',
            label: '[Paper]',
            source: 'PDF_ANNOTATION',
            pageNumber: 1,
          },
        ],
      },
    });
    resumeApi.listResumes.mockResolvedValue({
      totalCount: 1,
      items: [
        {
          id: detail.id,
          originalFileName: detail.originalFileName,
          documentType: detail.documentType,
          mimeType: detail.mimeType,
          fileSizeBytes: detail.fileSizeBytes,
          contentHash: detail.contentHash,
          structuralScore: 92,
          pageCount: 2,
          wordCount: 540,
          isLikelyScanned: false,
          detectedSectionsCount: 3,
          formattingWarningsCount: 0,
          seniorityProfile: 'SENIOR',
          createdAt: detail.createdAt,
        },
      ],
    });
    resumeApi.getResume.mockResolvedValue(detail);

    renderWithQueryClient();

    expect(await screen.findByText('2 found')).toBeInTheDocument();
    expect(screen.getByText('LinkedIn')).toBeInTheDocument();
    expect(screen.getByText('[Paper]')).toBeInTheDocument();
    const paperAnchor = screen.getByRole('link', { name: /arxiv\.org\/abs\/2501\.00001/i });
    expect(paperAnchor).toHaveAttribute('href', 'https://arxiv.org/abs/2501.00001');
    expect(paperAnchor).toHaveAttribute('rel', 'noopener noreferrer');
    expect(screen.getAllByText('p.1')).toHaveLength(2);
  });
});
