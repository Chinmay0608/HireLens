package com.hirelens.resume.repository;

import com.hirelens.resume.model.Resume;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;

public interface ResumeRepository extends MongoRepository<Resume, String> {

    @Query(value = "{ 'ownerId': ?0 }", fields = "{ 'extractedText': 0, 'originalFileBytes': 0 }", sort = "{ 'createdAt': -1 }")
    List<Resume> findSummariesByOwnerIdOrderByCreatedAtDesc(String ownerId);

    @Query(value = "{ 'ownerId': ?0 }", fields = "{ 'extractedText': 0, 'originalFileBytes': 0 }", sort = "{ 'createdAt': -1 }")
    List<Resume> findSummariesByOwnerIdOrderByCreatedAtDesc(String ownerId, Pageable pageable);

    Optional<Resume> findByIdAndOwnerId(String id, String ownerId);

    boolean existsByOwnerIdAndContentHash(String ownerId, String contentHash);

    long countByOwnerId(String ownerId);

    long deleteByIdAndOwnerId(String id, String ownerId);
}
