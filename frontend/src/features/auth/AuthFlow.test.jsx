import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AuthProvider } from './AuthContext.jsx';
import { ProtectedRoute } from './ProtectedRoute.jsx';
import { LoginPage } from './LoginPage.jsx';
import { RegisterPage } from './RegisterPage.jsx';
import { Header } from '../../components/layout/Header.jsx';
import { apiRequest } from '../../services/apiClient.js';
import { clearAccessToken, getAccessToken, setAccessToken } from '../../services/tokenStorage.js';

function jsonResponse(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      'content-type': status >= 400 ? 'application/problem+json' : 'application/json',
    },
  });
}

function renderAuthApp(initialEntries = ['/']) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });

  const view = render(
    <QueryClientProvider client={queryClient}>
      <AuthProvider>
        <MemoryRouter initialEntries={initialEntries}>
          <Header />
          <Routes>
            <Route path="/login" element={<LoginPage />} />
            <Route path="/register" element={<RegisterPage />} />
            <Route element={<ProtectedRoute />}>
              <Route path="/" element={<div>Protected Resumes Workspace</div>} />
            </Route>
          </Routes>
        </MemoryRouter>
      </AuthProvider>
    </QueryClientProvider>
  );

  return { ...view, queryClient };
}

describe('Frontend Authentication Flow (Milestone 7A.1)', () => {
  beforeEach(() => {
    clearAccessToken();
    vi.restoreAllMocks();
  });

  afterEach(() => {
    clearAccessToken();
    vi.restoreAllMocks();
  });

  it('redirects unauthenticated users to /login when JWT auth is enabled, logs in, and calls POST /api/v1/auth/logout on sign out', async () => {
    const logoutCalls = [];
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (url, init) => {
      const target = String(url);
      if (target.endsWith('/api/v1/auth/config')) {
        return jsonResponse({ authEnabled: true, mode: 'JWT' });
      }
      if (target.endsWith('/api/v1/auth/logout') && init?.method === 'POST') {
        logoutCalls.push(init?.headers?.Authorization || init?.headers?.authorization || null);
        return new Response(null, { status: 204 });
      }
      if (target.endsWith('/api/v1/auth/login') && init?.method === 'POST') {
        const body = JSON.parse(init.body);
        if (body.password === 'ValidPass!2026') {
          return jsonResponse({
            accessToken: 'jwt-token-alice',
            tokenType: 'Bearer',
            expiresInSeconds: 3600,
            user: { id: 'u-1', email: 'alice@example.com', displayName: 'Alice Dev' },
          });
        }
        return jsonResponse(
          { title: 'Unauthorized', detail: 'Invalid email or password.', errorCode: 'UNAUTHORIZED' },
          401
        );
      }
      return jsonResponse({}, 404);
    });

    const { queryClient } = renderAuthApp(['/']);

    // Redirected to /login
    expect(await screen.findByText(/Sign in to your workspace/i)).toBeInTheDocument();

    // Wrong password displays RFC 7807 error
    fireEvent.change(screen.getByLabelText(/Email address/i), {
      target: { value: 'alice@example.com' },
    });
    fireEvent.change(screen.getByLabelText(/^Password$/i), {
      target: { value: 'WrongPass' },
    });
    fireEvent.click(screen.getByRole('button', { name: /Sign In/i }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Invalid email or password.');
    expect(getAccessToken()).toBeNull();

    // Valid password logs in, stores token, and renders protected route
    fireEvent.change(screen.getByLabelText(/^Password$/i), {
      target: { value: 'ValidPass!2026' },
    });
    fireEvent.click(screen.getByRole('button', { name: /Sign In/i }));

    expect(await screen.findByText('Protected Resumes Workspace')).toBeInTheDocument();
    expect(getAccessToken()).toBe('jwt-token-alice');
    expect(screen.getByText('Alice Dev')).toBeInTheDocument();

    // Seed cache and verify Sign Out revokes token server-side and clears token + QueryClient cache
    queryClient.setQueryData(['resumes'], { items: [{ id: 'r1' }] });
    fireEvent.click(screen.getByRole('button', { name: /Sign Out/i }));

    expect(await screen.findByText(/Sign in to your workspace/i)).toBeInTheDocument();
    expect(logoutCalls).toEqual(['Bearer jwt-token-alice']);
    expect(getAccessToken()).toBeNull();
    expect(queryClient.getQueryData(['resumes'])).toBeUndefined();
  });

  it('validates registration form and registers new user', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (url, init) => {
      const target = String(url);
      if (target.endsWith('/api/v1/auth/config')) {
        return jsonResponse({ authEnabled: true, mode: 'JWT' });
      }
      if (target.endsWith('/api/v1/auth/register') && init?.method === 'POST') {
        return jsonResponse(
          {
            accessToken: 'jwt-token-newuser',
            tokenType: 'Bearer',
            expiresInSeconds: 3600,
            user: { id: 'u-2', email: 'newuser@example.com', displayName: 'New User' },
          },
          201
        );
      }
      return jsonResponse({}, 404);
    });

    renderAuthApp(['/register']);

    expect(await screen.findByText(/Create your HireLens account/i)).toBeInTheDocument();

    // Short password rejected client-side
    fireEvent.change(screen.getByLabelText(/Email address/i), {
      target: { value: 'newuser@example.com' },
    });
    fireEvent.change(screen.getByLabelText(/^Password/i), {
      target: { value: 'short' },
    });
    fireEvent.change(screen.getByLabelText(/Confirm password/i), {
      target: { value: 'short' },
    });
    fireEvent.click(screen.getByRole('button', { name: /Create Account/i }));

    expect(await screen.findByRole('alert')).toHaveTextContent('at least 8 characters');

    // Valid registration
    fireEvent.change(screen.getByLabelText(/Full name/i), {
      target: { value: 'New User' },
    });
    fireEvent.change(screen.getByLabelText(/^Password/i), {
      target: { value: 'SecurePass!2026' },
    });
    fireEvent.change(screen.getByLabelText(/Confirm password/i), {
      target: { value: 'SecurePass!2026' },
    });
    fireEvent.click(screen.getByRole('button', { name: /Create Account/i }));

    expect(await screen.findByText('Protected Resumes Workspace')).toBeInTheDocument();
    expect(getAccessToken()).toBe('jwt-token-newuser');
  });

  it('injects Authorization Bearer header in apiRequest and clears token on 401', async () => {
    setAccessToken('stored-jwt-123');

    const fetchSpy = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      jsonResponse({ totalCount: 0, items: [] }, 200)
    );

    await apiRequest('/api/v1/resumes');
    expect(fetchSpy).toHaveBeenCalledWith(
      expect.stringContaining('/api/v1/resumes'),
      expect.objectContaining({
        headers: expect.objectContaining({
          Authorization: 'Bearer stored-jwt-123',
        }),
      })
    );

    fetchSpy.mockResolvedValueOnce(
      jsonResponse({ detail: 'Token expired.', errorCode: 'UNAUTHORIZED' }, 401)
    );

    await expect(apiRequest('/api/v1/resumes')).rejects.toThrow('Token expired.');
    expect(getAccessToken()).toBeNull();
  });

  it('allows direct access in local single-user development mode without login', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (url) => {
      const target = String(url);
      if (target.endsWith('/api/v1/auth/config')) {
        return jsonResponse({ authEnabled: false, mode: 'LOCAL_SINGLE_USER' });
      }
      if (target.endsWith('/api/v1/auth/me')) {
        return jsonResponse({
          id: 'local-default-user',
          email: 'local-default-user@local.dev',
          displayName: 'Local Dev User',
        });
      }
      return jsonResponse({}, 404);
    });

    renderAuthApp(['/']);

    expect(await screen.findByText('Protected Resumes Workspace')).toBeInTheDocument();
    await waitFor(() => {
      expect(screen.getByText('Local Dev Mode')).toBeInTheDocument();
    });
  });
});
