package com.hirelens.resume.service;

import com.hirelens.analysis.model.AnalysisStatus;
import com.hirelens.apply.draft.model.ApplicationDraft;
import com.hirelens.apply.draft.model.DraftWorkflowStatus;
import com.hirelens.apply.submission.model.ApplicationAuditEvent;
import com.hirelens.apply.submission.model.AuditActor;
import com.hirelens.apply.submission.model.AuditEventType;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.fixer.model.FixerSessionStatus;
import com.hirelens.resume.model.Resume;
import com.hirelens.resume.model.StructuralAtsReport;
import com.mongodb.client.result.DeleteResult;
import com.mongodb.client.result.UpdateResult;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Enforces the finalized resume deletion policy across referencing analyses, AI usage logs,
 * and Resume Fixer sessions:
 * <ul>
 *   <li><strong>Default ({@code cascade = false}, {@code PRESERVE_ANALYSES}):</strong>
 *     <ul>
 *       <li>{@code resumes}: Hard-deleted (raw extracted resume text removed).</li>
 *       <li>{@code analyses} (completed/provisional): Preserved with {@code resumeDeleted = true},
 *           {@code resumeDeletedAt}, and a PII-scrubbed {@code resumeSnapshot} (personal
 *           {@code detectedLinks} removed; non-PII structural ATS metrics and filename retained,
 *           alongside the completed report scores and cited {@code resumeEvidence} excerpts).</li>
 *       <li>{@code analyses} (in-flight {@code PENDING}/{@code PROCESSING}): Atomically halted
 *           and transitioned to {@code FAILED} so background virtual threads cannot continue
 *           persisting resume-derived excerpts after deletion.</li>
 *       <li>{@code resume_fixer_sessions} (Option B): Atomically scrubbed of all resume-derived
 *           text ({@code originalResumeText}, {@code optimizationSummary}, {@code detectedSections},
 *           suggestion texts/evidence/reasons, and revision history text payloads), cached
 *           previews/exports removed, and marked {@code INVALIDATED}.</li>
 *     </ul>
 *   </li>
 *   <li><strong>Explicit ({@code cascade = true}, {@code CASCADE}):</strong>
 *     Hard-deletes referencing {@code analyses}, referencing {@code ai_usage_logs} (matched by
 *     {@code ownerId} + {@code resumeId}), and all referencing {@code resume_fixer_sessions}
 *     while leaving append-only {@code daily_usage_counters} intact for quota integrity.</li>
 * </ul>
 */
@Component
public class ResumeDeletionPolicyHandler {

    private static final Logger log = LoggerFactory.getLogger(ResumeDeletionPolicyHandler.class);

    private static final String ANALYSES_COLLECTION = "analyses";
    private static final String AI_USAGE_LOGS_COLLECTION = "ai_usage_logs";
    private static final String RESUME_FIXER_SESSIONS_COLLECTION = "resume_fixer_sessions";
    private static final String APPLICATION_DRAFTS_COLLECTION = "application_drafts";
    private static final String APPROVED_DRAFT_SNAPSHOTS_COLLECTION = "approved_draft_snapshots";
    private static final String SUBMISSION_RECEIPTS_COLLECTION = "submission_receipts";
    private static final String APPLICATION_AUDIT_EVENTS_COLLECTION = "application_audit_events";
    private static final int BSON_TYPE_ARRAY = 4;
    private static final List<AnalysisStatus> IN_FLIGHT_STATUSES =
            List.of(AnalysisStatus.PENDING, AnalysisStatus.PROCESSING);

    public static final String INVALIDATION_REASON =
            "Source resume was deleted; resume-derived text and revision payloads were scrubbed for privacy.";
    public static final String IN_FLIGHT_DELETED_REASON =
            "Source resume was deleted while this analysis was in progress; execution was halted for privacy.";
    public static final String BOUND_RESUME_DELETED_REASON = "BOUND_RESUME_DELETED";

    private final MongoTemplate mongoTemplate;

