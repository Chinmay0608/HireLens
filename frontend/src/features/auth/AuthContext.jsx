import { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import {
  clearAccessToken,
  getAccessToken,
  setAccessToken,
  UNAUTHORIZED_EVENT,
} from '../../services/tokenStorage.js';
import {
  getAuthConfig,
  getCurrentUser,
  loginUser,
  logoutUser,
  registerUser,
} from './api/authApi.js';

const AuthContext = createContext(null);

export function AuthProvider({ children }) {
  const queryClient = useQueryClient();
  const [authEnabled, setAuthEnabled] = useState(true);
  const [authMode, setAuthMode] = useState('JWT');
  const [user, setUser] = useState(null);
  const [isLoading, setIsLoading] = useState(true);

  useEffect(() => {
    let active = true;

    async function bootstrapAuth() {
      try {
        const config = await getAuthConfig();
        if (!active) return;

        const enabled = Boolean(config?.authEnabled);
        setAuthEnabled(enabled);
        setAuthMode(config?.mode || (enabled ? 'JWT' : 'LOCAL_SINGLE_USER'));

        if (!enabled) {
          try {
            const localUser = await getCurrentUser();
            if (active) setUser(localUser);
          } catch {
            if (active) {
              setUser({
                id: 'local-default-user',
                email: 'local-default-user@local.dev',
                displayName: 'Local Dev User',
              });
            }
          }
          return;
        }

        const existingToken = getAccessToken();
        if (!existingToken) {
          setUser(null);
          return;
        }

        try {
          const profile = await getCurrentUser();
          if (active) setUser(profile);
        } catch {
          clearAccessToken();
          if (active) setUser(null);
        }
      } catch {
        // If backend is temporarily unreachable during bootstrap, fail closed for JWT mode
        if (active) {
          setAuthEnabled(true);
          setAuthMode('JWT');
          setUser(null);
        }
      } finally {
        if (active) setIsLoading(false);
      }
    }

    bootstrapAuth();

    return () => {
      active = false;
    };
  }, []);

  useEffect(() => {
    function handleUnauthorized() {
      clearAccessToken();
      setUser(null);
      queryClient.clear();
    }

    window.addEventListener(UNAUTHORIZED_EVENT, handleUnauthorized);
    return () => window.removeEventListener(UNAUTHORIZED_EVENT, handleUnauthorized);
  }, [queryClient]);

  const login = useCallback(
    async (credentials) => {
      const response = await loginUser(credentials);
      setAccessToken(response.accessToken);
      queryClient.clear();
      setUser(response.user);
      return response;
    },
    [queryClient]
  );

  const register = useCallback(
    async (payload) => {
      const response = await registerUser(payload);
      setAccessToken(response.accessToken);
      queryClient.clear();
      setUser(response.user);
      return response;
    },
    [queryClient]
  );

  const logout = useCallback(async () => {
    if (authEnabled && getAccessToken()) {
      try {
        await logoutUser();
      } catch {
        // Always clear client session state even if token already expired or network failed
      }
    }
    clearAccessToken();
    setUser(null);
    queryClient.clear();
  }, [authEnabled, queryClient]);

  const value = useMemo(
    () => ({
      authEnabled,
      authMode,
      user,
      isLoading,
      isAuthenticated: !authEnabled || Boolean(user),
      login,
      register,
      logout,
    }),
    [authEnabled, authMode, user, isLoading, login, register, logout]
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth() {
  const context = useContext(AuthContext);
  if (!context) {
    throw new Error('useAuth must be used within an AuthProvider.');
  }
  return context;
}
