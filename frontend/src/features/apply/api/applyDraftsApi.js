import { API_BASE_URL, ApiError, apiRequest } from '../../../services/apiClient.js';
import { getAccessToken, notifyUnauthorized } from '../../../services/tokenStorage.js';

export function createApplicationDraft({
  jobId,
  resumeId,
  fixerSessionId = null,
  sourceType = 'ORIGINAL_IMMUTABLE',
}) {
  return apiRequest('/api/v1/apply/drafts', {
    method: 'POST',
    body: JSON.stringify({
      jobId,
      resumeId,
      fixerSessionId: fixerSessionId || null,
      sourceType,
    }),
  });
}

export function listApplicationDrafts({ page = 0, size = 20, status = '' } = {}) {
  const params = new URLSearchParams();
  if (page > 0) params.set('page', String(page));
  if (size !== 20) params.set('size', String(size));
  if (status) params.set('status', status);
  const qs = params.toString();
  return apiRequest(`/api/v1/apply/drafts${qs ? `?${qs}` : ''}`);
}

export function getApplicationDraft(draftId) {
  return apiRequest(`/api/v1/apply/drafts/${encodeURIComponent(draftId)}`);
}

export function updateApplicationDraftResume(
  draftId,
  { resumeId, fixerSessionId = null, sourceType = 'ORIGINAL_IMMUTABLE' }
) {
  return apiRequest(`/api/v1/apply/drafts/${encodeURIComponent(draftId)}/resume`, {
    method: 'PATCH',
    body: JSON.stringify({
      resumeId,
      fixerSessionId: fixerSessionId || null,
      sourceType,
    }),
  });
}

export async function downloadDraftBoundResume(draftId, fallbackFilename = 'resume.pdf') {
  const url = `${API_BASE_URL}/api/v1/apply/drafts/${encodeURIComponent(draftId)}/resume-file`;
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
      payload?.detail || payload?.title || `Download failed with status ${response.status}`,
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
  const fileName = match?.[1] || fallbackFilename;
  const artifactSha256 = response.headers.get('x-artifact-sha256') || null;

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

  return { fileName, size: blob.size, artifactSha256 };
}

export function analyzeDraftQuestions(draftId, questions) {
  return apiRequest(`/api/v1/apply/drafts/${encodeURIComponent(draftId)}/questions/analyze`, {
    method: 'POST',
    body: JSON.stringify({ questions }),
  });
}

export function draftAiAnswers(draftId, questionIds = null) {
  return apiRequest(`/api/v1/apply/drafts/${encodeURIComponent(draftId)}/questions/draft-ai`, {
    method: 'POST',
    body: JSON.stringify(questionIds ? { questionIds } : {}),
  });
}

export function updateDraftAnswers(draftId, { answers, saveVerifiedToAnswerBank = false }) {
  return apiRequest(`/api/v1/apply/drafts/${encodeURIComponent(draftId)}/answers`, {
    method: 'PATCH',
    body: JSON.stringify({ answers, saveVerifiedToAnswerBank }),
  });
}

export function approveDraft(
  draftId,
  { expectedVersion, expectedContentHash, confirmAllReviewed }
) {
  return apiRequest(`/api/v1/apply/drafts/${encodeURIComponent(draftId)}/approve`, {
    method: 'POST',
    body: JSON.stringify({
      expectedVersion,
      expectedContentHash,
      confirmAllReviewed: Boolean(confirmAllReviewed),
    }),
  });
}

export function revokeDraftApproval(draftId, { reason = '' } = {}) {
  return apiRequest(`/api/v1/apply/drafts/${encodeURIComponent(draftId)}/revoke-approval`, {
    method: 'POST',
    body: JSON.stringify({ reason }),
  });
}

export function startDraftSubmission(draftId, { expectedVersion, approvalTokenId }) {
  return apiRequest(`/api/v1/apply/drafts/${encodeURIComponent(draftId)}/submission/start`, {
    method: 'POST',
    body: JSON.stringify({ expectedVersion, approvalTokenId }),
  });
}

export function confirmDraftSubmission(
  draftId,
  {
    approvalTokenId,
    channel = 'MANUAL_PORTAL_CONFIRMED',
    confirmationUrl = '',
    confirmationCode = '',
    confirmationTextSnippet,
  }
) {
  return apiRequest(`/api/v1/apply/drafts/${encodeURIComponent(draftId)}/submission/confirm`, {
    method: 'POST',
    body: JSON.stringify({
      approvalTokenId,
      channel,
      confirmationUrl: confirmationUrl || null,
      confirmationCode: confirmationCode || null,
      confirmationTextSnippet,
    }),
  });
}

export function recordSubmissionOutcome(draftId, { outcomeType, reason }) {
  return apiRequest(`/api/v1/apply/drafts/${encodeURIComponent(draftId)}/submission/outcome`, {
    method: 'POST',
    body: JSON.stringify({ outcomeType, reason }),
  });
}

export function getDraftReceipt(draftId) {
  return apiRequest(`/api/v1/apply/drafts/${encodeURIComponent(draftId)}/receipt`);
}

export function listDraftAuditEvents(draftId) {
  return apiRequest(`/api/v1/apply/drafts/${encodeURIComponent(draftId)}/audit`);
}
