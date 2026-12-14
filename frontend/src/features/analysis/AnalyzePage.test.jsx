import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { AnalyzePage } from './AnalyzePage.jsx';
import * as resumeApi from '../upload/api/resumeApi.js';
import * as analysisApi from './api/analysisApi.js';
import { ApiError } from '../../services/apiClient.js';

vi.mock('../upload/api/resumeApi.js', () => ({
  listResumes: vi.fn(),
}));

vi.mock('./api/analysisApi.js', () => ({
  createMultiAgentAnalysis: vi.fn(),
  getAnalysis: vi.fn(),
  getAnalysisStatus: vi.fn(),
  listAnalyses: vi.fn(),
  buildAnalysisStreamUrl: vi.fn((id) => `http://localhost:8080/api/v1/analyses/${id}/stream`),
}));

const SAMPLE_PROVISIONAL_ANALYSIS = {
  id: '6751c0000000000000000099',
  resumeId: '6751a0000000000000000001',
  resumeFileName: 'alex_mercer_fixture.pdf',
  resumeDeleted: false,
  jobTitle: 'Senior Backend Engineer',
  jobDescription: 'We need a Senior Backend Engineer with Java 21, Spring Boot 3, and MongoDB experience.',
  executionMode: 'MULTI_AGENT',
  analysisStatus: 'PROVISIONAL',
  createdAt: '2026-12-01T19:00:00Z',
  completedAt: '2026-12-01T19:00:12Z',
  agentExecutions: {
    ATS_GATEKEEPER: { agentType: 'ATS_GATEKEEPER', status: 'COMPLETED', critical: true, score: 86, verdict: 'STRONG_MATCH', confidenceScore: 88, durationMs: 3100 },
    RECRUITER: { agentType: 'RECRUITER', status: 'COMPLETED', critical: false, score: 84, verdict: 'STRONG_MATCH', confidenceScore: 85, durationMs: 2800 },
    HIRING_MANAGER: { agentType: 'HIRING_MANAGER', status: 'COMPLETED', critical: true, score: 85, verdict: 'STRONG_MATCH', confidenceScore: 86, durationMs: 3200 },
    TECHNICAL_LEAD: { agentType: 'TECHNICAL_LEAD', status: 'FAILED', critical: true, score: null, errorCode: 'AI_TIMEOUT', errorMessage: 'TECHNICAL_LEAD exceeded execution timeout.' },
    COMPETITIVE_BENCHMARK: { agentType: 'COMPETITIVE_BENCHMARK', status: 'COMPLETED', critical: false, score: 78, verdict: 'GOOD_MATCH', confidenceScore: 79, durationMs: 2900 },
    CEO: { agentType: 'CEO', status: 'COMPLETED', critical: false, score: 80, verdict: 'STRONG_MATCH', confidenceScore: 81, durationMs: 2700 },
    HR: { agentType: 'HR', status: 'COMPLETED', critical: false, score: 88, verdict: 'STRONG_MATCH', confidenceScore: 86, durationMs: 2600 },
  },
  agentReports: {
    RECRUITER: {
      overallFitScore: 84,
      verdict: 'STRONG_MATCH',
      confidenceScore: 85,
      evaluationExplanation: 'Strong first-impression clarity for Java backend screening.',
      keyStrengths: ['Clear Java 21 REST API bullets'],
      keyConcernsAndGaps: ['Add throughput metrics if verified'],
      resumeEvidence: [{ claim: 'Java 21 APIs', resumeExcerpt: 'Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB', sectionHint: 'EXPERIENCE' }],
      missingOrInsufficientEvidence: ['Requests per second'],
      actionableRecommendations: ['Quantify API latency'],
    },
  },
  finalHiringReport: {
    weightedScore: 84,
    fitClassification: 'STRONG_MATCH',
    classificationCapReason: null,
    provisional: true,
    provisionalReason: 'Marked PROVISIONAL because critical reviewer(s) were unavailable: Technical Lead.',
    quorumMet: true,
    minimumQuorumRequired: 5,
    succeededAgentCount: 6,
    failedAgentCount: 1,
    missingAgents: ['TECHNICAL_LEAD'],
    missingCriticalAgents: ['TECHNICAL_LEAD'],
    aggregateConfidenceScore: 70,
    scoringBreakdown: {
      configuredWeights: { HIRING_MANAGER: 22, TECHNICAL_LEAD: 22, ATS_GATEKEEPER: 18, RECRUITER: 12, COMPETITIVE_BENCHMARK: 12, CEO: 8, HR: 6 },
      effectiveWeightsUsed: { HIRING_MANAGER: 0.2821, ATS_GATEKEEPER: 0.2308, RECRUITER: 0.1538, COMPETITIVE_BENCHMARK: 0.1538, CEO: 0.1026, HR: 0.0769 },
      weightsRenormalized: true,
      atsStructuralScore: 100,
      atsSemanticScore: 78,
      atsCompositeScore: 86,
      agentScoresIncluded: { HIRING_MANAGER: 85, ATS_GATEKEEPER: 86, RECRUITER: 84, COMPETITIVE_BENCHMARK: 78, CEO: 80, HR: 88 },
    },
    majorDisagreements: [],
    topStrengths: ['Strong Java 21 and Spring Boot alignment'],
    topConcernsAndGaps: ['Technical Lead review unavailable'],
    prioritizedRecommendations: ['Re-run once Technical Lead succeeds'],
    executiveSummary: 'PROVISIONAL assessment (84/100, STRONG MATCH) based on 6/7 reviewers — missing critical reviewer(s): Technical Lead.',
  },
};

