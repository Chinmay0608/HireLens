import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter } from 'react-router-dom';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ApplyProfilePage } from './ApplyProfilePage.jsx';
import * as applyProfileApi from './api/applyProfileApi.js';
import * as resumeApi from '../upload/api/resumeApi.js';
import { ApiError } from '../../services/apiClient.js';

vi.mock('./api/applyProfileApi.js', () => ({
  getApplyProfile: vi.fn(),
  upsertApplyProfile: vi.fn(),
  importResumeLinks: vi.fn(),
  listAnswerBank: vi.fn(),
  createAnswerBankEntry: vi.fn(),
  updateAnswerBankEntry: vi.fn(),
  deleteAnswerBankEntry: vi.fn(),
  listDiscoveryRuns: vi.fn(),
  mintExtensionToken: vi.fn(),
  listExtensionTokens: vi.fn(),
  revokeExtensionToken: vi.fn(),
}));

vi.mock('../upload/api/resumeApi.js', () => ({
  listResumes: vi.fn(),
}));

function emptyProfileResponse() {
  return {
    initialized: false,
    id: null,
    fullName: null,
    email: null,
    phone: null,
    currentCity: null,
    currentCountry: null,
    linkedinUrl: null,
    githubUrl: null,
    portfolioUrl: null,
    leetcodeUrl: null,
    degree: null,
    branch: null,
    institution: null,
    graduationYear: null,
    cgpaOrPercentage: null,
    eligibilityPolicy: {
      targetRoles: [],
      excludedRoleKeywords: [],
      coreSkills: [],
      adjacentSkills: [],
      targetGraduationYear: null,
      minExperienceYears: 0.0,
      maxExperienceYears: 1.0,
      allowExplicitFresherOverride: true,
      indiaRemoteEligible: true,
      willingToRelocateIndia: true,
      preferredIndianCities: [],
      allowInternationalRemoteOnlyWhenIndiaExplicit: true,
      minTargetCompensationInrLpa: null,
      includeUndisclosedCompensationInReviewQueue: true,
    },
    createdAt: null,
    updatedAt: null,
  };
}

function renderPage() {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter>
        <ApplyProfilePage />
      </MemoryRouter>
    </QueryClientProvider>
  );
}

