import { apiRequest } from '../../../services/apiClient.js';

export function startAutopilot({
  command,
  dailyTarget = 50,
  resumeId = null,
  includeUndisclosed = true,
}) {
  return apiRequest('/api/v1/apply/autopilot/start', {
    method: 'POST',
    body: JSON.stringify({
      command,
      dailyTarget,
      resumeId: resumeId || null,
      includeUndisclosed: Boolean(includeUndisclosed),
    }),
  });
}

export function getActiveAutopilot() {
  return apiRequest('/api/v1/apply/autopilot/active');
}

export function pauseAutopilot(sessionId) {
  return apiRequest(`/api/v1/apply/autopilot/${encodeURIComponent(sessionId)}/pause`, {
    method: 'POST',
  });
}

export function resumeAutopilot(sessionId) {
  return apiRequest(`/api/v1/apply/autopilot/${encodeURIComponent(sessionId)}/resume`, {
    method: 'POST',
  });
}

export function stopAutopilot(sessionId) {
  return apiRequest(`/api/v1/apply/autopilot/${encodeURIComponent(sessionId)}/stop`, {
    method: 'POST',
  });
}

export function submitAutopilotAnswers(sessionId, { jobId, answers }) {
  return apiRequest(`/api/v1/apply/autopilot/${encodeURIComponent(sessionId)}/answer`, {
    method: 'POST',
    body: JSON.stringify({ jobId, answers }),
  });
}

export function updateAutopilotItemStatus(
  sessionId,
  jobId,
  {
    status,
    statusMessage = null,
    confirmationUrl = null,
    confirmationCode = null,
    confirmationTextSnippet = null,
  }
) {
  return apiRequest(
    `/api/v1/apply/autopilot/${encodeURIComponent(sessionId)}/items/${encodeURIComponent(jobId)}/status`,
    {
      method: 'POST',
      body: JSON.stringify({
        status,
        statusMessage,
        confirmationUrl,
        confirmationCode,
        confirmationTextSnippet,
      }),
    }
  );
}
