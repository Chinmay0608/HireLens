package com.hirelens.fixer.service;

import com.hirelens.fixer.model.FixerSessionStatus;
import com.hirelens.fixer.model.ResumeFixerSession;
import com.hirelens.fixer.model.SuggestionRevision;
import com.hirelens.fixer.model.SuggestionStatus;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Performs race-safe, conditional atomic MongoDB updates on Resume Fixer suggestions.
 * Never performs whole-document saves and never touches originalResumeText, ensuring
 * concurrent resume deletion / scrubbing cannot be overwritten or resurrected.
 *
 * <p>Bounds per-suggestion {@code revisionHistory} to the latest {@value #MAX_REVISION_HISTORY}
 * entries using MongoDB {@code $push} + {@code $slice} to prevent unbounded document growth.
 */
@Component
public class FixerSessionMutationStore {

    public static final int MAX_REVISION_HISTORY = 50;

    private final MongoTemplate mongoTemplate;

    public FixerSessionMutationStore(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    public Optional<ResumeFixerSession> approveSuggestion(
            String sessionId,
            String ownerId,
            String suggestionId,
            SuggestionRevision revision,
            Instant now) {
        Query query = activeSuggestionQuery(sessionId, ownerId, suggestionId);
        Update update = new Update()
                .set("suggestions.$.status", SuggestionStatus.APPROVED)
                .set("suggestions.$.decidedAt", now)
                .inc("revisionNumber", 1)
                .set("updatedAt", now);
        update.push("suggestions.$.revisionHistory")
                .slice(-MAX_REVISION_HISTORY)
                .each(revision);
        return executeConditionalUpdate(query, update);
    }

    public Optional<ResumeFixerSession> rejectSuggestion(
            String sessionId,
            String ownerId,
            String suggestionId,
            SuggestionRevision revision,
            Instant now) {
        Query query = activeSuggestionQuery(sessionId, ownerId, suggestionId);
        Update update = new Update()
                .set("suggestions.$.status", SuggestionStatus.REJECTED)
                .set("suggestions.$.decidedAt", now)
                .inc("revisionNumber", 1)
                .set("updatedAt", now);
        update.push("suggestions.$.revisionHistory")
                .slice(-MAX_REVISION_HISTORY)
                .each(revision);
        return executeConditionalUpdate(query, update);
    }

    public Optional<ResumeFixerSession> editSuggestion(
            String sessionId,
            String ownerId,
            String suggestionId,
            String updatedText,
            boolean approveAfterEdit,
            List<SuggestionRevision> revisionsToAppend,
            Instant now) {
        Query query = activeSuggestionQuery(sessionId, ownerId, suggestionId);
        Update update = new Update()
                .set("suggestions.$.activeText", updatedText)
                .set("suggestions.$.manuallyEdited", true)
                .inc("revisionNumber", 1)
                .set("updatedAt", now);
        if (approveAfterEdit) {
            update.set("suggestions.$.status", SuggestionStatus.APPROVED)
                    .set("suggestions.$.decidedAt", now);
        }
        List<SuggestionRevision> safeRevisions = new ArrayList<>(revisionsToAppend);
        update.push("suggestions.$.revisionHistory")
                .slice(-MAX_REVISION_HISTORY)
                .each(safeRevisions.toArray());
        return executeConditionalUpdate(query, update);
    }

    private Query activeSuggestionQuery(String sessionId, String ownerId, String suggestionId) {
        Object idValue = ObjectId.isValid(sessionId) ? new ObjectId(sessionId) : sessionId;
        return Query.query(Criteria.where("_id").is(idValue)
                .and("ownerId").is(ownerId)
                .and("sessionStatus").ne(FixerSessionStatus.INVALIDATED)
                .and("resumeDeleted").ne(true)
                .and("suggestions.id").is(suggestionId));
    }

    private Optional<ResumeFixerSession> executeConditionalUpdate(Query query, Update update) {
        ResumeFixerSession updated = mongoTemplate.findAndModify(
                query,
                update,
                FindAndModifyOptions.options().returnNew(true),
                ResumeFixerSession.class);
        return Optional.ofNullable(updated);
    }
}
