package com.hirelens.apply.discovery.repository;

import com.hirelens.apply.discovery.model.DiscoveredJob;
import java.util.List;
import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface DiscoveredJobRepository extends MongoRepository<DiscoveredJob, String> {

    Optional<DiscoveredJob> findByCanonicalJobFingerprint(String canonicalJobFingerprint);

    List<DiscoveredJob> findByIsActiveTrue();

    long countByIsActiveTrue();

    void deleteByLastBatchId(String lastBatchId);
}
