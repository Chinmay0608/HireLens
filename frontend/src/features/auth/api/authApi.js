import { apiRequest } from '../../../services/apiClient.js';

export function getAuthConfig() {
  return apiRequest('/api/v1/auth/config', {
    skipAuth: true,
    skipUnauthorizedEvent: true,
  });
}

export function registerUser({ email, password, displayName }) {
  return apiRequest('/api/v1/auth/register', {
    method: 'POST',
    body: JSON.stringify({ email, password, displayName }),
    skipAuth: true,
    skipUnauthorizedEvent: true,
  });
}

export function loginUser({ email, password }) {
  return apiRequest('/api/v1/auth/login', {
    method: 'POST',
    body: JSON.stringify({ email, password }),
    skipAuth: true,
    skipUnauthorizedEvent: true,
  });
}

export function getCurrentUser() {
  return apiRequest('/api/v1/auth/me');
}

export function logoutUser() {
  return apiRequest('/api/v1/auth/logout', {
    method: 'POST',
    skipUnauthorizedEvent: true,
  });
}
