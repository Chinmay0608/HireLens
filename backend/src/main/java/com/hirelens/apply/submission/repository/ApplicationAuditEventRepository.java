package com.hirelens.apply.submission.repository;

import com.hirelens.apply.submission.model.ApplicationAuditEvent;
import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface ApplicationAuditEventRepository extends MongoRepository<ApplicationAuditEvent, String> {

    List<ApplicationAuditEvent> findByOwnerIdAndDraftIdOrderByCreatedAtAsc(String ownerId, String draftId);

    void deleteByOwnerId(String ownerId);
}
