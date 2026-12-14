import { apiRequest } from '../../../services/apiClient.js';

export function listApplyJobs({
  page = 0,
  size = 20,
  tab = 'QUALIFIED_10LPA_PLUS',
  eligibilityStatus = '',
  salaryClassification = '',
  workplaceType = '',
  minFitScore = '',
  provider = '',
  search = '',
} = {}) {
  const params = new URLSearchParams();
  if (page > 0) params.set('page', String(page));
  if (size !== 20) params.set('size', String(size));
  if (tab) params.set('tab', tab);
  if (eligibilityStatus) params.set('eligibilityStatus', eligibilityStatus);
  if (salaryClassification) params.set('salaryClassification', salaryClassification);
  if (workplaceType) params.set('workplaceType', workplaceType);
  if (minFitScore !== '' && minFitScore !== null && minFitScore !== undefined) {
    params.set('minFitScore', String(minFitScore));
  }
  if (provider) params.set('provider', provider);
  if (search && search.trim()) params.set('search', search.trim());
  const qs = params.toString();
  return apiRequest(`/api/v1/apply/jobs${qs ? `?${qs}` : ''}`);
}

export function getApplyJobDetail(jobId) {
  return apiRequest(`/api/v1/apply/jobs/${encodeURIComponent(jobId)}`);
}

export function shortlistApplyJob(jobId) {
  return apiRequest(`/api/v1/apply/jobs/${encodeURIComponent(jobId)}/shortlist`, {
    method: 'POST',
  });
}

export function dismissApplyJob(jobId) {
  return apiRequest(`/api/v1/apply/jobs/${encodeURIComponent(jobId)}/dismiss`, {
    method: 'POST',
  });
}

export function restoreApplyJob(jobId) {
  return apiRequest(`/api/v1/apply/jobs/${encodeURIComponent(jobId)}/restore`, {
    method: 'POST',
  });
}

export function recomputeApplyEvaluations() {
  return apiRequest('/api/v1/apply/evaluations/recompute', {
    method: 'POST',
  });
}
