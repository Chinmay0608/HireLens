package com.hirelens.analysis.repository;

import com.hirelens.analysis.model.Analysis;
import com.hirelens.analysis.model.AnalysisStatus;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;

public interface AnalysisRepository extends MongoRepository<Analysis, String> {

    Optional<Analysis> findByIdAndOwnerId(String id, String ownerId);

    @Query(
            value = "{ 'ownerId': ?0 }",
            fields = "{ 'jobDescription': 0, 'agentReports': 0, 'progressEvents': 0 }",
            sort = "{ 'createdAt': -1 }")
    List<Analysis> findSummariesByOwnerIdOrderByCreatedAtDesc(String ownerId);

    @Query(
            value = "{ 'ownerId': ?0 }",
            fields = "{ 'jobDescription': 0, 'agentReports': 0, 'progressEvents': 0 }",
            sort = "{ 'createdAt': -1 }")
    List<Analysis> findSummariesByOwnerIdOrderByCreatedAtDesc(String ownerId, Pageable pageable);

    long countByOwnerId(String ownerId);

    long countByOwnerIdAndCreatedAtGreaterThanEqual(String ownerId, Instant since);

    long countByOwnerIdAndAnalysisStatusIn(String ownerId, Collection<AnalysisStatus> statuses);

    Optional<Analysis> findFirstByOwnerIdAndResumeIdAndJobDescriptionHashAndAnalysisStatusIn(
            String ownerId,
            String resumeId,
            String jobDescriptionHash,
            Collection<AnalysisStatus> statuses);
}
