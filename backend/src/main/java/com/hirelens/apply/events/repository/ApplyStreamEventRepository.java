package com.hirelens.apply.events.repository;

import com.hirelens.apply.events.model.ApplyStreamEvent;
import java.util.List;
import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface ApplyStreamEventRepository extends MongoRepository<ApplyStreamEvent, String> {

    List<ApplyStreamEvent> findTop100ByOwnerIdAndSequenceGreaterThanOrderBySequenceAsc(
            String ownerId, long sequence);

    List<ApplyStreamEvent> findTop20ByOwnerIdOrderBySequenceDesc(String ownerId);

    Optional<ApplyStreamEvent> findByOwnerIdAndEventId(String ownerId, String eventId);

    void deleteByOwnerId(String ownerId);
}
