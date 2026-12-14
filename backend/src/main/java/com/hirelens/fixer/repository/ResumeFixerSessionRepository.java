package com.hirelens.fixer.repository;

import com.hirelens.fixer.model.ResumeFixerSession;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface ResumeFixerSessionRepository extends MongoRepository<ResumeFixerSession, String> {

    Optional<ResumeFixerSession> findByIdAndOwnerId(String id, String ownerId);

    List<ResumeFixerSession> findByOwnerIdOrderByCreatedAtDesc(String ownerId);

    List<ResumeFixerSession> findByOwnerIdOrderByCreatedAtDesc(String ownerId, Pageable pageable);

    List<ResumeFixerSession> findByOwnerIdAndAnalysisIdOrderByCreatedAtDesc(String ownerId, String analysisId);

    List<ResumeFixerSession> findByOwnerIdAndAnalysisIdOrderByCreatedAtDesc(
            String ownerId, String analysisId, Pageable pageable);

    long countByOwnerId(String ownerId);

    long countByOwnerIdAndAnalysisId(String ownerId, String analysisId);

    long countByOwnerIdAndCreatedAtGreaterThanEqual(String ownerId, Instant since);
}
