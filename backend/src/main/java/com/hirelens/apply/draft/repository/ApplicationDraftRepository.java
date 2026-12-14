package com.hirelens.apply.draft.repository;

import com.hirelens.apply.draft.model.ApplicationDraft;
import com.hirelens.apply.draft.model.DraftWorkflowStatus;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;

public interface ApplicationDraftRepository extends MongoRepository<ApplicationDraft, String> {

    Optional<ApplicationDraft> findByIdAndOwnerId(String id, String ownerId);

    @Query(value = "{ '_id': ?0, 'ownerId': ?1 }", fields = "{ 'resumeArtifactBytes': 0 }")
    Optional<ApplicationDraft> findMetadataByIdAndOwnerId(String id, String ownerId);

    @Query(value = "{ 'ownerId': ?0, 'canonicalJobFingerprint': ?1 }", fields = "{ 'resumeArtifactBytes': 0 }")
    Optional<ApplicationDraft> findByOwnerIdAndCanonicalJobFingerprint(String ownerId, String canonicalJobFingerprint);

    @Query(value = "{ 'ownerId': ?0 }", fields = "{ 'resumeArtifactBytes': 0 }", sort = "{ 'updatedAt': -1 }")
    List<ApplicationDraft> findSummariesByOwnerIdOrderByUpdatedAtDesc(String ownerId, Pageable pageable);

    @Query(
            value = "{ 'ownerId': ?0, 'workflowStatus': ?1 }",
            fields = "{ 'resumeArtifactBytes': 0 }",
            sort = "{ 'updatedAt': -1 }")
    List<ApplicationDraft> findSummariesByOwnerIdAndWorkflowStatusOrderByUpdatedAtDesc(
            String ownerId, DraftWorkflowStatus workflowStatus, Pageable pageable);

    @Query(
            value = "{ 'ownerId': ?0, 'workflowStatus': { $in: ?1 } }",
            fields = "{ 'resumeArtifactBytes': 0 }",
            sort = "{ 'updatedAt': -1 }")
    List<ApplicationDraft> findSummariesByOwnerIdAndWorkflowStatusInOrderByUpdatedAtDesc(
            String ownerId, List<DraftWorkflowStatus> statuses, Pageable pageable);

    long countByOwnerId(String ownerId);

    long countByOwnerIdAndWorkflowStatus(String ownerId, DraftWorkflowStatus workflowStatus);

    long deleteByOwnerId(String ownerId);
}
