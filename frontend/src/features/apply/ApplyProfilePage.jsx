import { useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { listResumes } from '../upload/api/resumeApi.js';
import {
  createAnswerBankEntry,
  deleteAnswerBankEntry,
  getApplyProfile,
  importResumeLinks,
  listAnswerBank,
  listDiscoveryRuns,
  updateAnswerBankEntry,
  upsertApplyProfile,
} from './api/applyProfileApi.js';
import { ApplyTopBar } from './ApplyTopBar.jsx';
import { ExtensionConnectionCard } from './ExtensionConnectionCard.jsx';

const TABS = [
  { id: 'identity', label: 'Identity & Links' },
  { id: 'policy', label: 'Eligibility & Compensation Policy' },
  { id: 'answers', label: 'Reusable Answer Bank' },
];

export const ANSWER_CATEGORIES = [
  { value: 'WORK_AUTHORIZATION', label: 'Work Authorization' },
  { value: 'RELOCATION', label: 'Relocation' },
  { value: 'COMPENSATION', label: 'Compensation' },
  { value: 'NOTICE_PERIOD', label: 'Notice Period' },
  { value: 'EDUCATION', label: 'Education' },
  { value: 'EXPERIENCE', label: 'Experience' },
  { value: 'DEMOGRAPHIC_OPTIONAL', label: 'Demographic (Optional)' },
  { value: 'CUSTOM', label: 'Custom' },
];

export const SENSITIVITY_LEVELS = [
  { value: 'STANDARD', label: 'STANDARD' },
  { value: 'SENSITIVE', label: 'SENSITIVE' },
  { value: 'LEGAL', label: 'LEGAL' },
];

const EMPTY_PROFILE_FORM = {
  fullName: '',
  email: '',
  phone: '',
  currentCity: '',
  currentCountry: '',
  linkedinUrl: '',
  githubUrl: '',
  portfolioUrl: '',
  leetcodeUrl: '',
  degree: '',
  branch: '',
  institution: '',
  graduationYear: '',
  cgpaOrPercentage: '',
  targetRolesText: '',
  excludedRoleKeywordsText: '',
  coreSkillsText: '',
  adjacentSkillsText: '',
  targetGraduationYear: '',
  minExperienceYears: '0',
  maxExperienceYears: '1',
  allowExplicitFresherOverride: true,
  indiaRemoteEligible: true,
  willingToRelocateIndia: true,
  preferredIndianCitiesText: '',
  allowInternationalRemoteOnlyWhenIndiaExplicit: true,
  minTargetCompensationInrLpa: '',
  includeUndisclosedCompensationInReviewQueue: true,
  inAppDigestEnabled: true,
  minFitScoreForDigest: '70',
  includeUndisclosedInDigest: true,
};

const EMPTY_ANSWER_FORM = {
  category: 'WORK_AUTHORIZATION',
  questionKey: '',
  questionLabel: '',
  alternativePhrasingsText: '',
  answerValue: '',
  sensitivityLevel: 'STANDARD',
  requiresConfirmationPerApplication: false,
  verifiedByCandidate: true,
};

function parseCsvList(text) {
  if (!text || !text.trim()) return [];
  return text
    .split(/[,\n]/)
    .map((item) => item.trim())
    .filter(Boolean);
}

function formatCsvList(list) {
  return Array.isArray(list) ? list.join(', ') : '';
}

function toSlug(label) {
  return String(label || '')
    .toLowerCase()
    .trim()
    .replace(/[\s\-/]+/g, '_')
    .replace(/[^a-z0-9_]/g, '')
    .replace(/_+/g, '_')
    .replace(/^_+|_+$/g, '')
    .slice(0, 80);
}

function profileResponseToForm(data) {
  if (!data) return { ...EMPTY_PROFILE_FORM };
  const policy = data.eligibilityPolicy || {};
  const notif = data.notificationPreferences || {};
  return {
    fullName: data.fullName ?? '',
    email: data.email ?? '',
    phone: data.phone ?? '',
    currentCity: data.currentCity ?? '',
    currentCountry: data.currentCountry ?? '',
    linkedinUrl: data.linkedinUrl ?? '',
    githubUrl: data.githubUrl ?? '',
    portfolioUrl: data.portfolioUrl ?? '',
    leetcodeUrl: data.leetcodeUrl ?? '',
    degree: data.degree ?? '',
    branch: data.branch ?? '',
    institution: data.institution ?? '',
    graduationYear: data.graduationYear != null ? String(data.graduationYear) : '',
    cgpaOrPercentage: data.cgpaOrPercentage ?? '',
    targetRolesText: formatCsvList(policy.targetRoles),
    excludedRoleKeywordsText: formatCsvList(policy.excludedRoleKeywords),
    coreSkillsText: formatCsvList(policy.coreSkills),
    adjacentSkillsText: formatCsvList(policy.adjacentSkills),
    targetGraduationYear:
      policy.targetGraduationYear != null ? String(policy.targetGraduationYear) : '',
    minExperienceYears:
      policy.minExperienceYears != null ? String(policy.minExperienceYears) : '0',
    maxExperienceYears:
      policy.maxExperienceYears != null ? String(policy.maxExperienceYears) : '1',
    allowExplicitFresherOverride: policy.allowExplicitFresherOverride ?? true,
    indiaRemoteEligible: policy.indiaRemoteEligible ?? true,
    willingToRelocateIndia: policy.willingToRelocateIndia ?? true,
    preferredIndianCitiesText: formatCsvList(policy.preferredIndianCities),
    allowInternationalRemoteOnlyWhenIndiaExplicit:
      policy.allowInternationalRemoteOnlyWhenIndiaExplicit ?? true,
    minTargetCompensationInrLpa:
      policy.minTargetCompensationInrLpa != null ? String(policy.minTargetCompensationInrLpa) : '',
    includeUndisclosedCompensationInReviewQueue:
      policy.includeUndisclosedCompensationInReviewQueue ?? true,
    inAppDigestEnabled: notif.inAppDigestEnabled ?? true,
    minFitScoreForDigest:
      notif.minFitScoreForDigest != null ? String(notif.minFitScoreForDigest) : '70',
    includeUndisclosedInDigest: notif.includeUndisclosedInDigest ?? true,
  };
}

function formToUpsertPayload(form) {
  const parseOptionalInt = (val) => {
    const trimmed = String(val ?? '').trim();
    if (!trimmed) return null;
    const num = Number.parseInt(trimmed, 10);
    return Number.isNaN(num) ? null : num;
  };
  const parseOptionalFloat = (val) => {
    const trimmed = String(val ?? '').trim();
    if (!trimmed) return null;
    const num = Number.parseFloat(trimmed);
    return Number.isNaN(num) ? null : num;
  };

  return {
    fullName: form.fullName.trim() || null,
    email: form.email.trim() || null,
    phone: form.phone.trim() || null,
    currentCity: form.currentCity.trim() || null,
    currentCountry: form.currentCountry.trim() || null,
    linkedinUrl: form.linkedinUrl.trim() || null,
    githubUrl: form.githubUrl.trim() || null,
    portfolioUrl: form.portfolioUrl.trim() || null,
    leetcodeUrl: form.leetcodeUrl.trim() || null,
    degree: form.degree.trim() || null,
    branch: form.branch.trim() || null,
    institution: form.institution.trim() || null,
    graduationYear: parseOptionalInt(form.graduationYear),
    cgpaOrPercentage: form.cgpaOrPercentage.trim() || null,
    eligibilityPolicy: {
      targetRoles: parseCsvList(form.targetRolesText),
      excludedRoleKeywords: parseCsvList(form.excludedRoleKeywordsText),
      coreSkills: parseCsvList(form.coreSkillsText),
      adjacentSkills: parseCsvList(form.adjacentSkillsText),
      targetGraduationYear: parseOptionalInt(form.targetGraduationYear),
      minExperienceYears: parseOptionalFloat(form.minExperienceYears) ?? 0.0,
      maxExperienceYears: parseOptionalFloat(form.maxExperienceYears) ?? 1.0,
      allowExplicitFresherOverride: Boolean(form.allowExplicitFresherOverride),
      indiaRemoteEligible: Boolean(form.indiaRemoteEligible),
      willingToRelocateIndia: Boolean(form.willingToRelocateIndia),
      preferredIndianCities: parseCsvList(form.preferredIndianCitiesText),
      allowInternationalRemoteOnlyWhenIndiaExplicit: Boolean(
        form.allowInternationalRemoteOnlyWhenIndiaExplicit
      ),
      minTargetCompensationInrLpa: parseOptionalFloat(form.minTargetCompensationInrLpa),
      includeUndisclosedCompensationInReviewQueue: Boolean(
        form.includeUndisclosedCompensationInReviewQueue
      ),
    },
    notificationPreferences: {
      inAppDigestEnabled: Boolean(form.inAppDigestEnabled),
      minFitScoreForDigest: parseOptionalInt(form.minFitScoreForDigest) ?? 70,
      includeUndisclosedInDigest: Boolean(form.includeUndisclosedInDigest),
    },
  };
}

function formatApiError(err, fallback) {
  if (!err) return fallback;
  const fieldErrors = err?.details?.fieldErrors;
  if (fieldErrors && typeof fieldErrors === 'object') {
    const first = Object.entries(fieldErrors)
      .map(([k, v]) => `${k}: ${v}`)
      .join(' | ');
    if (first) return first;
  }
  return err.message || fallback;
}

function SensitivityBadge({ level }) {
  const styles = {
    STANDARD: 'border-sky-500/30 bg-sky-950/50 text-sky-300',
    SENSITIVE: 'border-amber-500/40 bg-amber-950/50 text-amber-300',
    LEGAL: 'border-rose-500/40 bg-rose-950/50 text-rose-300',
  };
  return (
    <span
      className={`inline-flex items-center rounded-full border px-2.5 py-0.5 text-[11px] font-semibold tracking-wide ${
        styles[level] || styles.STANDARD
      }`}
    >
      {level}
    </span>
  );
}

export function ApplyProfilePage() {
  const queryClient = useQueryClient();
  const [activeTab, setActiveTab] = useState('identity');

  // Profile state
  const [profileForm, setProfileForm] = useState(EMPTY_PROFILE_FORM);
  const [profileHydrated, setProfileHydrated] = useState(false);
  const [profileNotice, setProfileNotice] = useState(null);
  const [profileError, setProfileError] = useState(null);

  // Resume link import state
  const [selectedResumeId, setSelectedResumeId] = useState('');
  const [importPreview, setImportPreview] = useState(null);
  const [importError, setImportError] = useState(null);

  // Answer bank state
  const [filterCategory, setFilterCategory] = useState('');
  const [filterSensitivity, setFilterSensitivity] = useState('');
  const [editingAnswerId, setEditingAnswerId] = useState(null);
  const [answerForm, setAnswerForm] = useState(EMPTY_ANSWER_FORM);
  const [keyTouched, setKeyTouched] = useState(false);
  const [answerNotice, setAnswerNotice] = useState(null);
  const [answerError, setAnswerError] = useState(null);

  const profileQuery = useQuery({
    queryKey: ['apply-profile'],
    queryFn: getApplyProfile,
  });

  const resumesQuery = useQuery({
    queryKey: ['resumes'],
    queryFn: () => listResumes(),
  });

  const answersQuery = useQuery({
    queryKey: ['apply-answers', filterCategory, filterSensitivity],
    queryFn: () =>
      listAnswerBank({
        category: filterCategory,
        sensitivityLevel: filterSensitivity,
        size: 50,
      }),
  });

  const discoveryRunsQuery = useQuery({
    queryKey: ['apply-discovery-runs'],
    queryFn: () => listDiscoveryRuns({ size: 5 }),
  });

  useEffect(() => {
    if (profileQuery.data && !profileHydrated) {
      setProfileForm(profileResponseToForm(profileQuery.data));
      setProfileHydrated(true);
    }
  }, [profileQuery.data, profileHydrated]);

  const resumes = resumesQuery.data?.items ?? [];
  useEffect(() => {
    if (!selectedResumeId && resumes.length > 0) {
      setSelectedResumeId(resumes[0].id);
    }
  }, [resumes, selectedResumeId]);

  const saveProfileMutation = useMutation({
    mutationFn: (payload) => upsertApplyProfile(payload),
    onMutate: () => {
      setProfileError(null);
      setProfileNotice(null);
    },
    onSuccess: (saved) => {
      queryClient.setQueryData(['apply-profile'], saved);
      setProfileForm(profileResponseToForm(saved));
      setProfileNotice('Candidate profile and eligibility policy saved.');
    },
    onError: (err) => {
      setProfileError(formatApiError(err, 'Failed to save candidate profile.'));
    },
  });

  const importLinksMutation = useMutation({
    mutationFn: (resumeId) => importResumeLinks(resumeId),
    onMutate: () => {
      setImportError(null);
      setImportPreview(null);
    },
    onSuccess: (result) => {
      setImportPreview(result);
      const merged = result?.merged || {};
      setProfileForm((prev) => ({
        ...prev,
        linkedinUrl: prev.linkedinUrl || merged.linkedinUrl || '',
        githubUrl: prev.githubUrl || merged.githubUrl || '',
        portfolioUrl: prev.portfolioUrl || merged.portfolioUrl || '',
        leetcodeUrl: prev.leetcodeUrl || merged.leetcodeUrl || '',
      }));
    },
    onError: (err) => {
      setImportError(formatApiError(err, 'Failed to import links from resume.'));
    },
  });

  const createAnswerMutation = useMutation({
    mutationFn: (payload) => createAnswerBankEntry(payload),
    onMutate: () => {
      setAnswerError(null);
      setAnswerNotice(null);
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['apply-answers'] });
      setAnswerForm(EMPTY_ANSWER_FORM);
      setKeyTouched(false);
      setAnswerNotice('Reusable answer saved to your answer bank.');
    },
    onError: (err) => {
      setAnswerError(formatApiError(err, 'Failed to save answer bank entry.'));
    },
  });

  const updateAnswerMutation = useMutation({
    mutationFn: ({ id, payload }) => updateAnswerBankEntry(id, payload),
    onMutate: () => {
      setAnswerError(null);
      setAnswerNotice(null);
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['apply-answers'] });
      setEditingAnswerId(null);
      setAnswerForm(EMPTY_ANSWER_FORM);
      setKeyTouched(false);
      setAnswerNotice('Answer bank entry updated.');
    },
    onError: (err) => {
      setAnswerError(formatApiError(err, 'Failed to update answer bank entry.'));
    },
  });

  const deleteAnswerMutation = useMutation({
    mutationFn: (id) => deleteAnswerBankEntry(id),
    onMutate: () => {
      setAnswerError(null);
      setAnswerNotice(null);
    },
    onSuccess: (_data, deletedId) => {
      if (editingAnswerId === deletedId) {
        setEditingAnswerId(null);
        setAnswerForm(EMPTY_ANSWER_FORM);
        setKeyTouched(false);
      }
      queryClient.invalidateQueries({ queryKey: ['apply-answers'] });
      setAnswerNotice('Answer bank entry deleted.');
    },
    onError: (err) => {
      setAnswerError(formatApiError(err, 'Failed to delete answer bank entry.'));
    },
  });

  function updateProfileField(field, value) {
    setProfileForm((prev) => ({ ...prev, [field]: value }));
  }

  function handleSaveProfile(e) {
    e.preventDefault();
    saveProfileMutation.mutate(formToUpsertPayload(profileForm));
  }

  function handleImportResumeLinks() {
    if (!selectedResumeId) return;
    importLinksMutation.mutate(selectedResumeId);
  }

  function handleSensitivityChange(level) {
    const mandatoryConfirm = level === 'SENSITIVE' || level === 'LEGAL';
    setAnswerForm((prev) => ({
      ...prev,
      sensitivityLevel: level,
      requiresConfirmationPerApplication: mandatoryConfirm
        ? true
        : prev.requiresConfirmationPerApplication,
    }));
  }

  function handleQuestionLabelChange(label) {
    setAnswerForm((prev) => ({
      ...prev,
      questionLabel: label,
      questionKey: !keyTouched && !editingAnswerId ? toSlug(label) : prev.questionKey,
    }));
  }

  function handleAnswerSubmit(e) {
    e.preventDefault();
    const mandatoryConfirm =
      answerForm.sensitivityLevel === 'SENSITIVE' || answerForm.sensitivityLevel === 'LEGAL';
    const payload = {
      category: answerForm.category,
      questionKey: answerForm.questionKey.trim(),
      questionLabel: answerForm.questionLabel.trim(),
      alternativePhrasings: parseCsvList(answerForm.alternativePhrasingsText),
      answerValue: answerForm.answerValue.trim(),
      sensitivityLevel: answerForm.sensitivityLevel,
      requiresConfirmationPerApplication: mandatoryConfirm
        ? true
        : Boolean(answerForm.requiresConfirmationPerApplication),
      verifiedByCandidate: Boolean(answerForm.verifiedByCandidate),
    };

    if (editingAnswerId) {
      updateAnswerMutation.mutate({ id: editingAnswerId, payload });
    } else {
      createAnswerMutation.mutate(payload);
    }
  }

  function startEditAnswer(entry) {
    setEditingAnswerId(entry.id);
    setKeyTouched(true);
    setAnswerError(null);
    setAnswerNotice(null);
    setAnswerForm({
      category: entry.category,
      questionKey: entry.questionKey,
      questionLabel: entry.questionLabel,
      alternativePhrasingsText: formatCsvList(entry.alternativePhrasings),
      answerValue: entry.answerValue,
      sensitivityLevel: entry.sensitivityLevel,
      requiresConfirmationPerApplication: entry.requiresConfirmationPerApplication,
      verifiedByCandidate: entry.verifiedByCandidate,
    });
  }

  function cancelEditAnswer() {
    setEditingAnswerId(null);
    setKeyTouched(false);
    setAnswerForm(EMPTY_ANSWER_FORM);
    setAnswerError(null);
  }

  const answers = answersQuery.data?.items ?? [];
  const totalAnswers = answersQuery.data?.totalCount ?? answers.length;
  const isMandatorySensitivity =
    answerForm.sensitivityLevel === 'SENSITIVE' || answerForm.sensitivityLevel === 'LEGAL';

  const inputClass =
    'mt-1.5 w-full rounded-lg border border-slate-700 bg-slate-950/90 px-3 py-2 text-sm text-slate-100 placeholder-slate-500 focus:border-indigo-500 focus:outline-none focus:ring-1 focus:ring-indigo-500';
  const labelClass = 'block text-xs font-medium text-slate-300';

  return (
    <div className="space-y-6">
      <ApplyTopBar />

      <div className="flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
        <div>
          <span className="inline-flex items-center rounded-full border border-indigo-500/30 bg-indigo-950/40 px-2.5 py-0.5 text-[11px] font-medium text-indigo-300">
            HireLens Apply · Profile & Policy
          </span>
          <h1 className="mt-2 text-2xl font-semibold tracking-tight text-white">
            Candidate Profile & Reusable Answer Bank
          </h1>
          <p className="mt-1 text-sm text-slate-400">
            Configure your job eligibility rules, ₹10 LPA+ compensation threshold, and reusable
            application answers. Every future application submission will still require your
            individual explicit approval.
          </p>
        </div>

        {profileQuery.data && (
          <div className="text-xs text-slate-400">
            {profileQuery.data.initialized ? (
              <span className="inline-flex items-center gap-1.5 rounded-full border border-emerald-500/30 bg-emerald-950/40 px-3 py-1 text-emerald-300">
                Profile Saved
              </span>
            ) : (
              <span className="inline-flex items-center gap-1.5 rounded-full border border-slate-700 bg-slate-900 px-3 py-1 text-slate-300">
                Profile Not Initialized Yet
              </span>
            )}
          </div>
        )}
      </div>

      {/* Discovery Engine Status Strip (Phase 2) */}
      <section
        aria-label="Discovery Engine Status"
        className="rounded-2xl border border-slate-800 bg-slate-900/60 p-4"
      >
        <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
          <div>
            <div className="flex items-center gap-2">
              <h2 className="text-sm font-semibold text-white">Discovery Engine Status</h2>
              {discoveryRunsQuery.data?.latestRun ? (
                <span className="rounded-full border border-emerald-500/30 bg-emerald-950/40 px-2 py-0.5 text-[10px] font-semibold text-emerald-300">
                  {discoveryRunsQuery.data.latestRun.status}
                </span>
              ) : (
                <span className="rounded-full border border-slate-700 bg-slate-950 px-2 py-0.5 text-[10px] font-medium text-slate-400">
                  Awaiting First Batch
                </span>
              )}
            </div>
            {discoveryRunsQuery.isError ? (
              <p className="mt-1 text-xs text-rose-300">
                Could not load discovery batch status.
              </p>
            ) : discoveryRunsQuery.data?.latestRun ? (
              <p className="mt-1 text-xs text-slate-400">
                Last sync:{' '}
                <span className="text-slate-200">
                  {new Date(discoveryRunsQuery.data.latestRun.completedAt).toLocaleString()}
                </span>{' '}
                · Batch{' '}
                <span className="font-mono text-[11px] text-slate-300">
                  {discoveryRunsQuery.data.latestRun.batchId}
                </span>
              </p>
            ) : (
              <p className="mt-1 text-xs text-slate-400">
                No discovery batches ingested yet. Run the GCC Job Radar exporter to populate
                normalized job postings.
              </p>
            )}
          </div>

          <div className="flex flex-wrap items-center gap-3 text-xs">
            <div className="rounded-xl border border-slate-800 bg-slate-950/70 px-3 py-2 text-center">
              <p className="text-[10px] uppercase tracking-wider text-slate-400">Active Jobs</p>
              <p className="mt-0.5 text-sm font-semibold text-white">
                {discoveryRunsQuery.data?.activeDiscoveredJobsCount ?? 0}
              </p>
            </div>
            {discoveryRunsQuery.data?.latestRun && (
              <>
                <div className="rounded-xl border border-slate-800 bg-slate-950/70 px-3 py-2 text-center">
                  <p className="text-[10px] uppercase tracking-wider text-slate-400">Inserted</p>
                  <p className="mt-0.5 text-sm font-semibold text-emerald-300">
                    {discoveryRunsQuery.data.latestRun.insertedCount}
                  </p>
                </div>
                <div className="rounded-xl border border-slate-800 bg-slate-950/70 px-3 py-2 text-center">
                  <p className="text-[10px] uppercase tracking-wider text-slate-400">Updated</p>
                  <p className="mt-0.5 text-sm font-semibold text-sky-300">
                    {discoveryRunsQuery.data.latestRun.updatedCount}
                  </p>
                </div>
                <div className="rounded-xl border border-slate-800 bg-slate-950/70 px-3 py-2 text-center">
                  <p className="text-[10px] uppercase tracking-wider text-slate-400">
                    Boards Scanned
                  </p>
                  <p className="mt-0.5 text-sm font-semibold text-slate-200">
                    {discoveryRunsQuery.data.latestRun.companiesScanned}
                  </p>
                </div>
              </>
            )}
          </div>
        </div>
      </section>

      {/* Browser Extension Connection Panel (Phase 7) */}
      <ExtensionConnectionCard />

      {/* Section Tabs */}
      <div
        role="tablist"
        aria-label="Apply profile sections"
        className="flex flex-wrap gap-2 border-b border-slate-800 pb-3"
      >
        {TABS.map((tab) => {
          const active = activeTab === tab.id;
          return (
            <button
              key={tab.id}
              type="button"
              role="tab"
              aria-selected={active}
              onClick={() => setActiveTab(tab.id)}
              className={`rounded-lg px-4 py-2 text-xs font-medium transition ${
                active
                  ? 'bg-indigo-600 text-white shadow-sm'
                  : 'border border-slate-800 bg-slate-900/70 text-slate-300 hover:border-slate-700 hover:text-white'
              }`}
            >
              {tab.label}
              {tab.id === 'answers' && (
                <span className="ml-2 rounded-full bg-slate-950/60 px-1.5 py-0.5 text-[10px]">
                  {totalAnswers}
                </span>
              )}
            </button>
          );
        })}
      </div>

      {profileQuery.isError && activeTab !== 'answers' && (
        <div
          role="alert"
          className="rounded-xl border border-rose-500/40 bg-rose-950/40 p-4 text-sm text-rose-200"
        >
          {formatApiError(profileQuery.error, 'Could not load your candidate profile.')}
        </div>
      )}

      {/* TAB 1: Candidate Identity & Links */}
      {activeTab === 'identity' && (
        <form onSubmit={handleSaveProfile} className="space-y-6">
          {/* Import Links from Uploaded Resume */}
          <section className="rounded-2xl border border-slate-800 bg-slate-900/60 p-5">
            <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
              <div>
                <h2 className="text-sm font-semibold text-white">
                  Import Links from Uploaded Resume
                </h2>
                <p className="mt-0.5 text-xs text-slate-400">
                  Extract validated LinkedIn, GitHub, LeetCode, and portfolio URLs directly from
                  your uploaded resume annotations without inventing missing fields.
                </p>
              </div>
              <div className="flex flex-wrap items-center gap-2">
                <select
                  aria-label="Select uploaded resume"
                  value={selectedResumeId}
                  onChange={(e) => setSelectedResumeId(e.target.value)}
                  disabled={resumes.length === 0 || importLinksMutation.isPending}
                  className="rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-xs text-slate-100 focus:border-indigo-500 focus:outline-none"
                >
                  {resumes.length === 0 ? (
                    <option value="">No resumes uploaded yet</option>
                  ) : (
                    resumes.map((r) => (
                      <option key={r.id} value={r.id}>
                        {r.originalFileName}
                      </option>
                    ))
                  )}
                </select>
                <button
                  type="button"
                  onClick={handleImportResumeLinks}
                  disabled={!selectedResumeId || importLinksMutation.isPending}
                  className="rounded-lg border border-indigo-500/40 bg-indigo-950/60 px-3.5 py-2 text-xs font-medium text-indigo-200 transition hover:bg-indigo-900/60 disabled:cursor-not-allowed disabled:opacity-50"
                >
                  {importLinksMutation.isPending ? 'Importing…' : 'Import Links'}
                </button>
              </div>
            </div>

            {importError && (
              <p role="alert" className="mt-3 text-xs text-rose-300">
                {importError}
              </p>
            )}

            {importPreview && (
              <div className="mt-3 rounded-xl border border-emerald-500/30 bg-emerald-950/30 p-3 text-xs text-emerald-200">
                <p className="font-medium">
                  Scanned {importPreview.totalExtractedLinksCount} validated link(s) from{' '}
                  <span className="text-white">{importPreview.originalFileName}</span>. Blank link
                  fields below have been pre-filled — click{' '}
                  <span className="font-semibold">Save Profile</span> to persist.
                </p>
                {importPreview.unmatchedLinks?.length > 0 && (
                  <p className="mt-1 text-[11px] text-emerald-300/80">
                    Other resume links left unmapped (e.g., repos/certificates):{' '}
                    {importPreview.unmatchedLinks.length}
                  </p>
                )}
              </div>
            )}
          </section>

          {/* Identity & Contact */}
          <section className="rounded-2xl border border-slate-800 bg-slate-900/60 p-6">
            <h2 className="text-sm font-semibold text-white">Identity & Contact Metadata</h2>
            <div className="mt-4 grid gap-4 sm:grid-cols-2">
              <div>
                <label htmlFor="profile-fullName" className={labelClass}>
                  Full Name
                </label>
                <input
                  id="profile-fullName"
                  type="text"
                  value={profileForm.fullName}
                  onChange={(e) => updateProfileField('fullName', e.target.value)}
                  placeholder="Your full name"
                  className={inputClass}
                />
              </div>
              <div>
                <label htmlFor="profile-email" className={labelClass}>
                  Contact Email
                </label>
                <input
                  id="profile-email"
                  type="email"
                  value={profileForm.email}
                  onChange={(e) => updateProfileField('email', e.target.value)}
                  placeholder="you@example.com"
                  className={inputClass}
                />
              </div>
              <div>
                <label htmlFor="profile-phone" className={labelClass}>
                  Phone Number
                </label>
                <input
                  id="profile-phone"
                  type="text"
                  value={profileForm.phone}
                  onChange={(e) => updateProfileField('phone', e.target.value)}
                  placeholder="+91 ..."
                  className={inputClass}
                />
              </div>
              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label htmlFor="profile-currentCity" className={labelClass}>
                    Current City
                  </label>
                  <input
                    id="profile-currentCity"
                    type="text"
                    value={profileForm.currentCity}
                    onChange={(e) => updateProfileField('currentCity', e.target.value)}
                    placeholder="e.g., Bengaluru"
                    className={inputClass}
                  />
                </div>
                <div>
                  <label htmlFor="profile-currentCountry" className={labelClass}>
                    Country
                  </label>
                  <input
                    id="profile-currentCountry"
                    type="text"
                    value={profileForm.currentCountry}
                    onChange={(e) => updateProfileField('currentCountry', e.target.value)}
                    placeholder="e.g., India"
                    className={inputClass}
                  />
                </div>
              </div>
            </div>

            <h3 className="mt-6 text-xs font-semibold uppercase tracking-wider text-slate-400">
              Verified Profile Links
            </h3>
            <div className="mt-3 grid gap-4 sm:grid-cols-2">
              <div>
                <label htmlFor="profile-linkedinUrl" className={labelClass}>
                  LinkedIn URL
                </label>
                <input
                  id="profile-linkedinUrl"
                  type="url"
                  value={profileForm.linkedinUrl}
                  onChange={(e) => updateProfileField('linkedinUrl', e.target.value)}
                  placeholder="https://linkedin.com/in/..."
                  className={inputClass}
                />
              </div>
              <div>
                <label htmlFor="profile-githubUrl" className={labelClass}>
                  GitHub URL
                </label>
                <input
                  id="profile-githubUrl"
                  type="url"
                  value={profileForm.githubUrl}
                  onChange={(e) => updateProfileField('githubUrl', e.target.value)}
                  placeholder="https://github.com/..."
                  className={inputClass}
                />
              </div>
              <div>
                <label htmlFor="profile-portfolioUrl" className={labelClass}>
                  Portfolio Website URL
                </label>
                <input
                  id="profile-portfolioUrl"
                  type="url"
                  value={profileForm.portfolioUrl}
                  onChange={(e) => updateProfileField('portfolioUrl', e.target.value)}
                  placeholder="https://your-portfolio.dev"
                  className={inputClass}
                />
              </div>
              <div>
                <label htmlFor="profile-leetcodeUrl" className={labelClass}>
                  LeetCode URL
                </label>
                <input
                  id="profile-leetcodeUrl"
                  type="url"
                  value={profileForm.leetcodeUrl}
                  onChange={(e) => updateProfileField('leetcodeUrl', e.target.value)}
                  placeholder="https://leetcode.com/u/..."
                  className={inputClass}
                />
              </div>
            </div>

            <h3 className="mt-6 text-xs font-semibold uppercase tracking-wider text-slate-400">
              Education
            </h3>
            <div className="mt-3 grid gap-4 sm:grid-cols-3">
              <div>
                <label htmlFor="profile-degree" className={labelClass}>
                  Degree
                </label>
                <input
                  id="profile-degree"
                  type="text"
                  value={profileForm.degree}
                  onChange={(e) => updateProfileField('degree', e.target.value)}
                  placeholder="e.g., B.Tech"
                  className={inputClass}
                />
              </div>
              <div>
                <label htmlFor="profile-branch" className={labelClass}>
                  Branch / Major
                </label>
                <input
                  id="profile-branch"
                  type="text"
                  value={profileForm.branch}
                  onChange={(e) => updateProfileField('branch', e.target.value)}
                  placeholder="e.g., Information Technology"
                  className={inputClass}
                />
              </div>
              <div>
                <label htmlFor="profile-institution" className={labelClass}>
                  Institution
                </label>
                <input
                  id="profile-institution"
                  type="text"
                  value={profileForm.institution}
                  onChange={(e) => updateProfileField('institution', e.target.value)}
                  placeholder="University / College name"
                  className={inputClass}
                />
              </div>
              <div>
                <label htmlFor="profile-graduationYear" className={labelClass}>
                  Graduation Year
                </label>
                <input
                  id="profile-graduationYear"
                  type="number"
                  min="1970"
                  max="2100"
                  value={profileForm.graduationYear}
                  onChange={(e) => updateProfileField('graduationYear', e.target.value)}
                  placeholder="e.g., 2027"
                  className={inputClass}
                />
              </div>
              <div>
                <label htmlFor="profile-cgpa" className={labelClass}>
                  CGPA / Percentage
                </label>
                <input
                  id="profile-cgpa"
                  type="text"
                  value={profileForm.cgpaOrPercentage}
                  onChange={(e) => updateProfileField('cgpaOrPercentage', e.target.value)}
                  placeholder="e.g., 8.8 / 10"
                  className={inputClass}
                />
              </div>
            </div>
          </section>

          {profileError && (
            <div
              role="alert"
              className="rounded-xl border border-rose-500/40 bg-rose-950/40 p-3 text-xs text-rose-200"
            >
              {profileError}
            </div>
          )}
          {profileNotice && (
            <div
              role="status"
              className="rounded-xl border border-emerald-500/40 bg-emerald-950/40 p-3 text-xs text-emerald-200"
            >
              {profileNotice}
            </div>
          )}

          <div className="flex justify-end">
            <button
              type="submit"
              disabled={saveProfileMutation.isPending}
              className="rounded-lg bg-indigo-600 px-5 py-2.5 text-sm font-medium text-white transition hover:bg-indigo-500 disabled:opacity-50"
            >
              {saveProfileMutation.isPending ? 'Saving…' : 'Save Profile'}
            </button>
          </div>
        </form>
      )}

      {/* TAB 2: Eligibility & Compensation Policy */}
      {activeTab === 'policy' && (
        <form onSubmit={handleSaveProfile} className="space-y-6">
          <section className="rounded-2xl border border-slate-800 bg-slate-900/60 p-6 space-y-5">
            <div>
              <h2 className="text-sm font-semibold text-white">
                Role, Skill & Experience Eligibility Policy
              </h2>
              <p className="mt-0.5 text-xs text-slate-400">
                These configurable rules power HireLens Apply&apos;s deterministic job screening in
                Phase 3.
              </p>
            </div>

            <div className="grid gap-4 sm:grid-cols-2">
              <div>
                <label htmlFor="policy-targetRoles" className={labelClass}>
                  Target Roles (comma-separated)
                </label>
                <input
                  id="policy-targetRoles"
                  type="text"
                  value={profileForm.targetRolesText}
                  onChange={(e) => updateProfileField('targetRolesText', e.target.value)}
                  placeholder="Software Engineer, Java Backend Developer, Full Stack Developer, SDE-1"
                  className={inputClass}
                />
              </div>
              <div>
                <label htmlFor="policy-excludedRoleKeywords" className={labelClass}>
                  Excluded Role Keywords (comma-separated)
                </label>
                <input
                  id="policy-excludedRoleKeywords"
                  type="text"
                  value={profileForm.excludedRoleKeywordsText}
                  onChange={(e) => updateProfileField('excludedRoleKeywordsText', e.target.value)}
                  placeholder="Senior, Staff, Principal, Sales, Support"
                  className={inputClass}
                />
              </div>
              <div>
                <label htmlFor="policy-coreSkills" className={labelClass}>
                  Core Skills (comma-separated)
                </label>
                <input
                  id="policy-coreSkills"
                  type="text"
                  value={profileForm.coreSkillsText}
                  onChange={(e) => updateProfileField('coreSkillsText', e.target.value)}
                  placeholder="Java, Spring Boot, REST, SQL, MongoDB, Kafka, Docker, React, Node.js"
                  className={inputClass}
                />
              </div>
              <div>
                <label htmlFor="policy-adjacentSkills" className={labelClass}>
                  Adjacent Skills (comma-separated)
                </label>
                <input
                  id="policy-adjacentSkills"
                  type="text"
                  value={profileForm.adjacentSkillsText}
                  onChange={(e) => updateProfileField('adjacentSkillsText', e.target.value)}
                  placeholder="PostgreSQL, Redis, Microservices, TypeScript, AWS"
                  className={inputClass}
                />
              </div>
            </div>

            <div className="grid gap-4 sm:grid-cols-3">
              <div>
                <label htmlFor="policy-targetGraduationYear" className={labelClass}>
                  Target Graduation Batch Year
                </label>
                <input
                  id="policy-targetGraduationYear"
                  type="number"
                  min="1970"
                  max="2100"
                  value={profileForm.targetGraduationYear}
                  onChange={(e) => updateProfileField('targetGraduationYear', e.target.value)}
                  placeholder="e.g., 2027"
                  className={inputClass}
                />
              </div>
              <div>
                <label htmlFor="policy-minExperienceYears" className={labelClass}>
                  Min Experience (Years)
                </label>
                <input
                  id="policy-minExperienceYears"
                  type="number"
                  step="0.5"
                  min="0"
                  max="50"
                  value={profileForm.minExperienceYears}
                  onChange={(e) => updateProfileField('minExperienceYears', e.target.value)}
                  className={inputClass}
                />
              </div>
              <div>
                <label htmlFor="policy-maxExperienceYears" className={labelClass}>
                  Max Experience (Years)
                </label>
                <input
                  id="policy-maxExperienceYears"
                  type="number"
                  step="0.5"
                  min="0"
                  max="50"
                  value={profileForm.maxExperienceYears}
                  onChange={(e) => updateProfileField('maxExperienceYears', e.target.value)}
                  className={inputClass}
                />
              </div>
            </div>

            <label className="flex items-start gap-2.5 text-xs text-slate-300">
              <input
                type="checkbox"
                checked={profileForm.allowExplicitFresherOverride}
                onChange={(e) =>
                  updateProfileField('allowExplicitFresherOverride', e.target.checked)
                }
                className="mt-0.5 rounded border-slate-600 bg-slate-950 text-indigo-500"
              />
              <span>
                Allow roles that explicitly mention freshers / new grads / target graduation batch
                even when general experience phrasing is broader
              </span>
            </label>
          </section>

          <section className="rounded-2xl border border-slate-800 bg-slate-900/60 p-6 space-y-5">
            <h2 className="text-sm font-semibold text-white">Location & Relocation Rules</h2>

            <div className="space-y-3">
              <label className="flex items-start gap-2.5 text-xs text-slate-300">
                <input
                  type="checkbox"
                  checked={profileForm.indiaRemoteEligible}
                  onChange={(e) => updateProfileField('indiaRemoteEligible', e.target.checked)}
                  className="mt-0.5 rounded border-slate-600 bg-slate-950 text-indigo-500"
                />
                <span>Eligible for India remote roles</span>
              </label>

              <label className="flex items-start gap-2.5 text-xs text-slate-300">
                <input
                  type="checkbox"
                  checked={profileForm.willingToRelocateIndia}
                  onChange={(e) => updateProfileField('willingToRelocateIndia', e.target.checked)}
                  className="mt-0.5 rounded border-slate-600 bg-slate-950 text-indigo-500"
                />
                <span>Willing to relocate to Indian technology hubs</span>
              </label>

              <label className="flex items-start gap-2.5 text-xs text-slate-300">
                <input
                  type="checkbox"
                  checked={profileForm.allowInternationalRemoteOnlyWhenIndiaExplicit}
                  onChange={(e) =>
                    updateProfileField(
                      'allowInternationalRemoteOnlyWhenIndiaExplicit',
                      e.target.checked
                    )
                  }
                  className="mt-0.5 rounded border-slate-600 bg-slate-950 text-indigo-500"
                />
                <span>
                  Strict international remote guard: allow international remote roles only when the
                  employer explicitly permits an India-based employee
                </span>
              </label>
            </div>

            <div>
              <label htmlFor="policy-preferredIndianCities" className={labelClass}>
                Preferred Indian Tech Hubs (comma-separated)
              </label>
              <input
                id="policy-preferredIndianCities"
                type="text"
                value={profileForm.preferredIndianCitiesText}
                onChange={(e) => updateProfileField('preferredIndianCitiesText', e.target.value)}
                placeholder="Bengaluru, Hyderabad, Pune, Delhi NCR, Mumbai, Chennai, Jaipur"
                className={inputClass}
              />
            </div>
          </section>

          <section className="rounded-2xl border border-slate-800 bg-slate-900/60 p-6 space-y-4">
            <h2 className="text-sm font-semibold text-white">Minimum Compensation Policy</h2>

            <div className="max-w-xs">
              <label htmlFor="policy-minTargetCompensationInrLpa" className={labelClass}>
                Minimum Target Compensation (INR LPA)
              </label>
              <input
                id="policy-minTargetCompensationInrLpa"
                type="number"
                step="0.5"
                min="0"
                max="500"
                value={profileForm.minTargetCompensationInrLpa}
                onChange={(e) => updateProfileField('minTargetCompensationInrLpa', e.target.value)}
                placeholder="e.g., 10.0"
                className={inputClass}
              />
            </div>

            <label className="flex items-start gap-2.5 text-xs text-slate-300">
              <input
                type="checkbox"
                checked={profileForm.includeUndisclosedCompensationInReviewQueue}
                onChange={(e) =>
                  updateProfileField(
                    'includeUndisclosedCompensationInReviewQueue',
                    e.target.checked
                  )
                }
                className="mt-0.5 rounded border-slate-600 bg-slate-950 text-indigo-500"
              />
              <span>Include undisclosed-compensation roles in a separate Manual Review group</span>
            </label>

            <div className="rounded-xl border border-amber-500/30 bg-amber-950/30 p-3.5 text-xs text-amber-200">
              <strong className="font-semibold text-amber-100">
                Compensation Honesty Guarantee:
              </strong>{' '}
              HireLens Apply never assumes an undisclosed salary meets your minimum target (e.g.,
              ₹10 LPA), and will never silently disqualify a role solely because compensation is
              undisclosed. Undisclosed postings are isolated into a separate review queue alongside
              verified-minimum and overlapping-range roles.
            </div>
          </section>

          <section className="rounded-2xl border border-slate-800 bg-slate-900/60 p-6 space-y-4">
            <div>
              <h2 className="text-sm font-semibold text-white">
                In-App Digest Notification Preferences
              </h2>
              <p className="mt-0.5 text-xs text-slate-400">
                Control deduplicated in-app digest alerts when scheduled discovery batches find new
                qualifying matches.
              </p>
            </div>

            <label className="flex items-start gap-2.5 text-xs text-slate-300">
              <input
                type="checkbox"
                checked={profileForm.inAppDigestEnabled}
                onChange={(e) => updateProfileField('inAppDigestEnabled', e.target.checked)}
                className="mt-0.5 rounded border-slate-600 bg-slate-950 text-indigo-500"
              />
              <span>Enable in-app digest notifications for new discovery batch matches</span>
            </label>

            <div className="max-w-xs">
              <label htmlFor="notif-minFitScore" className={labelClass}>
                Minimum Fit Score for Digest Alerts (0–100)
              </label>
              <input
                id="notif-minFitScore"
                type="number"
                min="0"
                max="100"
                value={profileForm.minFitScoreForDigest}
                onChange={(e) => updateProfileField('minFitScoreForDigest', e.target.value)}
                className={inputClass}
              />
            </div>

            <label className="flex items-start gap-2.5 text-xs text-slate-300">
              <input
                type="checkbox"
                checked={profileForm.includeUndisclosedInDigest}
                onChange={(e) => updateProfileField('includeUndisclosedInDigest', e.target.checked)}
                className="mt-0.5 rounded border-slate-600 bg-slate-950 text-indigo-500"
              />
              <span>
                Include undisclosed-compensation roles in digest alerts (always grouped separately
                from Verified ≥ ₹10 LPA)
              </span>
            </label>
          </section>

          {profileError && (
            <div
              role="alert"
              className="rounded-xl border border-rose-500/40 bg-rose-950/40 p-3 text-xs text-rose-200"
            >
              {profileError}
            </div>
          )}
          {profileNotice && (
            <div
              role="status"
              className="rounded-xl border border-emerald-500/40 bg-emerald-950/40 p-3 text-xs text-emerald-200"
            >
              {profileNotice}
            </div>
          )}

          <div className="flex justify-end">
            <button
              type="submit"
              disabled={saveProfileMutation.isPending}
              className="rounded-lg bg-indigo-600 px-5 py-2.5 text-sm font-medium text-white transition hover:bg-indigo-500 disabled:opacity-50"
            >
              {saveProfileMutation.isPending ? 'Saving…' : 'Save Eligibility Policy'}
            </button>
          </div>
        </form>
      )}

      {/* TAB 3: Reusable Answer Bank */}
      {activeTab === 'answers' && (
        <div className="grid gap-6 lg:grid-cols-12">
          {/* Create / Edit Form */}
          <form
            onSubmit={handleAnswerSubmit}
            className="space-y-4 rounded-2xl border border-slate-800 bg-slate-900/60 p-5 lg:col-span-5"
          >
            <div className="flex items-center justify-between">
              <h2 className="text-sm font-semibold text-white">
                {editingAnswerId ? 'Edit Reusable Answer' : 'Add Reusable Answer'}
              </h2>
              {editingAnswerId && (
                <button
                  type="button"
                  onClick={cancelEditAnswer}
                  className="text-xs text-slate-400 hover:text-slate-200"
                >
                  Cancel Edit
                </button>
              )}
            </div>

            <div className="grid gap-3 sm:grid-cols-2">
              <div>
                <label htmlFor="answer-category" className={labelClass}>
                  Category
                </label>
                <select
                  id="answer-category"
                  value={answerForm.category}
                  onChange={(e) =>
                    setAnswerForm((prev) => ({ ...prev, category: e.target.value }))
                  }
                  className={inputClass}
                >
                  {ANSWER_CATEGORIES.map((c) => (
                    <option key={c.value} value={c.value}>
                      {c.label}
                    </option>
                  ))}
                </select>
              </div>
              <div>
                <label htmlFor="answer-sensitivity" className={labelClass}>
                  Sensitivity Level
                </label>
                <select
                  id="answer-sensitivity"
                  value={answerForm.sensitivityLevel}
                  onChange={(e) => handleSensitivityChange(e.target.value)}
                  className={inputClass}
                >
                  {SENSITIVITY_LEVELS.map((s) => (
                    <option key={s.value} value={s.value}>
                      {s.label}
                    </option>
                  ))}
                </select>
              </div>
            </div>

            <div>
              <label htmlFor="answer-questionLabel" className={labelClass}>
                Question Label
              </label>
              <input
                id="answer-questionLabel"
                type="text"
                required
                value={answerForm.questionLabel}
                onChange={(e) => handleQuestionLabelChange(e.target.value)}
                placeholder="e.g., Are you legally authorized to work in India?"
                className={inputClass}
              />
            </div>

            <div>
              <label htmlFor="answer-questionKey" className={labelClass}>
                Question Key (unique slug)
              </label>
              <input
                id="answer-questionKey"
                type="text"
                required
                value={answerForm.questionKey}
                onChange={(e) => {
                  setKeyTouched(true);
                  setAnswerForm((prev) => ({ ...prev, questionKey: e.target.value }));
                }}
                placeholder="e.g., india_work_authorization"
                className={inputClass}
              />
            </div>

            <div>
              <label htmlFor="answer-alternativePhrasings" className={labelClass}>
                Alternative Phrasings (comma or newline separated)
              </label>
              <input
                id="answer-alternativePhrasings"
                type="text"
                value={answerForm.alternativePhrasingsText}
                onChange={(e) =>
                  setAnswerForm((prev) => ({
                    ...prev,
                    alternativePhrasingsText: e.target.value,
                  }))
                }
                placeholder="Legally eligible to work in India?, Do you have right to work in India?"
                className={inputClass}
              />
            </div>

            <div>
              <label htmlFor="answer-answerValue" className={labelClass}>
                Approved Reusable Answer
              </label>
              <textarea
                id="answer-answerValue"
                rows={4}
                required
                value={answerForm.answerValue}
                onChange={(e) =>
                  setAnswerForm((prev) => ({ ...prev, answerValue: e.target.value }))
                }
                placeholder="Enter your factual, verified answer..."
                className={inputClass}
              />
            </div>

            <div className="space-y-2 rounded-xl border border-slate-800 bg-slate-950/60 p-3">
              <label className="flex items-start gap-2 text-xs text-slate-300">
                <input
                  type="checkbox"
                  checked={
                    isMandatorySensitivity
                      ? true
                      : Boolean(answerForm.requiresConfirmationPerApplication)
                  }
                  disabled={isMandatorySensitivity}
                  onChange={(e) =>
                    setAnswerForm((prev) => ({
                      ...prev,
                      requiresConfirmationPerApplication: e.target.checked,
                    }))
                  }
                  className="mt-0.5 rounded border-slate-600 bg-slate-950 text-indigo-500 disabled:opacity-70"
                />
                <span>
                  Require explicit confirmation on every application
                  {isMandatorySensitivity && (
                    <span className="mt-0.5 block text-[11px] text-amber-300">
                      Mandatory for {answerForm.sensitivityLevel} entries — cannot be auto-submitted
                      without per-application review.
                    </span>
                  )}
                </span>
              </label>

              <label className="flex items-start gap-2 text-xs text-slate-300">
                <input
                  type="checkbox"
                  checked={Boolean(answerForm.verifiedByCandidate)}
                  onChange={(e) =>
                    setAnswerForm((prev) => ({
                      ...prev,
                      verifiedByCandidate: e.target.checked,
                    }))
                  }
                  className="mt-0.5 rounded border-slate-600 bg-slate-950 text-indigo-500"
                />
                <span>I verify this answer is factually accurate</span>
              </label>
            </div>

            {answerError && (
              <div
                role="alert"
                className="rounded-xl border border-rose-500/40 bg-rose-950/40 p-3 text-xs text-rose-200"
              >
                {answerError}
              </div>
            )}
            {answerNotice && (
              <div
                role="status"
                className="rounded-xl border border-emerald-500/40 bg-emerald-950/40 p-3 text-xs text-emerald-200"
              >
                {answerNotice}
              </div>
            )}

            <button
              type="submit"
              disabled={createAnswerMutation.isPending || updateAnswerMutation.isPending}
              className="w-full rounded-lg bg-indigo-600 px-4 py-2.5 text-xs font-medium text-white transition hover:bg-indigo-500 disabled:opacity-50"
            >
              {editingAnswerId
                ? updateAnswerMutation.isPending
                  ? 'Updating…'
                  : 'Update Answer'
                : createAnswerMutation.isPending
                ? 'Adding…'
                : 'Add to Answer Bank'}
            </button>
          </form>

          {/* Saved Answers List & Filters */}
          <section className="space-y-4 lg:col-span-7">
            <div className="flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-slate-800 bg-slate-900/60 p-4">
              <div>
                <h2 className="text-sm font-semibold text-white">
                  Saved Answers ({totalAnswers})
                </h2>
                <p className="text-xs text-slate-400">
                  Filter by category or sensitivity level.
                </p>
              </div>
              <div className="flex flex-wrap gap-2">
                <select
                  aria-label="Filter by category"
                  value={filterCategory}
                  onChange={(e) => setFilterCategory(e.target.value)}
                  className="rounded-lg border border-slate-700 bg-slate-950 px-2.5 py-1.5 text-xs text-slate-200 focus:border-indigo-500 focus:outline-none"
                >
                  <option value="">All Categories</option>
                  {ANSWER_CATEGORIES.map((c) => (
                    <option key={c.value} value={c.value}>
                      {c.label}
                    </option>
                  ))}
                </select>
                <select
                  aria-label="Filter by sensitivity level"
                  value={filterSensitivity}
                  onChange={(e) => setFilterSensitivity(e.target.value)}
                  className="rounded-lg border border-slate-700 bg-slate-950 px-2.5 py-1.5 text-xs text-slate-200 focus:border-indigo-500 focus:outline-none"
                >
                  <option value="">All Sensitivities</option>
                  {SENSITIVITY_LEVELS.map((s) => (
                    <option key={s.value} value={s.value}>
                      {s.label}
                    </option>
                  ))}
                </select>
              </div>
            </div>

            {answersQuery.isError && (
              <div
                role="alert"
                className="rounded-xl border border-rose-500/40 bg-rose-950/40 p-4 text-xs text-rose-200"
              >
                {formatApiError(answersQuery.error, 'Could not load answer bank entries.')}
              </div>
            )}

            {!answersQuery.isLoading && !answersQuery.isError && answers.length === 0 && (
              <div className="rounded-2xl border border-dashed border-slate-800 bg-slate-900/40 p-8 text-center text-xs text-slate-400">
                No reusable answers match your current filter. Add your first verified answer on
                the left.
              </div>
            )}

            <div className="space-y-3">
              {answers.map((entry) => (
                <article
                  key={entry.id}
                  className="rounded-2xl border border-slate-800 bg-slate-900/60 p-4"
                >
                  <div className="flex flex-wrap items-start justify-between gap-2">
                    <div className="space-y-1">
                      <div className="flex flex-wrap items-center gap-2">
                        <SensitivityBadge level={entry.sensitivityLevel} />
                        <span className="rounded-full border border-slate-700 bg-slate-950 px-2 py-0.5 text-[10px] font-medium text-slate-300">
                          {entry.category}
                        </span>
                        {entry.requiresConfirmationPerApplication && (
                          <span className="rounded-full border border-amber-500/30 bg-amber-950/40 px-2 py-0.5 text-[10px] font-medium text-amber-200">
                            Confirm Per Application
                          </span>
                        )}
                        {entry.verifiedByCandidate && (
                          <span className="rounded-full border border-emerald-500/30 bg-emerald-950/40 px-2 py-0.5 text-[10px] font-medium text-emerald-300">
                            Verified
                          </span>
                        )}
                      </div>
                      <h3 className="text-sm font-medium text-white">{entry.questionLabel}</h3>
                      <p className="font-mono text-[11px] text-slate-500">{entry.questionKey}</p>
                    </div>
                    <div className="flex items-center gap-2">
                      <button
                        type="button"
                        onClick={() => startEditAnswer(entry)}
                        className="rounded-lg border border-slate-700 bg-slate-950 px-2.5 py-1 text-xs text-slate-200 hover:border-slate-600 hover:bg-slate-800"
                      >
                        Edit
                      </button>
                      <button
                        type="button"
                        onClick={() => deleteAnswerMutation.mutate(entry.id)}
                        disabled={deleteAnswerMutation.isPending}
                        className="rounded-lg border border-rose-500/30 bg-rose-950/40 px-2.5 py-1 text-xs text-rose-200 hover:bg-rose-900/50 disabled:opacity-50"
                      >
                        Delete
                      </button>
                    </div>
                  </div>

                  <p className="mt-3 whitespace-pre-wrap rounded-lg border border-slate-800/80 bg-slate-950/70 p-3 text-xs text-slate-200">
                    {entry.answerValue}
                  </p>

                  {entry.alternativePhrasings?.length > 0 && (
                    <p className="mt-2 text-[11px] text-slate-400">
                      Also matches: {entry.alternativePhrasings.join(' · ')}
                    </p>
                  )}
                </article>
              ))}
            </div>
          </section>
        </div>
      )}
    </div>
  );
}
