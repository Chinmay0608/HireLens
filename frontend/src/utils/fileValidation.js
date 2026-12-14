export const MAX_FILE_SIZE_BYTES = 5 * 1024 * 1024;
export const ALLOWED_EXTENSIONS = ['.pdf', '.docx'];

export const SENIORITY_PROFILES = [
  { value: 'ENTRY_LEVEL', label: 'Entry-Level', hint: '1–2 pages · Projects may satisfy experience' },
  { value: 'MID_LEVEL', label: 'Mid-Level', hint: '1–2 pages · 280–1,400 words' },
  { value: 'SENIOR', label: 'Senior / Staff', hint: '1–3 pages · 380–2,200 words' },
  { value: 'LEADERSHIP', label: 'Leadership / Exec', hint: '2–4 pages · 450–2,800 words' },
  { value: 'ACADEMIC_CV', label: 'Academic / Research CV', hint: '1–10 pages · Extended CV length' },
];

export function validateResumeFile(file) {
  if (!file) {
    return { valid: false, error: 'Please select a PDF or DOCX resume file.' };
  }

  const lowerName = (file.name || '').toLowerCase();
  const hasAllowedExtension = ALLOWED_EXTENSIONS.some((ext) => lowerName.endsWith(ext));
  if (!hasAllowedExtension) {
    return {
      valid: false,
      error: 'Unsupported file extension. Only .pdf and .docx resumes are accepted.',
    };
  }

  if (file.size === 0) {
    return { valid: false, error: 'The selected file is empty (0 bytes).' };
  }

  if (file.size > MAX_FILE_SIZE_BYTES) {
    return {
      valid: false,
      error: `File size (${formatFileSize(file.size)}) exceeds the 5 MB limit.`,
    };
  }

  return { valid: true, error: null };
}

export function formatFileSize(bytes) {
  if (bytes == null || Number.isNaN(bytes)) return '0 B';
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
}

export function formatTimestamp(isoString) {
  if (!isoString) return 'Just now';
  try {
    return new Intl.DateTimeFormat(undefined, {
      month: 'short',
      day: 'numeric',
      year: 'numeric',
      hour: '2-digit',
      minute: '2-digit',
    }).format(new Date(isoString));
  } catch {
    return isoString;
  }
}

export function getScoreTone(score) {
  if (score >= 80) {
    return {
      badge: 'border-emerald-500/30 bg-emerald-500/10 text-emerald-300',
      bar: 'bg-emerald-500',
      text: 'text-emerald-300',
      label: 'Strong Structure',
    };
  }
  if (score >= 60) {
    return {
      badge: 'border-amber-500/30 bg-amber-500/10 text-amber-300',
      bar: 'bg-amber-500',
      text: 'text-amber-300',
      label: 'Needs Attention',
    };
  }
  return {
    badge: 'border-rose-500/30 bg-rose-500/10 text-rose-300',
    bar: 'bg-rose-500',
    text: 'text-rose-300',
    label: 'Structural Risks',
  };
}
