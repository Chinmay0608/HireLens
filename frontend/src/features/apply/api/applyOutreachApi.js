import { API_BASE_URL, apiRequest } from '../../../services/apiClient.js';
import { getAccessToken } from '../../../services/tokenStorage.js';

export function autoPrepareOutreachBatch(payload = {}) {
  return apiRequest('/api/v1/apply/outreach/auto-prepare', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function extractOutreachContacts(postText) {
  return apiRequest('/api/v1/apply/outreach/extract', {
    method: 'POST',
    body: JSON.stringify({ postText }),
  });
}

export function listOutreachLeads() {
  return apiRequest('/api/v1/apply/outreach/leads');
}

export function generateOutreachDraft(payload) {
  return apiRequest('/api/v1/apply/outreach/generate', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function listOutreachDrafts(status = null) {
  const qs = status ? `?status=${encodeURIComponent(status)}` : '';
  return apiRequest(`/api/v1/apply/outreach${qs}`);
}

export function updateOutreachDraft(id, payload) {
  return apiRequest(`/api/v1/apply/outreach/${encodeURIComponent(id)}`, {
    method: 'PATCH',
    body: JSON.stringify(payload),
  });
}

export function updateOutreachStatus(id, status) {
  return apiRequest(`/api/v1/apply/outreach/${encodeURIComponent(id)}/status`, {
    method: 'POST',
    body: JSON.stringify({ status }),
  });
}

export function deleteOutreachDraft(id) {
  return apiRequest(`/api/v1/apply/outreach/${encodeURIComponent(id)}`, {
    method: 'DELETE',
  });
}

export async function downloadOutreachResumePdf(id, fallbackFilename = 'Chinmay_Maheshwari_Resume.pdf') {
  const token = getAccessToken();
  const url = `${API_BASE_URL}/api/v1/apply/outreach/${encodeURIComponent(id)}/resume-file`;
  const response = await fetch(url, {
    headers: token ? { Authorization: `Bearer ${token}` } : {},
  });
  if (!response.ok) {
    throw new Error(`Could not download attached resume (HTTP ${response.status}).`);
  }
  const blob = await response.blob();
  const objectUrl = URL.createObjectURL(blob);
  try {
    const link = document.createElement('a');
    link.href = objectUrl;
    link.download = fallbackFilename || 'resume.pdf';
    document.body.appendChild(link);
    link.click();
    link.remove();
  } finally {
    URL.revokeObjectURL(objectUrl);
  }
}
