import { apiRequest } from './apiClient.js';

export function fetchBackendHealth() {
  return apiRequest('/api/v1/health');
}
