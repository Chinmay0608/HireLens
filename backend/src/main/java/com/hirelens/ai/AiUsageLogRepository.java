package com.hirelens.ai;

import org.springframework.data.mongodb.repository.MongoRepository;

public interface AiUsageLogRepository extends MongoRepository<AiUsageLog, String> {
}
