package com.hirelens.apply.submission.repository;

import com.hirelens.apply.submission.model.ApprovedDraftSnapshot;
import java.util.List;
import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface ApprovedDraftSnapshotRepository extends MongoRepository<ApprovedDraftSnapshot, String> {

    Optional<ApprovedDraftSnapshot> findByApprovalTokenIdAndOwnerId(String approvalTokenId, String ownerId);

    List<ApprovedDraftSnapshot> findByOwnerIdAndDraftIdOrderByVersionDesc(String ownerId, String draftId);

    void deleteByOwnerId(String ownerId);
}
