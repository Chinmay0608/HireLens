package com.hirelens.apply.submission.repository;

import com.hirelens.apply.submission.model.ApplicationOutcomeStatus;
import com.hirelens.apply.submission.model.SubmissionReceipt;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface SubmissionReceiptRepository extends MongoRepository<SubmissionReceipt, String> {

    Optional<SubmissionReceipt> findByOwnerIdAndDraftId(String ownerId, String draftId);

    List<SubmissionReceipt> findByOwnerIdOrderBySubmittedAtDesc(String ownerId);

    List<SubmissionReceipt> findByOwnerIdOrderBySubmittedAtDesc(String ownerId, Pageable pageable);

    List<SubmissionReceipt> findByOwnerIdAndOutcomeStatusOrderBySubmittedAtDesc(
            String ownerId, ApplicationOutcomeStatus outcomeStatus, Pageable pageable);

    long countByOwnerId(String ownerId);

    long countByOwnerIdAndOutcomeStatus(String ownerId, ApplicationOutcomeStatus outcomeStatus);

    void deleteByOwnerId(String ownerId);
}
