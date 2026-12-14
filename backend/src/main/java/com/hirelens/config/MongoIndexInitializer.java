package com.hirelens.config;

import com.hirelens.ai.AiUsageLog;
import com.hirelens.analysis.model.Analysis;
import com.hirelens.apply.autopilot.model.AutopilotSession;
import com.hirelens.apply.discovery.model.DiscoveredJob;
import com.hirelens.apply.discovery.model.DiscoveryBatchRun;
import com.hirelens.apply.draft.model.ApplicationDraft;
import com.hirelens.apply.evaluation.model.UserJobEvaluation;
import com.hirelens.apply.events.model.ApplyStreamEvent;
import com.hirelens.apply.notification.model.ApplyNotification;
import com.hirelens.apply.outreach.model.OutreachDraft;
import com.hirelens.apply.profile.model.AnswerBankEntry;
import com.hirelens.apply.profile.model.CandidateProfile;
import com.hirelens.apply.submission.model.ApplicationAuditEvent;
import com.hirelens.apply.submission.model.ApprovedDraftSnapshot;
import com.hirelens.apply.submission.model.SubmissionReceipt;
import com.hirelens.auth.model.ExtensionSession;
import com.hirelens.auth.model.RevokedToken;
import com.hirelens.auth.model.User;
import com.hirelens.fixer.model.ResumeFixerSession;
import com.hirelens.limits.model.DailyUsageCounter;
import com.hirelens.resume.model.Resume;
import java.time.Duration;
import java.util.Arrays;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.IndexOperations;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Explicitly ensures all required MongoDB indexes using non-deprecated {@code createIndex(...)}.
 * In production ({@code prod} profile or {@code hirelens.mongo.fail-fast-indexes=true}), startup
 * fails fast if required security/uniqueness or TTL indexes cannot be created, without logging
 * database credentials or connection URIs.
 */
@Component
public class MongoIndexInitializer {

    private static final Logger log = LoggerFactory.getLogger(MongoIndexInitializer.class);

    private final MongoTemplate mongoTemplate;
    private final boolean mongoUriConfigured;
    private final boolean failFastOnError;

    @Autowired
    public MongoIndexInitializer(
            MongoTemplate mongoTemplate,
            Environment environment,
            @Value("${hirelens.mongo.uri-configured:}") String mongoUri,
            @Value("${hirelens.mongo.fail-fast-indexes:false}") boolean failFastProperty) {
        this(
                mongoTemplate,
                StringUtils.hasText(mongoUri),
                failFastProperty || isProdProfileActive(environment));
    }

