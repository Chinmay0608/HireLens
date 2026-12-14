import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter } from 'react-router-dom';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ApplyDashboardPage } from './ApplyDashboardPage.jsx';
import * as applyJobsApi from './api/applyJobsApi.js';
import { ApiError } from '../../services/apiClient.js';

vi.mock('./api/applyJobsApi.js', () => ({
  listApplyJobs: vi.fn(),
  getApplyJobDetail: vi.fn(),
  shortlistApplyJob: vi.fn(),
  dismissApplyJob: vi.fn(),
  restoreApplyJob: vi.fn(),
  recomputeApplyEvaluations: vi.fn(),
}));

const COUNTS = {
  QUALIFIED_10LPA_PLUS: 2,
  RANGE_OVERLAPS_10LPA: 1,
  UNDISCLOSED_REVIEW: 3,
  SHORTLISTED: 1,
  DISMISSED_OR_FILTERED: 4,
  ALL: 10,
};

const VERIFIED_JOB = {
  id: 'eval-1',
  jobId: '6751a0000000000000000201',
  company: 'Stripe India',
  title: 'Software Engineer (Java Backend)',
  locations: ['Bengaluru, India'],
  workplaceType: 'HYBRID',
  isRemoteClaimed: false,
  provider: 'GREENHOUSE',
  canonicalApplyUrl: 'https://boards.greenhouse.io/stripe/jobs/201',
  publishedAt: '2026-12-07',
  applicationDeadline: null,
  jobIsActive: true,
  workflowStatus: 'EVALUATED',
  eligibilityStatus: 'ELIGIBLE',
  eligibilityReasons: [
    { code: 'ELIGIBLE_ALL_CHECKS_PASSED', message: 'Matches 2027 grad and 0-1y experience.' },
  ],
  salaryClassification: 'VERIFIED_AT_OR_ABOVE_MINIMUM',
  parsedMinInrLpa: 16,
  parsedMaxInrLpa: 20,
  salaryEvidenceSnippets: ['CTC: ₹16 - 20 LPA'],
  salaryExplanation: 'Verified ₹16 - 20 LPA meets minimum ₹10 LPA.',
  fitScore: 92,
  matchedCoreSkills: ['Java', 'Spring Boot', 'Kafka'],
  matchedAdjacentSkills: ['Docker'],
  missingSkills: ['Kubernetes'],
  evaluatedAt: '2026-12-07T12:00:00Z',
  updatedAt: '2026-12-07T12:00:00Z',
};

const UNDISCLOSED_JOB = {
  ...VERIFIED_JOB,
  id: 'eval-2',
  jobId: '6751a0000000000000000202',
  company: 'Atlassian',
  title: 'Graduate Backend Engineer',
  workplaceType: 'REMOTE',
  isRemoteClaimed: true,
  salaryClassification: 'UNDISCLOSED',
  parsedMinInrLpa: null,
  parsedMaxInrLpa: null,
  salaryEvidenceSnippets: [],
  salaryExplanation: 'No verifiable INR compensation stated in posting.',
  fitScore: 81,
};

const DISMISSED_JOB = {
  ...VERIFIED_JOB,
  id: 'eval-3',
  jobId: '6751a0000000000000000203',
  company: 'Legacy Corp',
  title: 'Junior Engineer',
  workflowStatus: 'DISMISSED',
  salaryClassification: 'BELOW_MINIMUM',
  parsedMinInrLpa: 6,
  parsedMaxInrLpa: 6,
  salaryEvidenceSnippets: ['₹6 LPA'],
  fitScore: 48,
};

function renderDashboard() {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={['/apply']}>
        <ApplyDashboardPage />
      </MemoryRouter>
    </QueryClientProvider>
  );
}