    public ResumeDeletionPolicyHandler(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    public long handleReferencingAnalyses(Resume resume, boolean cascade, Instant deletedAt) {
        Query analysesQuery = Query.query(Criteria.where("ownerId").is(resume.getOwnerId())
                .and("resumeId").is(resume.getId()));

        if (cascade) {
            DeleteResult removedAnalyses = mongoTemplate.remove(analysesQuery, ANALYSES_COLLECTION);
            assertAcknowledged(removedAnalyses.wasAcknowledged(), "cascade delete of analyses");
            Query usageQuery = Query.query(Criteria.where("ownerId").is(resume.getOwnerId())
                    .and("resumeId").is(resume.getId()));
            DeleteResult removedUsage = mongoTemplate.remove(usageQuery, AI_USAGE_LOGS_COLLECTION);
            assertAcknowledged(removedUsage.wasAcknowledged(), "cascade delete of AI usage logs");
            return removedAnalyses.getDeletedCount();
        }

        Map<String, Object> snapshot = buildScrubbedSnapshot(resume, deletedAt);

        // 1. Atomically halt any still-in-flight analyses so background agent threads cannot
        //    keep persisting resume-derived excerpts into MongoDB after deletion.
        Query inFlightQuery = Query.query(Criteria.where("ownerId").is(resume.getOwnerId())
                .and("resumeId").is(resume.getId())
                .and("analysisStatus").in(IN_FLIGHT_STATUSES));
        Update haltInFlightUpdate = new Update()
                .set("analysisStatus", AnalysisStatus.FAILED)
                .set("completedAt", deletedAt)
                .set("lastProgressAt", deletedAt)
                .set("failureReason", IN_FLIGHT_DELETED_REASON)
                .set("resumeDeleted", true)
                .set("resumeDeletedAt", deletedAt)
                .set("resumeSnapshot", snapshot);
        UpdateResult haltedResult = mongoTemplate.updateMulti(inFlightQuery, haltInFlightUpdate, ANALYSES_COLLECTION);
        assertAcknowledged(haltedResult.wasAcknowledged(), "halt of in-flight analyses");

        // 2. Detach remaining analyses (completed/provisional/already failed) with the scrubbed snapshot.
        Update detachUpdate = new Update()
                .set("resumeDeleted", true)
                .set("resumeDeletedAt", deletedAt)
                .set("resumeSnapshot", snapshot);
        UpdateResult updateResult = mongoTemplate.updateMulti(analysesQuery, detachUpdate, ANALYSES_COLLECTION);
        assertAcknowledged(updateResult.wasAcknowledged(), "detach update of analyses");
        return Math.max(updateResult.getModifiedCount(), updateResult.getMatchedCount());
    }

    /**
     * Atomically cleans up all Resume Fixer sessions referencing the deleted resume.
     * Safe to retry (idempotent) and throws {@link HireLensException} if MongoDB cleanup fails
     * so the caller never silently reports a successful resume deletion.
     */
    public long handleReferencingFixerSessions(Resume resume, boolean cascade, Instant deletedAt) {
        try {
            Query ownerResumeQuery = Query.query(Criteria.where("ownerId").is(resume.getOwnerId())
                    .and("resumeId").is(resume.getId()));

            if (cascade) {
                DeleteResult deleted = mongoTemplate.remove(ownerResumeQuery, RESUME_FIXER_SESSIONS_COLLECTION);
                assertAcknowledged(deleted.wasAcknowledged(), "cascade delete of fixer sessions");
                log.info("Cascade-deleted referencing fixer sessions resumeId={} count={}",
                        resume.getId(), deleted.getDeletedCount());
                return deleted.getDeletedCount();
            }

            // 1. Atomically invalidate sessions and remove root resume snapshot & any cached preview/export fields
            Update invalidateRootUpdate = new Update()
                    .set("sessionStatus", FixerSessionStatus.INVALIDATED)
                    .set("resumeDeleted", true)
                    .set("invalidatedAt", deletedAt)
                    .set("invalidationReason", INVALIDATION_REASON)
                    .set("updatedAt", deletedAt)
                    .unset("originalResumeText")
                    .unset("optimizationSummary")
                    .unset("detectedSections")
                    .unset("previewCache")
                    .unset("exportedArtifacts");

            UpdateResult rootResult = mongoTemplate.updateMulti(
                    ownerResumeQuery, invalidateRootUpdate, RESUME_FIXER_SESSIONS_COLLECTION);
            assertAcknowledged(rootResult.wasAcknowledged(), "invalidation of fixer sessions");

            if (rootResult.getMatchedCount() > 0) {
                // 2. Atomically scrub resume-derived text inside all embedded suggestion entries
                Query withSuggestionsArray = Query.query(Criteria.where("ownerId").is(resume.getOwnerId())
                        .and("resumeId").is(resume.getId())
                        .and("suggestions").type(BSON_TYPE_ARRAY));
                Update scrubSuggestionsUpdate = new Update()
                        .unset("suggestions.$[].originalText")
                        .unset("suggestions.$[].proposedText")
                        .unset("suggestions.$[].activeText")
                        .unset("suggestions.$[].supportingEvidence")
                        .unset("suggestions.$[].reason");
                UpdateResult sugResult = mongoTemplate.updateMulti(
                        withSuggestionsArray, scrubSuggestionsUpdate, RESUME_FIXER_SESSIONS_COLLECTION);
                assertAcknowledged(sugResult.wasAcknowledged(), "scrubbing of fixer suggestion text");

                // 3. Atomically scrub resume-derived text inside all nested suggestion revisionHistory entries
                Query withRevisionsArray = Query.query(Criteria.where("ownerId").is(resume.getOwnerId())
                        .and("resumeId").is(resume.getId())
                        .and("suggestions").type(BSON_TYPE_ARRAY)
                        .and("suggestions.revisionHistory").type(BSON_TYPE_ARRAY));
                Update scrubRevisionsUpdate = new Update()
                        .unset("suggestions.$[].revisionHistory.$[].previousText")
                        .unset("suggestions.$[].revisionHistory.$[].updatedText");
                UpdateResult revResult = mongoTemplate.updateMulti(
                        withRevisionsArray, scrubRevisionsUpdate, RESUME_FIXER_SESSIONS_COLLECTION);
                assertAcknowledged(revResult.wasAcknowledged(), "scrubbing of fixer revision history text");
            }

            log.info("Invalidated and scrubbed referencing fixer sessions resumeId={} matched={}",
                    resume.getId(), rootResult.getMatchedCount());
            return rootResult.getMatchedCount();
        } catch (HireLensException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("Failed to clean up referencing fixer sessions for resumeId={}", resume.getId(), ex);
            throw new HireLensException(
                    ErrorCode.INTERNAL_ERROR,
                    "Failed to clean up referencing Resume Fixer sessions; resume deletion aborted.",
                    ex);
        }
    }

    /**
     * Enforces HireLens Apply resume deletion semantics across {@code application_drafts},
     * {@code approved_draft_snapshots}, {@code application_audit_events}, and
     * {@code submission_receipts}:
     * <ul>
     *   <li><strong>Non-cascade ({@code cascade = false}):</strong> Scrubs {@code resumeArtifactBytes}
     *       from unsubmitted drafts referencing {@code resumeId}, transitions them to
     *       {@code MANUAL_ACTION_REQUIRED} ({@code BOUND_RESUME_DELETED}), revokes any active
     *       {@code APPROVED} snapshots, logs audit events, and preserves immutable
     *       {@code SubmissionReceipt} proof.</li>
     *   <li><strong>Cascade ({@code cascade = true}):</strong> Hard-deletes unsubmitted drafts and
     *       their unsubmitted snapshots/audit events, scrubs binary bytes & {@code resumeId} from
     *       submitted records, while preserving minimal immutable {@code SubmissionReceipt} proof.</li>
     * </ul>
     */
    public long handleReferencingApplyDrafts(Resume resume, boolean cascade, Instant deletedAt) {
        try {
            Query unsubmittedQuery = Query.query(Criteria.where("ownerId").is(resume.getOwnerId())
                    .and("resumeSnapshot.resumeId").is(resume.getId())
                    .and("workflowStatus").ne(DraftWorkflowStatus.SUBMITTED_CONFIRMED));
            unsubmittedQuery.fields().exclude("resumeArtifactBytes");
            List<ApplicationDraft> unsubmittedDrafts =
                    mongoTemplate.find(unsubmittedQuery, ApplicationDraft.class);
            if (unsubmittedDrafts == null) {
                unsubmittedDrafts = List.of();
            }

            List<String> unsubmittedIds = unsubmittedDrafts.stream()
                    .map(ApplicationDraft::getId)
                    .filter(id -> id != null && !id.isBlank())
                    .toList();

            if (cascade) {
                long deletedDraftsCount = 0L;
                if (!unsubmittedIds.isEmpty()) {
                    DeleteResult deletedDrafts = mongoTemplate.remove(
                            Query.query(Criteria.where("ownerId").is(resume.getOwnerId())
                                    .and("_id").in(unsubmittedIds)),
                            APPLICATION_DRAFTS_COLLECTION);
                    assertAcknowledged(deletedDrafts.wasAcknowledged(), "cascade delete of unsubmitted apply drafts");
                    deletedDraftsCount = deletedDrafts.getDeletedCount();

                    DeleteResult deletedSnapshots = mongoTemplate.remove(
                            Query.query(Criteria.where("ownerId").is(resume.getOwnerId())
                                    .and("draftId").in(unsubmittedIds)),
                            APPROVED_DRAFT_SNAPSHOTS_COLLECTION);
                    assertAcknowledged(deletedSnapshots.wasAcknowledged(), "cascade delete of unsubmitted approval snapshots");

                    DeleteResult deletedAudits = mongoTemplate.remove(
                            Query.query(Criteria.where("ownerId").is(resume.getOwnerId())
                                    .and("draftId").in(unsubmittedIds)),
                            APPLICATION_AUDIT_EVENTS_COLLECTION);
                    assertAcknowledged(deletedAudits.wasAcknowledged(), "cascade delete of unsubmitted draft audit events");
                }

                // Scrub binary bytes & resumeId reference from any SUBMITTED_CONFIRMED drafts while preserving receipts
                Query submittedDraftsQuery = Query.query(Criteria.where("ownerId").is(resume.getOwnerId())
                        .and("resumeSnapshot.resumeId").is(resume.getId())
                        .and("workflowStatus").is(DraftWorkflowStatus.SUBMITTED_CONFIRMED));
                submittedDraftsQuery.fields().exclude("resumeArtifactBytes");
                List<ApplicationDraft> submittedDrafts =
                        mongoTemplate.find(submittedDraftsQuery, ApplicationDraft.class);
                if (submittedDrafts != null && !submittedDrafts.isEmpty()) {
                    List<String> submittedIds = submittedDrafts.stream()
                            .map(ApplicationDraft::getId)
                            .filter(id -> id != null && !id.isBlank())
                            .toList();
                    Update scrubSubmittedDraft = new Update()
                            .unset("resumeArtifactBytes")
                            .unset("resumeSnapshot.resumeId")
                            .set("updatedAt", deletedAt);
                    UpdateResult subDraftRes = mongoTemplate.updateMulti(
                            Query.query(Criteria.where("ownerId").is(resume.getOwnerId())
                                    .and("_id").in(submittedIds)),
                            scrubSubmittedDraft,
                            APPLICATION_DRAFTS_COLLECTION);
                    assertAcknowledged(subDraftRes.wasAcknowledged(), "scrubbing of submitted draft resume references");

                    Update scrubReceiptRef = new Update().unset("resumeId");
                    UpdateResult receiptRes = mongoTemplate.updateMulti(
                            Query.query(Criteria.where("ownerId").is(resume.getOwnerId())
                                    .and("draftId").in(submittedIds)),
                            scrubReceiptRef,
                            SUBMISSION_RECEIPTS_COLLECTION);
                    assertAcknowledged(receiptRes.wasAcknowledged(), "scrubbing of submission receipt resumeId");
                }

                log.info("Cascade-cleaned HireLens Apply drafts resumeId={} deletedUnsubmitted={}",
                        resume.getId(), deletedDraftsCount);
                return deletedDraftsCount;
            }

            if (unsubmittedIds.isEmpty()) {
                return 0L;
            }

            // Non-cascade: revoke any active approved snapshots for unsubmitted drafts
            Update revokeSnapshotsUpdate = new Update()
                    .set("revokedAt", deletedAt)
                    .set("revocationReason", BOUND_RESUME_DELETED_REASON);
            UpdateResult revokeRes = mongoTemplate.updateMulti(
                    Query.query(Criteria.where("ownerId").is(resume.getOwnerId())
                            .and("draftId").in(unsubmittedIds)
                            .and("revokedAt").is(null)),
                    revokeSnapshotsUpdate,
                    APPROVED_DRAFT_SNAPSHOTS_COLLECTION);
            assertAcknowledged(revokeRes.wasAcknowledged(), "revocation of approved draft snapshots");

            // Scrub binary resumeArtifactBytes and transition unsubmitted drafts to MANUAL_ACTION_REQUIRED
            Update scrubDraftUpdate = new Update()
                    .unset("resumeArtifactBytes")
                    .unset("activeApprovalTokenId")
                    .unset("approvedVersion")
                    .unset("approvedContentHash")
                    .set("workflowStatus", DraftWorkflowStatus.MANUAL_ACTION_REQUIRED)
                    .set("manualActionReason", BOUND_RESUME_DELETED_REASON)
                    .set("updatedAt", deletedAt);
            UpdateResult draftRes = mongoTemplate.updateMulti(
                    Query.query(Criteria.where("ownerId").is(resume.getOwnerId())
                            .and("_id").in(unsubmittedIds)),
                    scrubDraftUpdate,
                    APPLICATION_DRAFTS_COLLECTION);
            assertAcknowledged(draftRes.wasAcknowledged(), "scrubbing of unsubmitted apply drafts");

            // Append audit trail entries for each affected unsubmitted draft
            for (ApplicationDraft draft : unsubmittedDrafts) {
                boolean wasApproved = draft.getWorkflowStatus() == DraftWorkflowStatus.APPROVED
                        || (draft.getActiveApprovalTokenId() != null && !draft.getActiveApprovalTokenId().isBlank());
                if (wasApproved) {
                    ApplicationAuditEvent invEvent = new ApplicationAuditEvent();
                    invEvent.setOwnerId(resume.getOwnerId());
                    invEvent.setDraftId(draft.getId());
                    invEvent.setEventType(AuditEventType.APPROVAL_INVALIDATED);
                    invEvent.setDraftVersion(draft.getVersion());
                    invEvent.setContentHash(draft.getContentHash());
                    invEvent.setActor(AuditActor.SYSTEM);
                    invEvent.setSummary("Approval automatically invalidated because the bound source resume was deleted.");
                    invEvent.setMetadata(Map.of("reason", BOUND_RESUME_DELETED_REASON));
                    invEvent.setCreatedAt(deletedAt);
                    mongoTemplate.insert(invEvent, APPLICATION_AUDIT_EVENTS_COLLECTION);
                }

                ApplicationAuditEvent manualEvent = new ApplicationAuditEvent();
                manualEvent.setOwnerId(resume.getOwnerId());
                manualEvent.setDraftId(draft.getId());
                manualEvent.setEventType(AuditEventType.MANUAL_ACTION_REQUIRED);
                manualEvent.setDraftVersion(draft.getVersion());
                manualEvent.setContentHash(draft.getContentHash());
                manualEvent.setActor(AuditActor.SYSTEM);
                manualEvent.setSummary("Bound source resume deleted; resume artifact bytes scrubbed. Re-bind a resume before submitting.");
                manualEvent.setMetadata(Map.of("reason", BOUND_RESUME_DELETED_REASON));
                manualEvent.setCreatedAt(deletedAt);
                mongoTemplate.insert(manualEvent, APPLICATION_AUDIT_EVENTS_COLLECTION);
            }

            log.info("Scrubbed unsubmitted HireLens Apply drafts on resume delete resumeId={} count={}",
                    resume.getId(), unsubmittedIds.size());
            return unsubmittedIds.size();
        } catch (HireLensException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("Failed to clean up referencing HireLens Apply drafts for resumeId={}", resume.getId(), ex);
            throw new HireLensException(
                    ErrorCode.INTERNAL_ERROR,
                    "Failed to clean up referencing HireLens Apply drafts; resume deletion aborted.",
                    ex);
        }
    }

    private Map<String, Object> buildScrubbedSnapshot(Resume resume, Instant deletedAt) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("originalFileName", resume.getOriginalFileName());
        snapshot.put("documentType", resume.getDocumentType());
        snapshot.put("contentHash", resume.getContentHash());
        snapshot.put("structuralAtsReport", scrubPersonalLinks(resume.getStructuralAtsReport()));
        snapshot.put("deletedAt", deletedAt);
        return snapshot;
    }

    /**
     * Removes personal profile/portfolio URLs ({@code detectedLinks} and {@code extractedLinks})
     * from the retained structural snapshot while preserving non-PII structural ATS metrics.
     */
    private StructuralAtsReport scrubPersonalLinks(StructuralAtsReport report) {
        if (report == null) {
            return null;
        }
        return new StructuralAtsReport(
                report.structuralScore(),
                report.pageCount(),
                report.wordCount(),
                report.detectedSections(),
                report.missingRequiredSections(),
                report.missingOptionalSections(),
                report.hasEmail(),
                report.hasPhone(),
                List.of(),
                report.isLikelyScanned(),
                report.formattingWarnings(),
                report.seniorityProfile(),
                report.disclaimer(),
                report.componentScores(),
                report.deductions(),
                report.recommendations(),
                List.of());
    }

    private void assertAcknowledged(boolean acknowledged, String operation) {
        if (!acknowledged) {
            throw new HireLensException(
                    ErrorCode.INTERNAL_ERROR,
                    "Database did not acknowledge " + operation + "; resume deletion aborted.");
        }
    }
}
