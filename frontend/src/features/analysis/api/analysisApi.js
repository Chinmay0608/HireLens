import { API_BASE_URL, apiRequest } from '../../../services/apiClient.js';

export function createAnalysis({ resumeId, jobTitle, jobDescription }) {
  return apiRequest('/api/v1/analyses', {
    method: 'POST',
    body: JSON.stringify({
      resumeId,
      jobTitle: jobTitle?.trim() || null,
      jobDescription,
    }),
  });
}

export function createMultiAgentAnalysis({
  resumeId,
  jobTitle,
  jobDescription,
  seniorityLevel,
}) {
  return apiRequest('/api/v1/analyses/multi-agent', {
    method: 'POST',
    body: JSON.stringify({
      resumeId,
      jobTitle: jobTitle?.trim() || null,
      jobDescription,
      seniorityLevel: seniorityLevel || null,
    }),
  });
}

export function getAnalysis(id) {
  return apiRequest(`/api/v1/analyses/${encodeURIComponent(id)}`);
}

export function getAnalysisStatus(id) {
  return apiRequest(`/api/v1/analyses/${encodeURIComponent(id)}/status`);
}

export function getAgentResult(id, agentType) {
  return apiRequest(
    `/api/v1/analyses/${encodeURIComponent(id)}/agents/${encodeURIComponent(agentType)}`
  );
}

export function listAnalyses({ page = 0, size = 20 } = {}) {
  const params = new URLSearchParams();
  if (page > 0) params.set('page', String(page));
  if (size !== 20) params.set('size', String(size));
  const qs = params.toString();
  return apiRequest(`/api/v1/analyses${qs ? `?${qs}` : ''}`);
}

export function buildAnalysisStreamUrl(id, lastEventId) {
  const base = `${API_BASE_URL}/api/v1/analyses/${encodeURIComponent(id)}/stream`;
  if (!lastEventId) return base;
  return `${base}?lastEventId=${encodeURIComponent(lastEventId)}`;
}
