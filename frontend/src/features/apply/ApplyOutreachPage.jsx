import { useCallback, useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { listResumes } from '../upload/api/resumeApi.js';
import { ApplyTopBar } from './ApplyTopBar.jsx';
import { useApplyEvents } from './hooks/useApplyEvents.js';
import {
  autoPrepareOutreachBatch,
  deleteOutreachDraft,
  downloadOutreachResumePdf,
  extractOutreachContacts,
  generateOutreachDraft,
  listOutreachDrafts,
  updateOutreachDraft,
  updateOutreachStatus,
} from './api/applyOutreachApi.js';

const STATUS_BADGE = {
  DRAFT: 'border-amber-500/40 bg-amber-950/40 text-amber-200',
  OPENED_IN_GMAIL: 'border-sky-500/40 bg-sky-950/50 text-sky-200',
  SENT: 'border-emerald-500/40 bg-emerald-950/50 text-emerald-200',
  REPLIED: 'border-indigo-400/50 bg-indigo-950/60 text-indigo-100',
  ARCHIVED: 'border-slate-800 bg-slate-950 text-slate-400',
};

const TYPE_LABEL = {
  COLD_EMAIL: 'Cold Email',
  REFERRAL_REQUEST: 'Referral Request',
};

const CONTACT_SOURCE_LABEL = {
  EXTRACTED_FROM_JD: 'Email found in job post',
  DISCOVERED_ON_SITE: 'Email found on company site',
  EXTRACTED_FROM_POST: 'Email found in social post',
  MANUAL: 'Custom recipient',
  NEEDS_RECIPIENT_EMAIL: 'Public email hidden — search link ready',
};

const EMPTY_LIST = [];

export function ApplyOutreachPage() {
  const queryClient = useQueryClient();

  const [command, setCommand] = useState(
    'Find hiring contacts & prepare cold emails for my top matched roles'
  );
  const [outreachType, setOutreachType] = useState('COLD_EMAIL');
  const [selectedResumeId, setSelectedResumeId] = useState('');

  // Optional collapsible manual post / recipient override
  const [showManualForm, setShowManualForm] = useState(false);
  const [postText, setPostText] = useState('');
  const [sourcePostUrl, setSourcePostUrl] = useState('');
  const [recipientName, setRecipientName] = useState('');
  const [recipientEmail, setRecipientEmail] = useState('');
  const [company, setCompany] = useState('');
  const [roleTitle, setRoleTitle] = useState('');

  const [statusFilter, setStatusFilter] = useState('ALL');
  const [activeDraftId, setActiveDraftId] = useState(null);
  const [editSubject, setEditSubject] = useState('');
  const [editBody, setEditBody] = useState('');
  const [editRecipientName, setEditRecipientName] = useState('');
  const [editRecipientEmail, setEditRecipientEmail] = useState('');

  const [bannerError, setBannerError] = useState(null);
  const [bannerNotice, setBannerNotice] = useState(null);

  const draftsQuery = useQuery({
    queryKey: ['apply-outreach-drafts'],
    queryFn: () => listOutreachDrafts(),
  });

  const resumesQuery = useQuery({
    queryKey: ['resumes', 0, 20],
    queryFn: () => listResumes({ page: 0, size: 20 }),
  });

  const handleLiveEvent = useCallback(
    (ev) => {
      if (ev?.eventType === 'OUTREACH_UPDATED') {
        queryClient.invalidateQueries({ queryKey: ['apply-outreach-drafts'] });
      }
    },
    [queryClient]
  );

  useApplyEvents({ enabled: true, onEvent: handleLiveEvent });

  const drafts = draftsQuery.data?.drafts ?? EMPTY_LIST;
  const stats = draftsQuery.data?.stats ?? {
    totalCount: 0,
    draftCount: 0,
    openedCount: 0,
    sentCount: 0,
    repliedCount: 0,
  };
  const resumes = resumesQuery.data?.items ?? resumesQuery.data?.content ?? EMPTY_LIST;

  useEffect(() => {
    if (!selectedResumeId && resumes.length > 0) {
      setSelectedResumeId(resumes[0].id || resumes[0].resumeId || '');
    }
  }, [resumes, selectedResumeId]);

  const filteredDrafts =
    statusFilter === 'ALL' ? drafts : drafts.filter((d) => d.status === statusFilter);

  const selectedDraft =
    drafts.find((d) => d.id === activeDraftId) ?? filteredDrafts[0] ?? drafts[0] ?? null;

  useEffect(() => {
    if (!selectedDraft) {
      setEditSubject('');
      setEditBody('');
      setEditRecipientName('');
      setEditRecipientEmail('');
      return;
    }
    setActiveDraftId(selectedDraft.id);
    setEditSubject(selectedDraft.subject || '');
    setEditBody(selectedDraft.body || '');
    setEditRecipientName(selectedDraft.recipientName || '');
    setEditRecipientEmail(selectedDraft.recipientEmail || '');
  }, [selectedDraft]);

  const autoPrepareMutation = useMutation({
    mutationFn: () =>
      autoPrepareOutreachBatch({
        command: command.trim() || null,
        outreachType,
        maxDrafts: 10,
        resumeId: selectedResumeId || null,
      }),
    onSuccess: (res) => {
      setBannerError(null);
      if (res.createdDrafts?.length > 0) {
        setActiveDraftId(res.createdDrafts[0].id);
        setBannerNotice(
          `Prepared ${res.createdCount} outreach email(s) for your approval (scanned ${res.scannedJobsCount} roles). Review each card below before sending.`
        );
      } else if (res.skippedExistingCount > 0) {
        setBannerNotice(
          `All ${res.scannedJobsCount} active roles already have outreach drafts ready in your approval queue below.`
        );
      } else {
        setBannerNotice('No active jobs discovered yet to prepare emails for.');
      }
      queryClient.invalidateQueries({ queryKey: ['apply-outreach-drafts'] });
    },
    onError: (err) => setBannerError(err?.message || 'Failed to auto-prepare outreach emails.'),
  });

  const extractMutation = useMutation({
    mutationFn: () => extractOutreachContacts(postText),
    onSuccess: (res) => {
      setBannerError(null);
      if (res.primaryEmail) setRecipientEmail(res.primaryEmail);
      if (res.postUrl) setSourcePostUrl(res.postUrl);
      if (res.inferredCompany) setCompany(res.inferredCompany);
      if (res.inferredRole) setRoleTitle(res.inferredRole);
      if (res.suggestedType) setOutreachType(res.suggestedType);
      setBannerNotice(
        res.primaryEmail
          ? `Extracted ${res.primaryEmail} from pasted post.`
          : 'Parsed post details.'
      );
    },
    onError: (err) => setBannerError(err?.message || 'Could not extract contact details.'),
  });

  const manualGenerateMutation = useMutation({
    mutationFn: () =>
      generateOutreachDraft({
        outreachType,
        recipientName: recipientName.trim() || null,
        recipientEmail: recipientEmail.trim() || null,
        company: company.trim() || null,
        roleTitle: roleTitle.trim() || null,
        sourcePostUrl: sourcePostUrl.trim() || null,
        sourcePostText: postText.trim() || null,
        resumeId: selectedResumeId || null,
      }),
    onSuccess: (created) => {
      setBannerError(null);
      setActiveDraftId(created.id);
      setShowManualForm(false);
      setBannerNotice(`Prepared draft for ${created.company} — ready for your approval below.`);
      queryClient.invalidateQueries({ queryKey: ['apply-outreach-drafts'] });
    },
    onError: (err) => setBannerError(err?.message || 'Failed to generate outreach draft.'),
  });

  const saveEditMutation = useMutation({
    mutationFn: () =>
      updateOutreachDraft(selectedDraft.id, {
        recipientName: editRecipientName.trim() || null,
        recipientEmail: editRecipientEmail.trim() || null,
        company: selectedDraft.company,
        roleTitle: selectedDraft.roleTitle,
        subject: editSubject.trim(),
        body: editBody.trim(),
      }),
    onSuccess: () => {
      setBannerError(null);
      setBannerNotice('Saved changes to draft.');
      queryClient.invalidateQueries({ queryKey: ['apply-outreach-drafts'] });
    },
    onError: (err) => setBannerError(err?.message || 'Could not save edits.'),
  });

  const statusMutation = useMutation({
    mutationFn: ({ id, status }) => updateOutreachStatus(id, status),
    onSuccess: (updated) => {
      setBannerError(null);
      setBannerNotice(`Marked "${updated.company}" outreach as ${updated.status}.`);
      queryClient.invalidateQueries({ queryKey: ['apply-outreach-drafts'] });
    },
    onError: (err) => setBannerError(err?.message || 'Failed to update outreach status.'),
  });

  const deleteMutation = useMutation({
    mutationFn: (id) => deleteOutreachDraft(id),
    onSuccess: () => {
      setBannerError(null);
      setActiveDraftId(null);
      setBannerNotice('Removed outreach draft from queue.');
      queryClient.invalidateQueries({ queryKey: ['apply-outreach-drafts'] });
    },
    onError: (err) => setBannerError(err?.message || 'Failed to remove draft.'),
  });

  const handleApproveAndOpenGmail = async () => {
    if (!selectedDraft) return;
    const hasEdits =
      editSubject !== (selectedDraft.subject || '') ||
      editBody !== (selectedDraft.body || '') ||
      editRecipientEmail !== (selectedDraft.recipientEmail || '') ||
      editRecipientName !== (selectedDraft.recipientName || '');

    if (hasEdits) {
      await updateOutreachDraft(selectedDraft.id, {
        recipientName: editRecipientName.trim() || null,
        recipientEmail: editRecipientEmail.trim() || null,
        company: selectedDraft.company,
        roleTitle: selectedDraft.roleTitle,
        subject: editSubject.trim(),
        body: editBody.trim(),
      });
    }

    const to = encodeURIComponent((editRecipientEmail || '').trim());
    const su = encodeURIComponent((editSubject || '').trim());
    const body = encodeURIComponent((editBody || '').trim());
    const gmailUrl = `https://mail.google.com/mail/?view=cm&fs=1${to ? `&to=${to}` : ''}${su ? `&su=${su}` : ''}${body ? `&body=${body}` : ''}`;
    window.open(gmailUrl, '_blank', 'noopener,noreferrer');
    if (selectedDraft.status === 'DRAFT') {
      statusMutation.mutate({ id: selectedDraft.id, status: 'OPENED_IN_GMAIL' });
    }
  };

  const handleCopyEmail = async () => {
    if (!selectedDraft) return;
    try {
      await navigator.clipboard.writeText(`Subject: ${editSubject}\n\n${editBody}`);
      setBannerNotice('Copied subject & email body to clipboard.');
    } catch {
      setBannerError('Clipboard copy failed — copy directly from the editor.');
    }
  };

  const handleDownloadResume = async () => {
    if (!selectedDraft) return;
    try {
      await downloadOutreachResumePdf(
        selectedDraft.id,
        selectedDraft.resumeFilename || 'Chinmay_Maheshwari_Resume.pdf'
      );
      setBannerNotice(
        `Downloaded ${selectedDraft.resumeFilename || 'resume PDF'} — drag it into the Gmail compose window.`
      );
    } catch (err) {
      setBannerError(err?.message || 'Failed to download attached resume PDF.');
    }
  };

  return (
    <div className="mx-auto max-w-6xl space-y-5 px-4 py-6">
      <ApplyTopBar />

      {bannerError && (
        <div
          role="alert"
          className="rounded-xl border border-rose-500/40 bg-rose-950/40 px-4 py-3 text-sm text-rose-200"
        >
          {bannerError}
        </div>
      )}

      {bannerNotice && (
        <div className="rounded-xl border border-emerald-500/40 bg-emerald-950/30 px-4 py-3 text-sm text-emerald-200">
          {bannerNotice}
        </div>
      )}

      {/* Single-Command Auto-Discovery & Prepare Bar */}
      <section className="rounded-2xl border border-slate-800 bg-slate-900/70 p-5 shadow-lg">
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div>
            <h1 className="text-xl font-semibold text-white">
              Cold Mailing & Referral Approval Queue
            </h1>
            <p className="mt-1 text-xs text-slate-400">
              One click automatically finds contacts from your matched jobs & company pages and prepares tailored emails from your resume — nothing is ever sent without your approval.
            </p>
          </div>
          <div className="flex flex-wrap gap-2 text-xs">
            <span className="rounded-full border border-amber-500/40 bg-amber-950/40 px-3 py-1 text-amber-200">
              Pending Approval: {stats.draftCount}
            </span>
            <span className="rounded-full border border-sky-500/40 bg-sky-950/40 px-3 py-1 text-sky-200">
              Opened: {stats.openedCount}
            </span>
            <span className="rounded-full border border-emerald-500/40 bg-emerald-950/40 px-3 py-1 text-emerald-200">
              Sent: {stats.sentCount}
            </span>
            <span className="rounded-full border border-indigo-400/50 bg-indigo-950/50 px-3 py-1 text-indigo-100">
              Replied: {stats.repliedCount}
            </span>
          </div>
        </div>

        <div className="mt-4 flex flex-col gap-3 md:flex-row">
          <input
            aria-label="Outreach preparation command"
            type="text"
            value={command}
            onChange={(e) => setCommand(e.target.value)}
            placeholder="Find contacts & prepare tailored cold emails for my active roles"
            className="flex-1 rounded-xl border border-slate-700 bg-slate-950 px-4 py-2.5 text-sm text-white placeholder:text-slate-500 focus:border-indigo-500 focus:outline-none"
          />
          <button
            type="button"
            disabled={autoPrepareMutation.isPending}
            onClick={() => autoPrepareMutation.mutate()}
            className="rounded-xl bg-indigo-600 px-5 py-2.5 text-sm font-semibold text-white shadow hover:bg-indigo-500 disabled:opacity-50"
          >
            {autoPrepareMutation.isPending
              ? 'Finding Contacts & Drafting...'
              : 'Auto-Find & Prepare Emails'}
          </button>
        </div>

        <div className="mt-3 flex flex-wrap items-center justify-between gap-3 text-xs">
          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              onClick={() => setOutreachType('COLD_EMAIL')}
              className={`rounded-lg px-3 py-1 font-medium transition ${
                outreachType === 'COLD_EMAIL'
                  ? 'bg-indigo-600 text-white'
                  : 'border border-slate-700 bg-slate-950 text-slate-300 hover:bg-slate-800'
              }`}
            >
              Cold Application Email
            </button>
            <button
              type="button"
              onClick={() => setOutreachType('REFERRAL_REQUEST')}
              className={`rounded-lg px-3 py-1 font-medium transition ${
                outreachType === 'REFERRAL_REQUEST'
                  ? 'bg-indigo-600 text-white'
                  : 'border border-slate-700 bg-slate-950 text-slate-300 hover:bg-slate-800'
              }`}
            >
              Referral Request
            </button>

            <label className="ml-2 flex items-center gap-1.5 text-slate-400">
              Resume
              <select
                aria-label="Resume for Grounding & Attachment"
                value={selectedResumeId}
                onChange={(e) => setSelectedResumeId(e.target.value)}
                className="rounded-lg border border-slate-700 bg-slate-950 px-2.5 py-1 text-xs text-white"
              >
                <option value="">Latest uploaded resume</option>
                {resumes.map((r) => {
                  const rid = r.id || r.resumeId;
                  return (
                    <option key={rid} value={rid}>
                      {r.originalFileName || r.fileName || rid}
                    </option>
                  );
                })}
              </select>
            </label>
          </div>

          <button
            type="button"
            onClick={() => setShowManualForm((prev) => !prev)}
            className="text-xs text-indigo-300 hover:text-indigo-200 underline"
          >
            {showManualForm
              ? 'Hide manual LinkedIn/X post form'
              : '+ Paste a specific LinkedIn/X post manually'}
          </button>
        </div>

        {showManualForm && (
          <div className="mt-4 grid gap-3 rounded-xl border border-slate-800 bg-slate-950/70 p-4 md:grid-cols-2">
            <div>
              <label
                htmlFor="outreach-post-text"
                className="mb-1 block text-xs font-medium text-slate-300"
              >
                LinkedIn / X Hiring or Referral Post
              </label>
              <textarea
                id="outreach-post-text"
                rows={4}
                value={postText}
                onChange={(e) => setPostText(e.target.value)}
                placeholder="Paste post text here..."
                className="w-full rounded-xl border border-slate-700 bg-slate-900 px-3 py-2 text-xs text-slate-100"
              />
              <button
                type="button"
                disabled={!postText.trim() || extractMutation.isPending}
                onClick={() => extractMutation.mutate()}
                className="mt-1.5 rounded-lg border border-slate-700 bg-slate-800 px-3 py-1 text-xs text-slate-200 hover:bg-slate-700 disabled:opacity-50"
              >
                {extractMutation.isPending ? 'Extracting...' : 'Extract Contact & Details'}
              </button>
            </div>
            <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
              <input
                aria-label="Manual recipient name"
                type="text"
                value={recipientName}
                onChange={(e) => setRecipientName(e.target.value)}
                placeholder="Recipient Name (optional)"
                className="rounded-lg border border-slate-700 bg-slate-900 px-3 py-1.5 text-xs text-white"
              />
              <input
                aria-label="Manual recipient email"
                type="email"
                value={recipientEmail}
                onChange={(e) => setRecipientEmail(e.target.value)}
                placeholder="Recipient Email"
                className="rounded-lg border border-slate-700 bg-slate-900 px-3 py-1.5 text-xs text-white"
              />
              <input
                aria-label="Manual company"
                type="text"
                value={company}
                onChange={(e) => setCompany(e.target.value)}
                placeholder="Company"
                className="rounded-lg border border-slate-700 bg-slate-900 px-3 py-1.5 text-xs text-white"
              />
              <input
                aria-label="Manual role title"
                type="text"
                value={roleTitle}
                onChange={(e) => setRoleTitle(e.target.value)}
                placeholder="Role Title"
                className="rounded-lg border border-slate-700 bg-slate-900 px-3 py-1.5 text-xs text-white"
              />
              <div className="sm:col-span-2 flex justify-end pt-1">
                <button
                  type="button"
                  disabled={manualGenerateMutation.isPending}
                  onClick={() => manualGenerateMutation.mutate()}
                  className="rounded-lg bg-indigo-600 px-4 py-1.5 text-xs font-semibold text-white hover:bg-indigo-500 disabled:opacity-50"
                >
                  {manualGenerateMutation.isPending ? 'Preparing...' : 'Prepare Draft'}
                </button>
              </div>
            </div>
          </div>
        )}
      </section>

      {/* Approval Queue + Email Preview/Approval Panel */}
      <div className="grid gap-5 lg:grid-cols-12">
        <section className="rounded-2xl border border-slate-800 bg-slate-900/70 p-4 lg:col-span-5">
          <div className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-800 pb-3">
            <h2 className="text-sm font-semibold text-white">Prepared Emails</h2>
            <div className="flex flex-wrap gap-1">
              {['ALL', 'DRAFT', 'OPENED_IN_GMAIL', 'SENT', 'REPLIED'].map((st) => (
                <button
                  key={st}
                  type="button"
                  onClick={() => setStatusFilter(st)}
                  className={`rounded-md px-2 py-0.5 text-[11px] font-medium ${
                    statusFilter === st
                      ? 'bg-indigo-600 text-white'
                      : 'bg-slate-950 text-slate-400 hover:text-white'
                  }`}
                >
                  {st === 'ALL' ? 'All' : st === 'DRAFT' ? 'Pending' : st.replaceAll('_', ' ')}
                </button>
              ))}
            </div>
          </div>

          <div className="mt-3 max-h-[500px] space-y-2 overflow-y-auto pr-1">
            {filteredDrafts.length === 0 ? (
              <div className="py-10 text-center text-xs text-slate-500">
                Click <strong className="text-slate-300">Auto-Find & Prepare Emails</strong> above to build your approval queue automatically.
              </div>
            ) : (
              filteredDrafts.map((d) => {
                const isSelected = selectedDraft?.id === d.id;
                return (
                  <button
                    key={d.id}
                    type="button"
                    onClick={() => setActiveDraftId(d.id)}
                    className={`w-full rounded-xl border p-3 text-left transition ${
                      isSelected
                        ? 'border-indigo-500 bg-indigo-950/30'
                        : 'border-slate-800 bg-slate-950/70 hover:border-slate-700'
                    }`}
                  >
                    <div className="flex items-start justify-between gap-2">
                      <div>
                        <div className="text-xs font-semibold text-white">{d.company}</div>
                        <div className="text-[11px] text-slate-400">{d.roleTitle}</div>
                      </div>
                      <span
                        className={`rounded-full border px-2 py-0.5 text-[10px] font-medium ${
                          STATUS_BADGE[d.status] || STATUS_BADGE.DRAFT
                        }`}
                      >
                        {d.status === 'DRAFT' ? 'NEEDS APPROVAL' : d.status}
                      </span>
                    </div>
                    <div className="mt-1.5 flex items-center justify-between text-[11px] text-slate-400">
                      <span>{d.recipientEmail || 'No public email yet'}</span>
                      <span>{TYPE_LABEL[d.outreachType] || d.outreachType}</span>
                    </div>
                  </button>
                );
              })
            )}
          </div>
        </section>

        <section className="rounded-2xl border border-slate-800 bg-slate-900/70 p-4 lg:col-span-7">
          {!selectedDraft ? (
            <div className="flex h-full min-h-[320px] items-center justify-center text-xs text-slate-500">
              Select a prepared email from the left queue to review and approve.
            </div>
          ) : (
            <div className="space-y-3">
              <div className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-800 pb-3">
                <div>
                  <h2 className="text-sm font-semibold text-white">
                    Approval Preview — {selectedDraft.company} ({selectedDraft.roleTitle})
                  </h2>
                  <p className="text-[11px] text-slate-400">
                    {CONTACT_SOURCE_LABEL[selectedDraft.contactSource] || 'Ready for review'}
                    {selectedDraft.resumeFilename ? ` · Attachment: ${selectedDraft.resumeFilename}` : ''}
                  </p>
                </div>
                {selectedDraft.contactSearchUrl && !editRecipientEmail && (
                  <a
                    href={selectedDraft.contactSearchUrl}
                    target="_blank"
                    rel="noreferrer"
                    className="rounded-lg border border-amber-500/40 bg-amber-950/40 px-2.5 py-1 text-[11px] font-medium text-amber-200 hover:bg-amber-900/40"
                  >
                    Find Contact Email ↗
                  </a>
                )}
              </div>

              <div className="grid gap-2 sm:grid-cols-2">
                <div>
                  <label htmlFor="edit-recipient-name" className="mb-1 block text-[11px] text-slate-400">
                    To Name
                  </label>
                  <input
                    id="edit-recipient-name"
                    type="text"
                    value={editRecipientName}
                    onChange={(e) => setEditRecipientName(e.target.value)}
                    placeholder="Hiring Team / Founder"
                    className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-1.5 text-xs text-white"
                  />
                </div>
                <div>
                  <label htmlFor="edit-recipient-email" className="mb-1 block text-[11px] text-slate-400">
                    To Email
                  </label>
                  <input
                    id="edit-recipient-email"
                    type="email"
                    value={editRecipientEmail}
                    onChange={(e) => setEditRecipientEmail(e.target.value)}
                    placeholder="Auto-filled when found publicly"
                    className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-1.5 text-xs text-white"
                  />
                </div>
              </div>

              <div>
                <label htmlFor="edit-subject" className="mb-1 block text-[11px] text-slate-400">
                  Subject
                </label>
                <input
                  id="edit-subject"
                  type="text"
                  value={editSubject}
                  onChange={(e) => setEditSubject(e.target.value)}
                  className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-1.5 text-xs text-white"
                />
              </div>

              <div>
                <label htmlFor="edit-body" className="mb-1 block text-[11px] text-slate-400">
                  Prepared Email Body
                </label>
                <textarea
                  id="edit-body"
                  rows={10}
                  value={editBody}
                  onChange={(e) => setEditBody(e.target.value)}
                  className="w-full rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-xs leading-relaxed text-slate-100"
                />
              </div>

              {selectedDraft.groundingHighlights?.length > 0 && (
                <div className="rounded-xl border border-slate-800 bg-slate-950/70 p-2.5">
                  <div className="text-[11px] font-medium text-emerald-300">
                    Verified Resume Grounding ({selectedDraft.generationMode})
                  </div>
                  <ul className="mt-1 space-y-1 text-[11px] text-slate-400">
                    {selectedDraft.groundingHighlights.map((h, idx) => (
                      <li key={idx}>• {h}</li>
                    ))}
                  </ul>
                </div>
              )}

              <div className="flex flex-wrap items-center justify-between gap-2 pt-1">
                <div className="flex flex-wrap gap-2">
                  <button
                    type="button"
                    onClick={handleApproveAndOpenGmail}
                    className="rounded-xl bg-emerald-600 px-4 py-2 text-xs font-semibold text-white hover:bg-emerald-500"
                  >
                    Approve & Open in Gmail
                  </button>
                  {selectedDraft.resumeId && (
                    <button
                      type="button"
                      onClick={handleDownloadResume}
                      className="rounded-xl border border-slate-700 bg-slate-800 px-3 py-2 text-xs font-medium text-slate-200 hover:bg-slate-700"
                    >
                      Download Resume PDF
                    </button>
                  )}
                  <button
                    type="button"
                    onClick={handleCopyEmail}
                    className="rounded-xl border border-slate-700 bg-slate-950 px-3 py-2 text-xs font-medium text-slate-300 hover:bg-slate-800"
                  >
                    Copy
                  </button>
                  <button
                    type="button"
                    disabled={saveEditMutation.isPending}
                    onClick={() => saveEditMutation.mutate()}
                    className="rounded-xl border border-indigo-500/40 bg-indigo-950/50 px-3 py-2 text-xs font-medium text-indigo-200 hover:bg-indigo-900/50 disabled:opacity-50"
                  >
                    {saveEditMutation.isPending ? 'Saving...' : 'Save Edits'}
                  </button>
                </div>

                <div className="flex flex-wrap gap-2">
                  <button
                    type="button"
                    onClick={() =>
                      statusMutation.mutate({ id: selectedDraft.id, status: 'SENT' })
                    }
                    className="rounded-lg border border-emerald-500/40 px-2.5 py-1.5 text-xs font-medium text-emerald-300 hover:bg-emerald-950/40"
                  >
                    Mark Sent
                  </button>
                  <button
                    type="button"
                    onClick={() =>
                      statusMutation.mutate({ id: selectedDraft.id, status: 'REPLIED' })
                    }
                    className="rounded-lg border border-indigo-500/40 px-2.5 py-1.5 text-xs font-medium text-indigo-200 hover:bg-indigo-950/40"
                  >
                    Got Reply
                  </button>
                  <button
                    type="button"
                    onClick={() => deleteMutation.mutate(selectedDraft.id)}
                    className="rounded-lg border border-rose-500/40 px-2.5 py-1.5 text-xs font-medium text-rose-300 hover:bg-rose-950/40"
                  >
                    Skip / Delete
                  </button>
                </div>
              </div>
            </div>
          )}
        </section>
      </div>
    </div>
  );
}
