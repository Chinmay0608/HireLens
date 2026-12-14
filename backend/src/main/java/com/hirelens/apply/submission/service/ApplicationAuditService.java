package com.hirelens.apply.submission.service;

import com.hirelens.apply.draft.repository.ApplicationDraftRepository;
import com.hirelens.apply.submission.dto.SubmissionDtos.AuditEventListResponse;
import com.hirelens.apply.submission.dto.SubmissionDtos.AuditEventResponse;
import com.hirelens.apply.submission.model.ApplicationAuditEvent;
import com.hirelens.apply.submission.model.AuditActor;
import com.hirelens.apply.submission.model.AuditEventType;
import com.hirelens.apply.submission.repository.ApplicationAuditEventRepository;
import com.hirelens.common.context.OwnerContext;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.bson.types.ObjectId;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Append-only audit trail writer and reader for {@code ApplicationDraft} lifecycle transitions.
 */
@Service
public class ApplicationAuditService {

    private final ApplicationAuditEventRepository auditRepository;
    private final ApplicationDraftRepository draftRepository;
    private final OwnerContext ownerContext;

    public ApplicationAuditService(
            ApplicationAuditEventRepository auditRepository,
            ApplicationDraftRepository draftRepository,
            OwnerContext ownerContext) {
        this.auditRepository = auditRepository;
        this.draftRepository = draftRepository;
        this.ownerContext = ownerContext;
    }

    public void recordEvent(
            String ownerId,
            String draftId,
            AuditEventType eventType,
            int draftVersion,
            String contentHash,
            AuditActor actor,
            String summary,
            Map<String, Object> metadata) {
        if (auditRepository == null || !StringUtils.hasText(ownerId) || !StringUtils.hasText(draftId)) {
            return;
        }
        ApplicationAuditEvent event = new ApplicationAuditEvent();
        event.setOwnerId(ownerId);
        event.setDraftId(draftId);
        event.setEventType(eventType);
        event.setDraftVersion(draftVersion);
        event.setContentHash(contentHash);
        event.setActor(actor == null ? AuditActor.SYSTEM : actor);
        event.setSummary(summary);
        event.setMetadata(metadata == null ? Map.of() : metadata);
        event.setCreatedAt(Instant.now());
        auditRepository.save(event);
    }

    public AuditEventListResponse listAuditEvents(String draftId) {
        if (!StringUtils.hasText(draftId) || !ObjectId.isValid(draftId.trim())) {
            throw new HireLensException(
                    ErrorCode.INVALID_IDENTIFIER,
                    "Invalid draftId format: '" + draftId + "'. Expected a 24-character hex identifier.");
        }
        String normalizedDraftId = draftId.trim();
        String ownerId = ownerContext.getCurrentOwnerId();

        draftRepository.findMetadataByIdAndOwnerId(normalizedDraftId, ownerId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Application draft not found for draftId: " + normalizedDraftId));

        List<AuditEventResponse> items = auditRepository
                .findByOwnerIdAndDraftIdOrderByCreatedAtAsc(ownerId, normalizedDraftId)
                .stream()
                .map(AuditEventResponse::from)
                .toList();
        return new AuditEventListResponse(items);
    }
}