    public MongoIndexInitializer(
            MongoTemplate mongoTemplate,
            boolean mongoUriConfigured,
            boolean failFastOnError) {
        this.mongoTemplate = mongoTemplate;
        this.mongoUriConfigured = mongoUriConfigured;
        this.failFastOnError = failFastOnError;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void ensureIndexes() {
        if (!mongoUriConfigured) {
            if (failFastOnError) {
                throw new IllegalStateException(
                        "MongoDB URI is not configured; cannot verify required production database indexes.");
            }
            log.info("Skipping MongoDB index initialization because MONGODB_URI is not configured.");
            return;
        }
        try {
            IndexOperations resumeIndexes = mongoTemplate.indexOps(Resume.class);
            resumeIndexes.createIndex(new Index()
                    .named("idx_resumes_owner_created")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("createdAt", Sort.Direction.DESC));
            resumeIndexes.createIndex(new Index()
                    .named("idx_resumes_owner_hash")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("contentHash", Sort.Direction.ASC));

            IndexOperations analysisIndexes = mongoTemplate.indexOps(Analysis.class);
            analysisIndexes.createIndex(new Index()
                    .named("idx_analyses_owner_created")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("createdAt", Sort.Direction.DESC));
            analysisIndexes.createIndex(new Index()
                    .named("idx_analyses_owner_resume")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("resumeId", Sort.Direction.ASC));
            analysisIndexes.createIndex(new Index()
                    .named("idx_analyses_owner_status")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("analysisStatus", Sort.Direction.ASC));
            analysisIndexes.createIndex(new Index()
                    .named("idx_analyses_owner_resume_jdhash_status")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("resumeId", Sort.Direction.ASC)
                    .on("jobDescriptionHash", Sort.Direction.ASC)
                    .on("analysisStatus", Sort.Direction.ASC));
            analysisIndexes.createIndex(new Index()
                    .named("idx_analyses_status_lastprogress")
                    .on("analysisStatus", Sort.Direction.ASC)
                    .on("lastProgressAt", Sort.Direction.ASC));
            analysisIndexes.createIndex(new Index()
                    .named("idx_analyses_status_created")
                    .on("analysisStatus", Sort.Direction.ASC)
                    .on("createdAt", Sort.Direction.ASC));

            IndexOperations usageIndexes = mongoTemplate.indexOps(AiUsageLog.class);
            usageIndexes.createIndex(new Index()
                    .named("idx_ai_usage_owner_created")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("createdAt", Sort.Direction.DESC));
            usageIndexes.createIndex(new Index()
                    .named("idx_ai_usage_owner_resume")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("resumeId", Sort.Direction.ASC));

            IndexOperations fixerIndexes = mongoTemplate.indexOps(ResumeFixerSession.class);
            fixerIndexes.createIndex(new Index()
                    .named("idx_fixer_owner_created")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("createdAt", Sort.Direction.DESC));
            fixerIndexes.createIndex(new Index()
                    .named("idx_fixer_owner_analysis")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("analysisId", Sort.Direction.ASC));
            fixerIndexes.createIndex(new Index()
                    .named("idx_fixer_owner_analysis_created")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("analysisId", Sort.Direction.ASC)
                    .on("createdAt", Sort.Direction.DESC));
            fixerIndexes.createIndex(new Index()
                    .named("idx_fixer_owner_resume")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("resumeId", Sort.Direction.ASC));

            IndexOperations userIndexes = mongoTemplate.indexOps(User.class);
            userIndexes.createIndex(new Index()
                    .named("idx_users_email_unique")
                    .on("email", Sort.Direction.ASC)
                    .unique());

            IndexOperations revokedTokenIndexes = mongoTemplate.indexOps(RevokedToken.class);
            revokedTokenIndexes.createIndex(new Index()
                    .named("idx_revoked_tokens_ttl")
                    .on("expiresAt", Sort.Direction.ASC)
                    .expire(Duration.ZERO));

            IndexOperations dailyUsageIndexes = mongoTemplate.indexOps(DailyUsageCounter.class);
            dailyUsageIndexes.createIndex(new Index()
                    .named("idx_daily_usage_owner_date")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("utcDate", Sort.Direction.DESC));

            IndexOperations candidateProfileIndexes = mongoTemplate.indexOps(CandidateProfile.class);
            candidateProfileIndexes.createIndex(new Index()
                    .named("idx_candidate_profiles_owner_unique")
                    .on("ownerId", Sort.Direction.ASC)
                    .unique());

            IndexOperations answerBankIndexes = mongoTemplate.indexOps(AnswerBankEntry.class);
            answerBankIndexes.createIndex(new Index()
                    .named("idx_answer_bank_owner_category_key")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("category", Sort.Direction.ASC)
                    .on("questionKey", Sort.Direction.ASC));
            answerBankIndexes.createIndex(new Index()
                    .named("idx_answer_bank_owner_key_unique")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("questionKey", Sort.Direction.ASC)
                    .unique());
            answerBankIndexes.createIndex(new Index()
                    .named("idx_answer_bank_owner_updated")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("updatedAt", Sort.Direction.DESC));

            IndexOperations discoveredJobIndexes = mongoTemplate.indexOps(DiscoveredJob.class);
            discoveredJobIndexes.createIndex(new Index()
                    .named("idx_discovered_jobs_fingerprint_unique")
                    .on("canonicalJobFingerprint", Sort.Direction.ASC)
                    .unique());
            discoveredJobIndexes.createIndex(new Index()
                    .named("idx_discovered_jobs_active_ingested")
                    .on("isActive", Sort.Direction.ASC)
                    .on("ingestedAt", Sort.Direction.DESC));
            discoveredJobIndexes.createIndex(new Index()
                    .named("idx_discovered_jobs_provider")
                    .on("provider", Sort.Direction.ASC));
            discoveredJobIndexes.createIndex(new Index()
                    .named("idx_discovered_jobs_company_lower")
                    .on("companyLower", Sort.Direction.ASC));
            discoveredJobIndexes.createIndex(new Index()
                    .named("idx_discovered_jobs_deadline")
                    .on("applicationDeadline", Sort.Direction.ASC));

            IndexOperations batchRunIndexes = mongoTemplate.indexOps(DiscoveryBatchRun.class);
            batchRunIndexes.createIndex(new Index()
                    .named("idx_discovery_batch_runs_batch_id_unique")
                    .on("batchId", Sort.Direction.ASC)
                    .unique());
            batchRunIndexes.createIndex(new Index()
                    .named("idx_discovery_batch_runs_completed_desc")
                    .on("completedAt", Sort.Direction.DESC));

            IndexOperations evaluationIndexes = mongoTemplate.indexOps(UserJobEvaluation.class);
            evaluationIndexes.createIndex(new Index()
                    .named("idx_user_job_eval_owner_job_unique")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("jobId", Sort.Direction.ASC)
                    .unique());
            evaluationIndexes.createIndex(new Index()
                    .named("idx_user_job_eval_owner_workflow_fit")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("workflowStatus", Sort.Direction.ASC)
                    .on("fitScore", Sort.Direction.DESC));
            evaluationIndexes.createIndex(new Index()
                    .named("idx_user_job_eval_owner_salary_fit")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("salaryClassification", Sort.Direction.ASC)
                    .on("fitScore", Sort.Direction.DESC));
            evaluationIndexes.createIndex(new Index()
                    .named("idx_user_job_eval_owner_elig_evalat")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("eligibilityStatus", Sort.Direction.ASC)
                    .on("evaluatedAt", Sort.Direction.DESC));

            IndexOperations draftIndexes = mongoTemplate.indexOps(ApplicationDraft.class);
            draftIndexes.createIndex(new Index()
                    .named("idx_application_drafts_owner_fingerprint_unique")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("canonicalJobFingerprint", Sort.Direction.ASC)
                    .unique());
            draftIndexes.createIndex(new Index()
                    .named("idx_application_drafts_owner_status_updated")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("workflowStatus", Sort.Direction.ASC)
                    .on("updatedAt", Sort.Direction.DESC));
            draftIndexes.createIndex(new Index()
                    .named("idx_application_drafts_owner_resume")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("resumeSnapshot.resumeId", Sort.Direction.ASC));

            IndexOperations extensionSessionIndexes = mongoTemplate.indexOps(ExtensionSession.class);
            extensionSessionIndexes.createIndex(new Index()
                    .named("idx_extension_sessions_owner_issued")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("issuedAt", Sort.Direction.DESC));
            extensionSessionIndexes.createIndex(new Index()
                    .named("idx_extension_sessions_expires_at")
                    .on("expiresAt", Sort.Direction.ASC));

            IndexOperations approvedSnapshotIndexes = mongoTemplate.indexOps(ApprovedDraftSnapshot.class);
            approvedSnapshotIndexes.createIndex(new Index()
                    .named("idx_approved_snapshots_token_unique")
                    .on("approvalTokenId", Sort.Direction.ASC)
                    .unique());
            approvedSnapshotIndexes.createIndex(new Index()
                    .named("idx_approved_snapshots_owner_draft_version")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("draftId", Sort.Direction.ASC)
                    .on("version", Sort.Direction.DESC));

            IndexOperations receiptIndexes = mongoTemplate.indexOps(SubmissionReceipt.class);
            receiptIndexes.createIndex(new Index()
                    .named("idx_submission_receipts_owner_draft_unique")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("draftId", Sort.Direction.ASC)
                    .unique());
            receiptIndexes.createIndex(new Index()
                    .named("idx_submission_receipts_owner_submitted")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("submittedAt", Sort.Direction.DESC));
            receiptIndexes.createIndex(new Index()
                    .named("idx_submission_receipts_owner_outcome_submitted")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("outcomeStatus", Sort.Direction.ASC)
                    .on("submittedAt", Sort.Direction.DESC));

            IndexOperations auditIndexes = mongoTemplate.indexOps(ApplicationAuditEvent.class);
            auditIndexes.createIndex(new Index()
                    .named("idx_application_audit_owner_draft_created")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("draftId", Sort.Direction.ASC)
                    .on("createdAt", Sort.Direction.ASC));

            IndexOperations streamEventIndexes = mongoTemplate.indexOps(ApplyStreamEvent.class);
            streamEventIndexes.createIndex(new Index()
                    .named("idx_apply_stream_events_event_id_unique")
                    .on("eventId", Sort.Direction.ASC)
                    .unique());
            streamEventIndexes.createIndex(new Index()
                    .named("idx_apply_stream_events_owner_seq")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("sequence", Sort.Direction.ASC));
            streamEventIndexes.createIndex(new Index()
                    .named("idx_apply_stream_events_ttl")
                    .on("expiresAt", Sort.Direction.ASC)
                    .expire(Duration.ZERO));

            IndexOperations notificationIndexes = mongoTemplate.indexOps(ApplyNotification.class);
            notificationIndexes.createIndex(new Index()
                    .named("idx_apply_notifications_owner_dedup_unique")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("dedupKey", Sort.Direction.ASC)
                    .unique());
            notificationIndexes.createIndex(new Index()
                    .named("idx_apply_notifications_owner_created")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("createdAt", Sort.Direction.DESC));
            notificationIndexes.createIndex(new Index()
                    .named("idx_apply_notifications_ttl")
                    .on("expiresAt", Sort.Direction.ASC)
                    .expire(Duration.ZERO));

            IndexOperations autopilotIndexes = mongoTemplate.indexOps(AutopilotSession.class);
            autopilotIndexes.createIndex(new Index()
                    .named("idx_autopilot_sessions_owner_status_updated")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("status", Sort.Direction.ASC)
                    .on("updatedAt", Sort.Direction.DESC));

            IndexOperations outreachIndexes = mongoTemplate.indexOps(OutreachDraft.class);
            outreachIndexes.createIndex(new Index()
                    .named("idx_outreach_drafts_owner_updated")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("updatedAt", Sort.Direction.DESC));
            outreachIndexes.createIndex(new Index()
                    .named("idx_outreach_drafts_owner_status_updated")
                    .on("ownerId", Sort.Direction.ASC)
                    .on("status", Sort.Direction.ASC)
                    .on("updatedAt", Sort.Direction.DESC));

            log.info("Verified MongoDB indexes for all HireLens and HireLens Apply collections including Autopilot sessions, SSE stream events, digest notifications, receipts, and audit events.");
        } catch (Exception ex) {
            String safeDiagnostic = ex.getClass().getSimpleName();
            if (failFastOnError) {
                log.error(
                        "Failed to initialize required MongoDB security/operational indexes in fail-fast mode (errorType={}).",
                        safeDiagnostic);
                throw new IllegalStateException(
                        "Required MongoDB index initialization failed (" + safeDiagnostic
                                + "). Verify database connectivity and index compatibility before starting production.",
                        ex);
            }
            log.warn("Could not initialize MongoDB indexes on startup (errorType={}).", safeDiagnostic);
        }
    }

    private static boolean isProdProfileActive(Environment environment) {
        if (environment == null) {
            return false;
        }
        return Arrays.stream(environment.getActiveProfiles())
                .anyMatch(p -> "prod".equalsIgnoreCase(p.trim().toLowerCase(Locale.ROOT)));
    }
}