describe('ApplyProfilePage', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    applyProfileApi.getApplyProfile.mockResolvedValue(emptyProfileResponse());
    resumeApi.listResumes.mockResolvedValue({
      totalCount: 1,
      items: [
        {
          id: '6751a0000000000000000010',
          originalFileName: 'candidate_fixture.pdf',
        },
      ],
    });
    applyProfileApi.listAnswerBank.mockResolvedValue({
      items: [],
      totalCount: 0,
      page: 0,
      size: 50,
      hasMore: false,
    });
    applyProfileApi.listDiscoveryRuns.mockResolvedValue({
      activeDiscoveredJobsCount: 0,
      latestRun: null,
      items: [],
      totalCount: 0,
      page: 0,
      size: 5,
      hasMore: false,
    });
    applyProfileApi.listExtensionTokens.mockResolvedValue({ items: [] });
  });

  it('renders uninitialized profile and imports validated links from selected resume', async () => {
    applyProfileApi.importResumeLinks.mockResolvedValue({
      resumeId: '6751a0000000000000000010',
      originalFileName: 'candidate_fixture.pdf',
      extracted: {
        linkedinUrl: 'https://linkedin.com/in/fixture-dev',
        githubUrl: 'https://github.com/fixture-dev',
        portfolioUrl: null,
        leetcodeUrl: 'https://leetcode.com/u/fixture-dev',
      },
      merged: {
        linkedinUrl: 'https://linkedin.com/in/fixture-dev',
        githubUrl: 'https://github.com/fixture-dev',
        portfolioUrl: null,
        leetcodeUrl: 'https://leetcode.com/u/fixture-dev',
      },
      unmatchedLinks: ['https://github.com/fixture-dev/demo-repo'],
      totalExtractedLinksCount: 4,
    });

    renderPage();

    expect(await screen.findByText('Profile Not Initialized Yet')).toBeInTheDocument();

    const importBtn = screen.getByRole('button', { name: 'Import Links' });
    await waitFor(() => expect(importBtn).not.toBeDisabled());
    fireEvent.click(importBtn);

    await waitFor(() =>
      expect(applyProfileApi.importResumeLinks).toHaveBeenCalledWith('6751a0000000000000000010')
    );

    expect(screen.getByLabelText('LinkedIn URL')).toHaveValue(
      'https://linkedin.com/in/fixture-dev'
    );
    expect(screen.getByLabelText('GitHub URL')).toHaveValue('https://github.com/fixture-dev');
    expect(screen.getByLabelText('LeetCode URL')).toHaveValue(
      'https://leetcode.com/u/fixture-dev'
    );
    expect(screen.getByLabelText('Portfolio Website URL')).toHaveValue('');
  });

  it('submits eligibility and ₹10 LPA compensation policy with undisclosed salary guarantee visible', async () => {
    applyProfileApi.upsertApplyProfile.mockResolvedValue({
      ...emptyProfileResponse(),
      initialized: true,
      id: '6751a0000000000000000099',
      eligibilityPolicy: {
        ...emptyProfileResponse().eligibilityPolicy,
        targetRoles: ['Software Engineer', 'Java Backend Developer'],
        coreSkills: ['Java', 'Spring Boot'],
        targetGraduationYear: 2027,
        minTargetCompensationInrLpa: 10.0,
      },
    });

    renderPage();
    await screen.findByText('Profile Not Initialized Yet');

    fireEvent.click(screen.getByRole('tab', { name: /Eligibility & Compensation Policy/i }));

    expect(screen.getByText(/Compensation Honesty Guarantee/i)).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText(/Target Roles/i), {
      target: { value: 'Software Engineer, Java Backend Developer' },
    });
    fireEvent.change(screen.getByLabelText(/Core Skills/i), {
      target: { value: 'Java, Spring Boot' },
    });
    fireEvent.change(screen.getByLabelText(/Target Graduation Batch Year/i), {
      target: { value: '2027' },
    });
    fireEvent.change(screen.getByLabelText(/Minimum Target Compensation/i), {
      target: { value: '10' },
    });

    fireEvent.click(screen.getByRole('button', { name: 'Save Eligibility Policy' }));

    await waitFor(() => expect(applyProfileApi.upsertApplyProfile).toHaveBeenCalledTimes(1));
    const submitted = applyProfileApi.upsertApplyProfile.mock.calls[0][0];
    expect(submitted.eligibilityPolicy.targetRoles).toEqual([
      'Software Engineer',
      'Java Backend Developer',
    ]);
    expect(submitted.eligibilityPolicy.coreSkills).toEqual(['Java', 'Spring Boot']);
    expect(submitted.eligibilityPolicy.targetGraduationYear).toBe(2027);
    expect(submitted.eligibilityPolicy.minTargetCompensationInrLpa).toBe(10);
    expect(submitted.eligibilityPolicy.includeUndisclosedCompensationInReviewQueue).toBe(true);

    expect(
      await screen.findByText('Candidate profile and eligibility policy saved.')
    ).toBeInTheDocument();
  });

  it('creates, filters, and deletes answer bank entries and enforces LEGAL confirmation lock', async () => {
    const legalEntry = {
      id: '6751a0000000000000000101',
      category: 'WORK_AUTHORIZATION',
      questionKey: 'india_work_authorization',
      questionLabel: 'Are you legally authorized to work in India?',
      alternativePhrasings: ['Right to work in India'],
      answerValue: 'Yes, legally authorized to work in India.',
      sensitivityLevel: 'LEGAL',
      requiresConfirmationPerApplication: true,
      verifiedByCandidate: true,
    };

    applyProfileApi.listAnswerBank.mockResolvedValue({
      items: [legalEntry],
      totalCount: 1,
      page: 0,
      size: 50,
      hasMore: false,
    });
    applyProfileApi.createAnswerBankEntry.mockResolvedValue(legalEntry);
    applyProfileApi.deleteAnswerBankEntry.mockResolvedValue(null);

    renderPage();
    fireEvent.click(screen.getByRole('tab', { name: /Reusable Answer Bank/i }));

    expect(
      await screen.findByText('Are you legally authorized to work in India?')
    ).toBeInTheDocument();
    expect(screen.getByText('Confirm Per Application')).toBeInTheDocument();

    // Selecting LEGAL locks confirmation checkbox ON
    fireEvent.change(screen.getByLabelText('Sensitivity Level'), {
      target: { value: 'LEGAL' },
    });
    const confirmCheckbox = screen.getByLabelText(/Require explicit confirmation/i);
    expect(confirmCheckbox).toBeChecked();
    expect(confirmCheckbox).toBeDisabled();

    fireEvent.change(screen.getByLabelText('Question Label'), {
      target: { value: 'Notice period availability' },
    });
    expect(screen.getByLabelText(/Question Key/i)).toHaveValue('notice_period_availability');

    fireEvent.change(screen.getByLabelText('Approved Reusable Answer'), {
      target: { value: 'Available upon graduation.' },
    });

    fireEvent.click(screen.getByRole('button', { name: 'Add to Answer Bank' }));
    await waitFor(() => expect(applyProfileApi.createAnswerBankEntry).toHaveBeenCalledTimes(1));
    expect(
      applyProfileApi.createAnswerBankEntry.mock.calls[0][0].requiresConfirmationPerApplication
    ).toBe(true);

    // Filter by sensitivity level
    applyProfileApi.listAnswerBank.mockResolvedValue({
      items: [legalEntry],
      totalCount: 1,
      page: 0,
      size: 50,
      hasMore: false,
    });
    fireEvent.change(screen.getByLabelText('Filter by sensitivity level'), {
      target: { value: 'LEGAL' },
    });
    await waitFor(() =>
      expect(applyProfileApi.listAnswerBank).toHaveBeenCalledWith({
        category: '',
        sensitivityLevel: 'LEGAL',
        size: 50,
      })
    );

    // Delete entry
    const deleteBtn = await screen.findByRole('button', { name: 'Delete' });
    fireEvent.click(deleteBtn);
    await waitFor(() =>
      expect(applyProfileApi.deleteAnswerBankEntry).toHaveBeenCalledWith(legalEntry.id)
    );
  });

  it('surfaces duplicate questionKey conflict error cleanly', async () => {
    applyProfileApi.createAnswerBankEntry.mockRejectedValue(
      new ApiError("An answer bank entry with questionKey 'dup_key' already exists.", {
        status: 409,
        errorCode: 'CONFLICT',
      })
    );

    renderPage();
    fireEvent.click(screen.getByRole('tab', { name: /Reusable Answer Bank/i }));

    fireEvent.change(screen.getByLabelText('Question Label'), {
      target: { value: 'Dup Key' },
    });
    fireEvent.change(screen.getByLabelText('Approved Reusable Answer'), {
      target: { value: 'Answer text' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Add to Answer Bank' }));

    expect(
      await screen.findByText("An answer bank entry with questionKey 'dup_key' already exists.")
    ).toBeInTheDocument();
  });

  it('renders Discovery Engine Status empty state and populated latest batch run metrics', async () => {
    renderPage();
    expect(await screen.findByText('Awaiting First Batch')).toBeInTheDocument();
    expect(screen.getByText(/No discovery batches ingested yet/i)).toBeInTheDocument();
  });

  it('displays populated discovery run counts and batch ID from GET /api/v1/apply/discovery/runs', async () => {
    applyProfileApi.listDiscoveryRuns.mockResolvedValue({
      activeDiscoveredJobsCount: 84,
      latestRun: {
        id: '6751a0000000000000000501',
        batchId: 'scan-2026-12-07T06:00:00Z-abc123',
        status: 'COMPLETED',
        completedAt: '2026-12-07T06:04:12Z',
        companiesScanned: 4812,
        insertedCount: 62,
        updatedCount: 22,
        deduplicatedCount: 4,
        rejectedValidationCount: 0,
      },
      items: [],
      totalCount: 1,
      page: 0,
      size: 5,
      hasMore: false,
    });

    renderPage();

    expect(await screen.findByText('COMPLETED')).toBeInTheDocument();
    expect(screen.getByText('scan-2026-12-07T06:00:00Z-abc123')).toBeInTheDocument();
    expect(screen.getByText('84')).toBeInTheDocument();
    expect(screen.getByText('62')).toBeInTheDocument();
    expect(screen.getByText('22')).toBeInTheDocument();
    expect(screen.getByText('4812')).toBeInTheDocument();
  });

  it('generates and revokes scoped browser extension tokens cleanly', async () => {
    const activeSession = {
      jti: 'ext-jti-1234567890abcdef',
      label: 'Work Laptop Chrome',
      issuedAt: '2026-12-08T00:00:00Z',
      expiresAt: '2026-12-08T01:00:00Z',
      revoked: false,
      revokedAt: null,
      active: true,
    };

    applyProfileApi.mintExtensionToken.mockResolvedValue({
      token: 'eyJhbGciOiJIUzI1NiJ9.ext-payload.sig',
      jti: activeSession.jti,
      label: activeSession.label,
      audience: 'hirelens-extension',
      scope: 'apply:extension',
      issuedAt: activeSession.issuedAt,
      expiresAt: activeSession.expiresAt,
      expiresInSeconds: 3600,
    });
    applyProfileApi.listExtensionTokens.mockResolvedValue({ items: [activeSession] });
    applyProfileApi.revokeExtensionToken.mockResolvedValue(null);

    renderPage();

    expect(await screen.findByText('Browser Extension Connection')).toBeInTheDocument();
    expect(await screen.findByText('Work Laptop Chrome')).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText('Extension session label'), {
      target: { value: 'Work Laptop Chrome' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Generate Extension Token' }));

    await waitFor(() =>
      expect(applyProfileApi.mintExtensionToken).toHaveBeenCalledWith('Work Laptop Chrome')
    );
    expect(await screen.findByLabelText('Generated extension token')).toHaveValue(
      'eyJhbGciOiJIUzI1NiJ9.ext-payload.sig'
    );

    fireEvent.click(screen.getByRole('button', { name: 'Revoke' }));
    await waitFor(() =>
      expect(applyProfileApi.revokeExtensionToken).toHaveBeenCalledWith(activeSession.jti)
    );
  });
});
