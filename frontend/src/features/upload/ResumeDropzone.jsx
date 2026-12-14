import { useRef, useState } from 'react';
import {
  formatFileSize,
  SENIORITY_PROFILES,
  validateResumeFile,
} from '../../utils/fileValidation.js';

export function ResumeDropzone({
  onUpload,
  isUploading,
  uploadProgress,
  uploadError,
  lastUploaded,
  onClearFeedback,
}) {
  const inputRef = useRef(null);
  const [isDragging, setIsDragging] = useState(false);
  const [validationError, setValidationError] = useState(null);
  const [seniorityProfile, setSeniorityProfile] = useState('MID_LEVEL');
  const [selectedFileName, setSelectedFileName] = useState(null);

  const selectedProfileMeta =
    SENIORITY_PROFILES.find((p) => p.value === seniorityProfile) ?? SENIORITY_PROFILES[1];

  function handleFileCandidate(file) {
    setValidationError(null);
    if (typeof onClearFeedback === 'function') {
      onClearFeedback();
    }

    const result = validateResumeFile(file);
    if (!result.valid) {
      setValidationError(result.error);
      setSelectedFileName(null);
      return;
    }

    setSelectedFileName(`${file.name} (${formatFileSize(file.size)})`);
    onUpload(file, seniorityProfile);
  }

  function handleInputChange(event) {
    const file = event.target.files?.[0];
    if (file) {
      handleFileCandidate(file);
    }
    event.target.value = '';
  }

  function handleDrop(event) {
    event.preventDefault();
    setIsDragging(false);
    if (isUploading) return;
    const file = event.dataTransfer.files?.[0];
    if (file) {
      handleFileCandidate(file);
    }
  }

  function handleDragOver(event) {
    event.preventDefault();
    if (!isUploading) {
      setIsDragging(true);
    }
  }

  function handleDragLeave(event) {
    event.preventDefault();
    setIsDragging(false);
  }

  return (
    <section className="rounded-xl border border-slate-800 bg-slate-900/70 p-5">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <h2 className="text-sm font-semibold text-white">Upload Resume</h2>
          <p className="mt-0.5 text-xs text-slate-400">
            PDF or DOCX up to 5 MB · Verified by file signature
          </p>
        </div>
        <div className="flex flex-col items-end gap-1">
          <label htmlFor="seniority-profile" className="text-[11px] font-medium text-slate-400">
            Length Profile
          </label>
          <select
            id="seniority-profile"
            value={seniorityProfile}
            disabled={isUploading}
            onChange={(e) => setSeniorityProfile(e.target.value)}
            className="rounded-lg border border-slate-700 bg-slate-950 px-2.5 py-1.5 text-xs text-slate-200 focus:border-indigo-500 focus:outline-none"
          >
            {SENIORITY_PROFILES.map((profile) => (
              <option key={profile.value} value={profile.value}>
                {profile.label}
              </option>
            ))}
          </select>
        </div>
      </div>

      <p className="mt-2 text-[11px] text-slate-500">
        Calibration: <span className="text-slate-300">{selectedProfileMeta.hint}</span>
      </p>

      <div
        role="region"
        aria-label="Resume dropzone"
        onDrop={handleDrop}
        onDragOver={handleDragOver}
        onDragLeave={handleDragLeave}
        className={`mt-4 flex flex-col items-center justify-center rounded-xl border border-dashed px-4 py-7 text-center transition ${
          isDragging
            ? 'border-indigo-400 bg-indigo-500/10'
            : 'border-slate-700 bg-slate-950/60 hover:border-slate-600'
        } ${isUploading ? 'pointer-events-none opacity-75' : ''}`}
      >
        <input
          ref={inputRef}
          type="file"
          accept=".pdf,.docx,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document"
          onChange={handleInputChange}
          aria-label="Select resume file"
          className="hidden"
        />

        <div className="flex h-10 w-10 items-center justify-center rounded-lg border border-slate-800 bg-slate-900 text-indigo-400">
          <svg
            className="h-5 w-5"
            fill="none"
            viewBox="0 0 24 24"
            stroke="currentColor"
            strokeWidth={1.75}
            aria-hidden="true"
          >
            <path
              strokeLinecap="round"
              strokeLinejoin="round"
              d="M3 16.5v2.25A2.25 2.25 0 005.25 21h13.5A2.25 2.25 0 0021 18.75V16.5m-13.5-9L12 3m0 0l4.5 4.5M12 3v13.5"
            />
          </svg>
        </div>

        <p className="mt-3 text-sm font-medium text-slate-200">
          {isDragging ? 'Drop your resume to upload' : 'Drag and drop your resume here'}
        </p>
        <p className="mt-1 text-xs text-slate-400">
          or select a <span className="text-slate-300">.pdf</span> /{' '}
          <span className="text-slate-300">.docx</span> file from your computer
        </p>

        <button
          type="button"
          disabled={isUploading}
          onClick={() => inputRef.current?.click()}
          className="mt-4 rounded-lg bg-indigo-600 px-4 py-2 text-xs font-medium text-white transition hover:bg-indigo-500 disabled:cursor-not-allowed disabled:opacity-50"
        >
          {isUploading ? 'Processing...' : 'Choose File'}
        </button>
      </div>

      {isUploading && (
        <div className="mt-4 rounded-lg border border-slate-800 bg-slate-950/70 p-3" role="status">
          <div className="flex items-center justify-between text-xs">
            <span className="truncate font-medium text-slate-200">
              {selectedFileName || 'Uploading resume...'}
            </span>
            <span className="ml-2 text-indigo-300">
              {uploadProgress < 100 ? `${uploadProgress}%` : 'Parsing & analyzing...'}
            </span>
          </div>
          <div className="mt-2 h-1.5 w-full overflow-hidden rounded-full bg-slate-800">
            <div
              className="h-full rounded-full bg-indigo-500 transition-all duration-200"
              style={{ width: `${Math.max(8, uploadProgress)}%` }}
            />
          </div>
        </div>
      )}

      {validationError && (
        <div
          role="alert"
          className="mt-4 rounded-lg border border-amber-500/30 bg-amber-500/10 px-3.5 py-2.5 text-xs text-amber-200"
        >
          {validationError}
        </div>
      )}

      {uploadError && !validationError && (
        <div
          role="alert"
          className="mt-4 rounded-lg border border-rose-500/30 bg-rose-500/10 px-3.5 py-2.5 text-xs text-rose-200"
        >
          <p className="font-medium text-rose-100">Upload rejected</p>
          <p className="mt-0.5">{uploadError.message}</p>
          {uploadError.correlationId && (
            <p className="mt-1 font-mono text-[10px] text-rose-300/80">
              Ref: {uploadError.correlationId}
            </p>
          )}
        </div>
      )}

      {lastUploaded && !isUploading && !uploadError && !validationError && (
        <div
          role="status"
          className="mt-4 rounded-lg border border-emerald-500/30 bg-emerald-500/10 px-3.5 py-2.5 text-xs text-emerald-200"
        >
          <p className="font-medium text-emerald-100">
            Parsed &ldquo;{lastUploaded.originalFileName}&rdquo; — Structural Score:{' '}
            {lastUploaded.structuralAtsReport?.structuralScore ?? 0}/100
          </p>
          {lastUploaded.duplicateContentDetected && (
            <p className="mt-1 text-[11px] text-emerald-300/90">
              Identical extracted text content already exists in your library (SHA-256 match).
            </p>
          )}
        </div>
      )}
    </section>
  );
}
