package com.hirelens.apply.evaluation.repository;

import com.hirelens.apply.evaluation.model.UserJobEvaluation;
import java.util.List;
import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface UserJobEvaluationRepository extends MongoRepository<UserJobEvaluation, String> {

    Optional<UserJobEvaluation> findByOwnerIdAndJobId(String ownerId, String jobId);

    List<UserJobEvaluation> findByOwnerId(String ownerId);

    void deleteByOwnerId(String ownerId);

    void deleteByJobId(String jobId);
}
