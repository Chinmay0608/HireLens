import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { render, screen } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { HomePage } from './HomePage.jsx';
import * as healthApi from '../services/healthApi.js';
import * as authContext from '../features/auth/AuthContext.jsx';
import { ApiError } from '../services/apiClient.js';

vi.mock('../services/healthApi.js', () => ({
  fetchBackendHealth: vi.fn(),
}));

vi.mock('../features/auth/AuthContext.jsx', () => ({
  useAuth: vi.fn(),
}));

function renderStatusPage() {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={client}>
      <HomePage />
    </QueryClientProvider>
  );
}

describe('HomePage (/status)', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('renders live backend health, MongoDB readiness, JWT mode, and active 7+1 architecture without stale Phase 1 copy', async () => {
    authContext.useAuth.mockReturnValue({
      authEnabled: true,
      authMode: 'JWT',
      isLoading: false,
    });
    healthApi.fetchBackendHealth.mockResolvedValue({
      status: 'UP',
      service: 'hirelens-backend',
      database: { configured: true, status: 'UP' },
      timestamp: '2026-12-03T15:30:00Z',
    });

    renderStatusPage();

    expect(await screen.findByText('System Status & Architecture')).toBeInTheDocument();
    expect(await screen.findByText('JWT Protected')).toBeInTheDocument();
    expect(screen.getAllByText('UP')).toHaveLength(2);
    expect(screen.getByText('Active 7+1 Multi-Agent Architecture')).toBeInTheDocument();
    expect(screen.getByText('Resume Fixer')).toBeInTheDocument();

    // No stale Phase 1 text or internal Java version leaked
    expect(screen.queryByText(/Phase 1/i)).not.toBeInTheDocument();
    expect(screen.queryByText(/Scheduled for Phases/i)).not.toBeInTheDocument();
    expect(screen.queryByText(/Java undefined/i)).not.toBeInTheDocument();
  });

  it('renders HTTP 503 degraded database readiness and local dev mode accurately', async () => {
    authContext.useAuth.mockReturnValue({
      authEnabled: false,
      authMode: 'LOCAL_SINGLE_USER',
      isLoading: false,
    });
    healthApi.fetchBackendHealth.mockRejectedValue(
      new ApiError('Service Unavailable', {
        status: 503,
        details: {
          status: 'DOWN',
          service: 'hirelens-backend',
          database: { configured: true, status: 'DOWN' },
        },
      })
    );

    renderStatusPage();

    expect(await screen.findByText('DEGRADED (503)')).toBeInTheDocument();
    expect(screen.getByText('DOWN')).toBeInTheDocument();
    expect(screen.getByText('Local Dev Mode')).toBeInTheDocument();
    expect(
      screen.getByText(/readiness checks return HTTP 503/i)
    ).toBeInTheDocument();
  });
});