describe('ApplyDashboardPage', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    applyJobsApi.listApplyJobs.mockResolvedValue({
      items: [VERIFIED_JOB],
      totalCount: 1,
      page: 0,
      size: 20,
      hasMore: false,
      countsByTab: COUNTS,
    });
    applyJobsApi.shortlistApplyJob.mockResolvedValue({
      ...VERIFIED_JOB,
      workflowStatus: 'SHORTLISTED',
    });
    applyJobsApi.dismissApplyJob.mockResolvedValue({
      ...VERIFIED_JOB,
      workflowStatus: 'DISMISSED',
    });
    applyJobsApi.restoreApplyJob.mockResolvedValue({
      ...DISMISSED_JOB,
      workflowStatus: 'EVALUATED',
    });
    applyJobsApi.recomputeApplyEvaluations.mockResolvedValue({
      evaluatedJobsCount: 10,
      policyVersionHash: 'abc123',
      countsByEligibility: { ELIGIBLE: 6, NEEDS_MANUAL_REVIEW: 2, INELIGIBLE: 2 },
      countsBySalaryClassification: { VERIFIED_AT_OR_ABOVE_MINIMUM: 2 },
      evaluatedAt: '2026-12-07T12:05:00Z',
    });
  });

  it('renders 5 bucket tabs with live counts and isolates Undisclosed Compensation with manual-review notice', async () => {
    renderDashboard();

    expect(await screen.findByText('Software Engineer (Java Backend)')).toBeInTheDocument();
    expect(screen.getByText('Stripe India')).toBeInTheDocument();
    expect(screen.getByText('Fit 92/100')).toBeInTheDocument();
    expect(screen.getAllByText('Verified ≥ ₹10 LPA').length).toBeGreaterThanOrEqual(2);
    expect(screen.getByText('(₹16–20 LPA)')).toBeInTheDocument();

    // Switch to Undisclosed Compensation tab
    applyJobsApi.listApplyJobs.mockResolvedValue({
      items: [UNDISCLOSED_JOB],
      totalCount: 1,
      page: 0,
      size: 20,
      hasMore: false,
      countsByTab: COUNTS,
    });

    fireEvent.click(screen.getByRole('tab', { name: /Undisclosed Compensation/i }));

    await waitFor(() =>
      expect(applyJobsApi.listApplyJobs).toHaveBeenCalledWith(
        expect.objectContaining({ tab: 'UNDISCLOSED_REVIEW', page: 0 })
      )
    );

    expect(await screen.findByText('Graduate Backend Engineer')).toBeInTheDocument();
    expect(
      screen.getByText(/Manual Review Only — Undisclosed Compensation:/i)
    ).toBeInTheDocument();
    expect(screen.getByText('Undisclosed · Manual Review')).toBeInTheDocument();
  });

  it('supports shortlist, dismiss, and restore workflow transitions and recompute button', async () => {
    renderDashboard();

    expect(await screen.findByText('Software Engineer (Java Backend)')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Shortlist' }));
    await waitFor(() =>
      expect(applyJobsApi.shortlistApplyJob).toHaveBeenCalledWith(VERIFIED_JOB.jobId)
    );

    fireEvent.click(screen.getByRole('button', { name: 'Dismiss' }));
    await waitFor(() =>
      expect(applyJobsApi.dismissApplyJob).toHaveBeenCalledWith(VERIFIED_JOB.jobId)
    );

    // Switch to Filtered / Dismissed tab and restore a dismissed job
    applyJobsApi.listApplyJobs.mockResolvedValue({
      items: [DISMISSED_JOB],
      totalCount: 1,
      page: 0,
      size: 20,
      hasMore: false,
      countsByTab: COUNTS,
    });
    fireEvent.click(screen.getByRole('tab', { name: /Filtered \/ Dismissed/i }));

    const restoreBtn = await screen.findByRole('button', { name: 'Restore' });
    fireEvent.click(restoreBtn);
    await waitFor(() =>
      expect(applyJobsApi.restoreApplyJob).toHaveBeenCalledWith(DISMISSED_JOB.jobId)
    );

    // Trigger Recompute Evaluations from shared sub-nav
    fireEvent.click(screen.getByRole('button', { name: 'Recompute Evaluations' }));
    await waitFor(() => expect(applyJobsApi.recomputeApplyEvaluations).toHaveBeenCalledTimes(1));
    expect(
      await screen.findByText(/Evaluated 10 active jobs against your latest policy/i)
    ).toBeInTheDocument();
  });

  it('opens JobDetailDrawer with full plain-text JD, eligibility trace, salary evidence, and skill gaps', async () => {
    applyJobsApi.getApplyJobDetail.mockResolvedValue({
      ...VERIFIED_JOB,
      descriptionText: 'Full backend engineering JD: Java 21, Spring Boot 3, Kafka. CTC ₹16 - 20 LPA.',
      descriptionFetchStatus: 'OK',
      compensationRawSnippets: ['CTC: ₹16 - 20 LPA'],
      fitReasons: ['Matched 3/4 core skills'],
    });

    renderDashboard();
    expect(await screen.findByText('Software Engineer (Java Backend)')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Details' }));

    await waitFor(() =>
      expect(applyJobsApi.getApplyJobDetail).toHaveBeenCalledWith(VERIFIED_JOB.jobId)
    );

    expect(await screen.findByRole('dialog', { name: 'Job evaluation details' })).toBeInTheDocument();
    expect(
      await screen.findByText(
        'Full backend engineering JD: Java 21, Spring Boot 3, Kafka. CTC ₹16 - 20 LPA.'
      )
    ).toBeInTheDocument();
    expect(screen.getByText('ELIGIBLE_ALL_CHECKS_PASSED')).toBeInTheDocument();
    expect(screen.getByText('Kubernetes')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Close job details' }));
    await waitFor(() =>
      expect(screen.queryByRole('dialog', { name: 'Job evaluation details' })).not.toBeInTheDocument()
    );
  });

  it('passes search, minFitScore, eligibilityStatus, and workplaceType filters to API', async () => {
    renderDashboard();
    await screen.findByText('Software Engineer (Java Backend)');

    fireEvent.change(screen.getByLabelText('Search Company or Role'), {
      target: { value: 'Stripe' },
    });
    fireEvent.change(screen.getByLabelText('Min Fit Score'), {
      target: { value: '75' },
    });
    fireEvent.change(screen.getByLabelText('Eligibility'), {
      target: { value: 'ELIGIBLE' },
    });
    fireEvent.change(screen.getByLabelText('Workplace Type'), {
      target: { value: 'REMOTE' },
    });

    await waitFor(() =>
      expect(applyJobsApi.listApplyJobs).toHaveBeenCalledWith(
        expect.objectContaining({
          search: 'Stripe',
          minFitScore: '75',
          eligibilityStatus: 'ELIGIBLE',
          workplaceType: 'REMOTE',
        })
      )
    );
  });

  it('renders clean empty and error states', async () => {
    applyJobsApi.listApplyJobs.mockResolvedValue({
      items: [],
      totalCount: 0,
      page: 0,
      size: 20,
      hasMore: false,
      countsByTab: {
        QUALIFIED_10LPA_PLUS: 0,
        RANGE_OVERLAPS_10LPA: 0,
        UNDISCLOSED_REVIEW: 0,
        SHORTLISTED: 0,
        DISMISSED_OR_FILTERED: 0,
        ALL: 0,
      },
    });

    const { unmount } = renderDashboard();
    expect(await screen.findByText('No opportunities in this bucket yet')).toBeInTheDocument();
    unmount();

    applyJobsApi.listApplyJobs.mockRejectedValue(
      new ApiError('Database temporarily unreachable.', { status: 503 })
    );
    renderDashboard();
    expect(await screen.findByText('Unable to load evaluated jobs')).toBeInTheDocument();
    expect(screen.getByText('Database temporarily unreachable.')).toBeInTheDocument();
  });
});
