import { apiRequest } from '../../../services/apiClient.js';

export function getApplyProfile() {
  return apiRequest('/api/v1/apply/profile');
}

export function upsertApplyProfile(payload) {
  return apiRequest('/api/v1/apply/profile', {
    method: 'PUT',
    body: JSON.stringify(payload),
  });
}

export function importResumeLinks(resumeId) {
  return apiRequest('/api/v1/apply/profile/import-resume-links', {
    method: 'POST',
    body: JSON.stringify({ resumeId }),
  });
}

export function listAnswerBank({ category = '', sensitivityLevel = '', page = 0, size = 20 } = {}) {
  const params = new URLSearchParams();
  if (category) params.set('category', category);
  if (sensitivityLevel) params.set('sensitivityLevel', sensitivityLevel);
  if (page > 0) params.set('page', String(page));
  if (size !== 20) params.set('size', String(size));
  const qs = params.toString();
  return apiRequest(`/api/v1/apply/answers${qs ? `?${qs}` : ''}`);
}

export function createAnswerBankEntry(payload) {
  return apiRequest('/api/v1/apply/answers', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function updateAnswerBankEntry(id, payload) {
  return apiRequest(`/api/v1/apply/answers/${encodeURIComponent(id)}`, {
    method: 'PATCH',
    body: JSON.stringify(payload),
  });
}

export function deleteAnswerBankEntry(id) {
  return apiRequest(`/api/v1/apply/answers/${encodeURIComponent(id)}`, {
    method: 'DELETE',
  });
}

export function listDiscoveryRuns({ page = 0, size = 5 } = {}) {
  const params = new URLSearchParams();
  if (page > 0) params.set('page', String(page));
  if (size !== 10) params.set('size', String(size));
  const qs = params.toString();
  return apiRequest(`/api/v1/apply/discovery/runs${qs ? `?${qs}` : ''}`);
}

export function mintExtensionToken(label = 'Chrome Extension') {
  return apiRequest('/api/v1/auth/extension-token', {
    method: 'POST',
    body: JSON.stringify({ label }),
  });
}

export function listExtensionTokens() {
  return apiRequest('/api/v1/auth/extension-tokens');
}

export function revokeExtensionToken(jti) {
  return apiRequest(`/api/v1/auth/extension-token/${encodeURIComponent(jti)}`, {
    method: 'DELETE',
  });
}
