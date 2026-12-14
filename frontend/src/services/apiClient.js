import { getAccessToken, notifyUnauthorized } from './tokenStorage.js';

const rawApiBaseUrl = import.meta.env.VITE_API_BASE_URL;
export const API_BASE_URL = (
  rawApiBaseUrl !== undefined ? rawApiBaseUrl : 'http://localhost:8080'
).replace(/\/+$/, '');

export class ApiError extends Error {
  constructor(message, { status, errorCode, correlationId, details } = {}) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.errorCode = errorCode;
    this.correlationId = correlationId;
    this.details = details;
  }
}

export async function apiRequest(path, options = {}) {
  const { skipAuth = false, skipUnauthorizedEvent = false, ...fetchOptions } = options;
  const url = `${API_BASE_URL}${path.startsWith('/') ? path : `/${path}`}`;
  const token = skipAuth ? null : getAccessToken();

  const response = await fetch(url, {
    ...fetchOptions,
    headers: {
      Accept: 'application/json',
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...(fetchOptions.body && !(fetchOptions.body instanceof FormData)
        ? { 'Content-Type': 'application/json' }
        : {}),
      ...fetchOptions.headers,
    },
  });

  const contentType = response.headers.get('content-type') || '';
  const isJson =
    contentType.includes('application/json') ||
    contentType.includes('application/problem+json');
  const payload = isJson ? await response.json() : null;

  if (!response.ok) {
    if (response.status === 401 && !skipUnauthorizedEvent) {
      notifyUnauthorized();
    }
    throw new ApiError(
      payload?.detail || payload?.title || `Request failed with status ${response.status}`,
      {
        status: response.status,
        errorCode: payload?.errorCode,
        correlationId: payload?.correlationId || response.headers.get('X-Correlation-Id'),
        details: payload,
      }
    );
  }

  return payload;
}
