import { API_BASE_URL, ApiError, apiRequest } from '../../../services/apiClient.js';
import { getAccessToken, notifyUnauthorized } from '../../../services/tokenStorage.js';

export function listResumes({ page = 0, size = 20 } = {}) {
  const params = new URLSearchParams();
  if (page > 0) params.set('page', String(page));
  if (size !== 20) params.set('size', String(size));
  const qs = params.toString();
  return apiRequest(`/api/v1/resumes${qs ? `?${qs}` : ''}`);
}

export function getResume(id) {
  return apiRequest(`/api/v1/resumes/${encodeURIComponent(id)}`);
}

export function deleteResume(id, { cascade = false } = {}) {
  const query = cascade ? '?cascade=true' : '';
  return apiRequest(`/api/v1/resumes/${encodeURIComponent(id)}${query}`, {
    method: 'DELETE',
  });
}

/**
 * Uploads a resume using XMLHttpRequest to emit real upload progress updates
 * while preserving RFC 7807 ProblemDetail error parsing.
 */
export function uploadResume(file, { seniorityProfile = 'MID_LEVEL', onProgress } = {}) {
  return new Promise((resolve, reject) => {
    const formData = new FormData();
    formData.append('file', file);

    const query = seniorityProfile
      ? `?seniorityProfile=${encodeURIComponent(seniorityProfile)}`
      : '';
    const xhr = new XMLHttpRequest();
    xhr.open('POST', `${API_BASE_URL}/api/v1/resumes${query}`);
    xhr.setRequestHeader('Accept', 'application/json');
    const token = getAccessToken();
    if (token) {
      xhr.setRequestHeader('Authorization', `Bearer ${token}`);
    }

    xhr.upload.onprogress = (event) => {
      if (event.lengthComputable && typeof onProgress === 'function') {
        const percent = Math.min(100, Math.round((event.loaded / event.total) * 100));
        onProgress(percent);
      }
    };

    xhr.onload = () => {
      let payload = null;
      try {
        payload = xhr.responseText ? JSON.parse(xhr.responseText) : null;
      } catch {
        payload = null;
      }

      if (xhr.status >= 200 && xhr.status < 300) {
        if (typeof onProgress === 'function') {
          onProgress(100);
        }
        resolve(payload);
        return;
      }

      if (xhr.status === 401) {
        notifyUnauthorized();
      }

      reject(
        new ApiError(
          payload?.detail || payload?.title || `Upload failed with status ${xhr.status}`,
          {
            status: xhr.status,
            errorCode: payload?.errorCode,
            correlationId:
              payload?.correlationId || xhr.getResponseHeader('X-Correlation-Id'),
            details: payload,
          }
        )
      );
    };

    xhr.onerror = () => {
      reject(
        new ApiError('Network error while uploading resume. Check that the backend is running.', {
          status: 0,
          errorCode: 'NETWORK_ERROR',
        })
      );
    };

    xhr.send(formData);
  });
}
