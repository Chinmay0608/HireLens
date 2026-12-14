package com.hirelens.limits.service;

public enum RateLimitScope {
    AUTH_REGISTER(true, "registration"),
    AUTH_LOGIN(true, "login"),
    RESUME_UPLOAD(false, "resume upload"),
    ANALYSIS_CREATE(false, "analysis creation"),
    FIXER_CREATE(false, "Resume Fixer session creation"),
    FIXER_PREVIEW(false, "Resume Fixer preview"),
    FIXER_EXPORT(false, "Resume Fixer export"),
    FIXER_MUTATE(false, "Resume Fixer suggestion update"),
    APPLY_PROFILE_MUTATE(false, "Apply profile update"),
    APPLY_ANSWER_MUTATE(false, "Apply answer bank update"),
    APPLY_JOB_MUTATE(false, "Apply job triage update"),
    APPLY_DRAFT_MUTATE(false, "Apply draft update"),
    APPLY_AI_DRAFT(false, "Apply AI answer draft"),
    APPLY_EXTENSION_CALL(false, "Apply browser extension call"),
    HEALTH_CHECK(true, "health check");

    private final boolean ipScoped;
    private final String label;

    RateLimitScope(boolean ipScoped, String label) {
        this.ipScoped = ipScoped;
        this.label = label;
    }

    public boolean isIpScoped() {
        return ipScoped;
    }

    public String getLabel() {
        return label;
    }
}
