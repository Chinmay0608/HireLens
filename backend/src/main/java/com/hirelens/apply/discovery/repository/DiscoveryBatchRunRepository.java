package com.hirelens.apply.discovery.repository;

import com.hirelens.apply.discovery.model.DiscoveryBatchRun;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface DiscoveryBatchRunRepository extends MongoRepository<DiscoveryBatchRun, String> {

    Optional<DiscoveryBatchRun> findByBatchId(String batchId);

    List<DiscoveryBatchRun> findAllByOrderByCompletedAtDesc(Pageable pageable);

    void deleteByBatchId(String batchId);
}