function renderPage(initialEntry = '/analyze') {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={[initialEntry]}>
        <Routes>
          <Route path="/analyze" element={<AnalyzePage />} />
          <Route path="/analyses/:id" element={<AnalyzePage />} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>
  );
}

describe('AnalyzePage (Phase 5 Multi-Agent)', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    resumeApi.listResumes.mockResolvedValue({
      totalCount: 1,
      items: [
        {
          id: '6751a0000000000000000001',
          originalFileName: 'alex_mercer_fixture.pdf',
          documentType: 'PDF',
          structuralScore: 100,
        },
      ],
    });
    analysisApi.listAnalyses.mockResolvedValue({ totalCount: 0, items: [] });
  });

  it('validates minimum job description length before calling backend', async () => {
    renderPage();
    await screen.findByDisplayValue(/alex_mercer_fixture\.pdf/);

    fireEvent.change(screen.getByLabelText(/Job Description/i), {
      target: { value: 'Too short JD' },
    });
    fireEvent.click(screen.getByRole('button', { name: /Analyze Resume/i }));

    expect(await screen.findByRole('alert')).toHaveTextContent('at least 50 characters');
    expect(analysisApi.createMultiAgentAnalysis).not.toHaveBeenCalled();
  });

  it('launches 7-agent analysis, tracks progress via polling fallback, and renders provisional warning and agent details', async () => {
    const pendingAccepted = {
      ...SAMPLE_PROVISIONAL_ANALYSIS,
      analysisStatus: 'PENDING',
      finalHiringReport: null,
      agentExecutions: {
        ATS_GATEKEEPER: { agentType: 'ATS_GATEKEEPER', status: 'PENDING', critical: true },
        RECRUITER: { agentType: 'RECRUITER', status: 'PENDING', critical: false },
        HIRING_MANAGER: { agentType: 'HIRING_MANAGER', status: 'PENDING', critical: true },
        TECHNICAL_LEAD: { agentType: 'TECHNICAL_LEAD', status: 'PENDING', critical: true },
        COMPETITIVE_BENCHMARK: { agentType: 'COMPETITIVE_BENCHMARK', status: 'PENDING', critical: false },
        CEO: { agentType: 'CEO', status: 'PENDING', critical: false },
        HR: { agentType: 'HR', status: 'PENDING', critical: false },
      },
    };

    analysisApi.createMultiAgentAnalysis.mockResolvedValue(pendingAccepted);
    analysisApi.getAnalysisStatus.mockResolvedValue({
      id: SAMPLE_PROVISIONAL_ANALYSIS.id,
      analysisStatus: 'PROVISIONAL',
      terminal: true,
      lastEventSequence: 16,
      agentExecutions: SAMPLE_PROVISIONAL_ANALYSIS.agentExecutions,
    });
    analysisApi.getAnalysis.mockResolvedValue(SAMPLE_PROVISIONAL_ANALYSIS);

    renderPage();
    await screen.findByDisplayValue(/alex_mercer_fixture\.pdf/);

    fireEvent.change(screen.getByLabelText(/Job Title/i), {
      target: { value: 'Senior Backend Engineer' },
    });
    fireEvent.change(screen.getByLabelText(/Job Description/i), {
      target: {
        value:
          'We need a Senior Backend Engineer experienced with Java 21, Spring Boot 3, MongoDB Atlas, and REST APIs.',
      },
    });

    fireEvent.click(screen.getByRole('button', { name: /Analyze Resume/i }));

    expect(
      await screen.findByText(/Provisional Result — Critical Reviewer Unavailable/i)
    ).toBeInTheDocument();
    expect(screen.getAllByText('84').length).toBeGreaterThanOrEqual(1);
    expect(screen.getByText('6 / 7')).toBeInTheDocument();

    // Switch to Recruiter tab and inspect grounded evidence
    fireEvent.click(screen.getByRole('tab', { name: /Recruiter/i }));
    expect(
      await screen.findByText(/Strong first-impression clarity for Java backend screening/)
    ).toBeInTheDocument();

    // Switch to failed Technical Lead tab and inspect error message
    fireEvent.click(screen.getByRole('tab', { name: /Technical Lead/i }));
    expect(
      await screen.findByText(/TECHNICAL_LEAD failed during execution \(AI_TIMEOUT\)/)
    ).toBeInTheDocument();
  });

  it('displays RFC 7807 backend error when multi-agent submission fails', async () => {
    analysisApi.createMultiAgentAnalysis.mockRejectedValue(
      new ApiError('Resume not found for id: 6751a0000000000000000001', {
        status: 404,
        errorCode: 'RESOURCE_NOT_FOUND',
        correlationId: 'corr-ma-404',
      })
    );

    renderPage();
    await screen.findByDisplayValue(/alex_mercer_fixture\.pdf/);

    fireEvent.change(screen.getByLabelText(/Job Description/i), {
      target: {
        value:
          'Seeking a Senior Backend Engineer with Java 21, Spring Boot 3, MongoDB, and distributed API design skills.',
      },
    });
    fireEvent.click(screen.getByRole('button', { name: /Analyze Resume/i }));

    await waitFor(() => {
      expect(screen.getByText('Analysis failed')).toBeInTheDocument();
      expect(screen.getByText(/corr-ma-404/)).toBeInTheDocument();
    });
  });

  it('displays explicit FAILED state with failure reason and retry action for reaped analyses', async () => {
    const reapedAnalysis = {
      id: '6751c00000000000000000aa',
      resumeId: '6751a0000000000000000001',
      resumeFileName: 'alex_mercer_fixture.pdf',
      resumeDeleted: false,
      jobTitle: 'Platform Engineer',
      jobDescription:
        'Seeking a Platform Engineer with Java 21, Spring Boot 3, MongoDB Atlas, and production reliability skills.',
      seniorityLevel: 'SENIOR',
      executionMode: 'MULTI_AGENT',
      analysisStatus: 'FAILED',
      failureReason:
        'Analysis stalled or was interrupted by a server restart after exceeding the inactivity timeout. Please start a new analysis.',
      finalHiringReport: null,
      atsGatekeeperReport: null,
      createdAt: '2026-12-03T10:00:00Z',
      completedAt: '2026-12-03T10:11:00Z',
      agentExecutions: {
        ATS_GATEKEEPER: { agentType: 'ATS_GATEKEEPER', status: 'RUNNING', critical: true },
        RECRUITER: { agentType: 'RECRUITER', status: 'PENDING', critical: false },
      },
    };

    analysisApi.getAnalysis.mockResolvedValue(reapedAnalysis);
    analysisApi.createMultiAgentAnalysis.mockResolvedValue({
      ...reapedAnalysis,
      id: '6751c00000000000000000bb',
      analysisStatus: 'PENDING',
      failureReason: null,
    });
    analysisApi.getAnalysisStatus.mockResolvedValue({
      id: '6751c00000000000000000bb',
      analysisStatus: 'PENDING',
      terminal: false,
      lastEventSequence: 1,
      agentExecutions: reapedAnalysis.agentExecutions,
    });

    renderPage(`/analyses/${reapedAnalysis.id}`);

    expect(await screen.findByText('Analysis Did Not Complete')).toBeInTheDocument();
    expect(screen.getByText(/exceeding the inactivity timeout/i)).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /Retry Analysis/i }));

    await waitFor(() => {
      expect(analysisApi.createMultiAgentAnalysis).toHaveBeenCalledTimes(1);
      expect(analysisApi.createMultiAgentAnalysis.mock.calls[0][0]).toEqual({
        resumeId: '6751a0000000000000000001',
        jobTitle: 'Platform Engineer',
        jobDescription: reapedAnalysis.jobDescription,
        seniorityLevel: 'SENIOR',
      });
    });
  });

  it('does not render an incomplete failed analysis as a successful ATS report', async () => {
    const partiallyFailedAnalysis = {
      id: '6751c00000000000000000cc',
      resumeId: '6751a0000000000000000001',
      resumeFileName: 'alex_mercer_fixture.pdf',
      resumeDeleted: false,
      jobTitle: 'Backend Engineer',
      jobDescription:
        'Backend Engineer role working with Java 21, Spring Boot, distributed systems, and MongoDB.',
      executionMode: 'MULTI_AGENT',
      analysisStatus: 'FAILED',
      failureReason: 'Orchestration failed after ATS Gatekeeper finished.',
      finalHiringReport: null,
      atsGatekeeperReport: {
        overallAssessment: {
          alignmentScore: 88,
          verdict: 'STRONG_MATCH',
          summary: 'Should not render as successful ATS report when analysis FAILED.',
        },
      },
      createdAt: '2026-12-03T10:00:00Z',
      completedAt: '2026-12-03T10:01:00Z',
    };

    analysisApi.getAnalysis.mockResolvedValue(partiallyFailedAnalysis);

    renderPage(`/analyses/${partiallyFailedAnalysis.id}`);

    expect(await screen.findByText('Analysis Did Not Complete')).toBeInTheDocument();
    expect(screen.getByText(/Orchestration failed after ATS Gatekeeper finished/i)).toBeInTheDocument();
    expect(
      screen.queryByText(/Should not render as successful ATS report/i)
    ).not.toBeInTheDocument();
  });
});
