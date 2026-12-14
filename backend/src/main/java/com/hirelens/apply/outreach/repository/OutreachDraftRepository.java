package com.hirelens.apply.outreach.repository;

import com.hirelens.apply.outreach.model.OutreachDraft;
import com.hirelens.apply.outreach.model.OutreachStatus;
import java.util.List;
import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface OutreachDraftRepository extends MongoRepository<OutreachDraft, String> {

    Optional<OutreachDraft> findByIdAndOwnerId(String id, String ownerId);

    List<OutreachDraft> findByOwnerIdOrderByUpdatedAtDesc(String ownerId);

    List<OutreachDraft> findByOwnerIdAndStatusOrderByUpdatedAtDesc(String ownerId, OutreachStatus status);

    void deleteByOwnerId(String ownerId);
}
