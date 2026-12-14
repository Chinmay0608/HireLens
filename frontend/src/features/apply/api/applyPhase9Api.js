import { API_BASE_URL, apiRequest } from '../../../services/apiClient.js';

export function buildApplyEventsStreamUrl() {
  return `${API_BASE_URL}/api/v1/apply/events/stream`;
}

export function listApplyNotifications({ page = 0, size = 20 } = {}) {
  const params = new URLSearchParams();
  if (page > 0) params.set('page', String(page));
  if (size !== 20) params.set('size', String(size));
  const qs = params.toString();
  return apiRequest(`/api/v1/apply/notifications${qs ? `?${qs}` : ''}`);
}

export function markApplyNotificationRead(notificationId) {
  return apiRequest(`/api/v1/apply/notifications/${encodeURIComponent(notificationId)}/read`, {
    method: 'POST',
  });
}

export function markAllApplyNotificationsRead() {
  return apiRequest('/api/v1/apply/notifications/read-all', {
    method: 'POST',
  });
}

export function listTrackedApplications({ outcomeStatus = '', page = 0, size = 20 } = {}) {
  const params = new URLSearchParams();
  if (outcomeStatus) params.set('outcomeStatus', outcomeStatus);
  if (page > 0) params.set('page', String(page));
  if (size !== 20) params.set('size', String(size));
  const qs = params.toString();
  return apiRequest(`/api/v1/apply/tracker${qs ? `?${qs}` : ''}`);
}

export function updateTrackedApplicationOutcome(
  draftId,
  { outcomeStatus, nextActionDate = null, candidateNotes = null }
) {
  return apiRequest(`/api/v1/apply/tracker/${encodeURIComponent(draftId)}/outcome`, {
    method: 'PATCH',
    body: JSON.stringify({
      outcomeStatus,
      nextActionDate: nextActionDate || null,
      candidateNotes: candidateNotes ?? null,
    }),
  });
}
