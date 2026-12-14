import { API_BASE_URL, ApiError, apiRequest } from '../../../services/apiClient.js';
import { getAccessToken, notifyUnauthorized } from '../../../services/tokenStorage.js';

export function createFixerSession(analysisId) {
  return apiRequest('/api/v1/fixer/sessions', {
    method: 'POST',
    body: JSON.stringify({ analysisId }),
  });
}

export function listFixerSessions(analysisId, { page = 0, size = 20 } = {}) {
  const params = new URLSearchParams();
  if (analysisId) params.set('analysisId', analysisId);
  if (page > 0) params.set('page', String(page));
  if (size !== 20) params.set('size', String(size));
  const qs = params.toString();
  return apiRequest(`/api/v1/fixer/sessions${qs ? `?${qs}` : ''}`);
}

export function getFixerSession(sessionId) {
  return apiRequest(`/api/v1/fixer/sessions/${encodeURIComponent(sessionId)}`);
}

export function approveSuggestion(sessionId, suggestionId) {
  return apiRequest(
    `/api/v1/fixer/sessions/${encodeURIComponent(sessionId)}/suggestions/${encodeURIComponent(suggestionId)}/approve`,
    { method: 'POST' }
  );
}

export function rejectSuggestion(sessionId, suggestionId) {
  return apiRequest(
    `/api/v1/fixer/sessions/${encodeURIComponent(sessionId)}/suggestions/${encodeURIComponent(suggestionId)}/reject`,
    { method: 'POST' }
  );
}

export function updateSuggestion(sessionId, suggestionId, { updatedText, approve = false }) {
  return apiRequest(
    `/api/v1/fixer/sessions/${encodeURIComponent(sessionId)}/suggestions/${encodeURIComponent(suggestionId)}`,
    {
      method: 'PATCH',
      body: JSON.stringify({ updatedText, approve }),
    }
  );
}

export function previewFixerSession(sessionId, mode) {
  const qs = mode ? `?mode=${encodeURIComponent(mode)}` : '';
  return apiRequest(`/api/v1/fixer/sessions/${encodeURIComponent(sessionId)}/preview${qs}`);
}

export async function exportFixerResume(sessionId, format, mode) {
  const normalized = format === 'docx' ? 'docx' : format === 'original' ? 'original' : 'pdf';
  const qs = mode && normalized !== 'original' ? `?mode=${encodeURIComponent(mode)}` : '';
  const url = `${API_BASE_URL}/api/v1/fixer/sessions/${encodeURIComponent(sessionId)}/export/${normalized}${qs}`;
  const token = getAccessToken();
  const response = await fetch(url, {
    method: 'GET',
    headers: {
      Accept: '*/*',
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
    },
  });

  if (!response.ok) {
    if (response.status === 401) {
      notifyUnauthorized();
    }
    const contentType = response.headers.get('content-type') || '';
    const isJson =
      contentType.includes('application/json') ||
      contentType.includes('application/problem+json');
    const payload = isJson ? await response.json() : null;
    throw new ApiError(
      payload?.detail || payload?.title || `Export failed with status ${response.status}`,
      {
        status: response.status,
        errorCode: payload?.errorCode,
        correlationId: payload?.correlationId || response.headers.get('X-Correlation-Id'),
        details: payload,
      }
    );
  }

  const blob = await response.blob();
  const disposition = response.headers.get('content-disposition') || '';
  const match = disposition.match(/filename="?([^"]+)"?/i);
  const fileName = match?.[1] || `resume_optimized.${normalized === 'original' ? 'pdf' : normalized}`;

  if (typeof window !== 'undefined' && typeof URL.createObjectURL === 'function') {
    const objectUrl = URL.createObjectURL(blob);
    const anchor = document.createElement('a');
    anchor.href = objectUrl;
    anchor.download = fileName;
    document.body.appendChild(anchor);
    anchor.click();
    anchor.remove();
    URL.revokeObjectURL(objectUrl);
  }

  return { fileName, size: blob.size, format: normalized };
}

export function patchLatexResume(sessionId, latexSource) {
  return apiRequest(`/api/v1/fixer/sessions/${encodeURIComponent(sessionId)}/export/latex`, {
    method: 'POST',
    body: JSON.stringify({ latexSource }),
  });
}
