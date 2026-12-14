package com.hirelens.apply.draft.model;

/**
 * Source mode determining how the bound deliverable resume artifact in an {@link ApplicationDraft}
 * is produced. Defaults to {@link #ORIGINAL_IMMUTABLE}.
 */
public enum DraftResumeSourceType {
    /** Uses the candidate's untouched immutable uploaded bytes directly (default). */
    ORIGINAL_IMMUTABLE,
    /** Uses an approved Resume Fixer session exported in PRESERVE_ORIGINAL_DESIGN mode. */
    FIXER_PRESERVE_DESIGN,
    /** Explicit opt-in only: uses an approved Resume Fixer session exported in ATS_FRIENDLY_TEMPLATE mode. */
    FIXER_ATS_TEMPLATE
}
