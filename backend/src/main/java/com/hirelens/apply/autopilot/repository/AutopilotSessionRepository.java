package com.hirelens.apply.autopilot.repository;

import com.hirelens.apply.autopilot.model.AutopilotSession;
import com.hirelens.apply.autopilot.model.AutopilotSessionStatus;
import java.util.List;
import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface AutopilotSessionRepository extends MongoRepository<AutopilotSession, String> {

    Optional<AutopilotSession> findByIdAndOwnerId(String id, String ownerId);

    Optional<AutopilotSession> findFirstByOwnerIdAndStatusInOrderByUpdatedAtDesc(
            String ownerId, List<AutopilotSessionStatus> statuses);

    Optional<AutopilotSession> findFirstByOwnerIdOrderByUpdatedAtDesc(String ownerId);

    List<AutopilotSession> findByOwnerIdAndStatusIn(String ownerId, List<AutopilotSessionStatus> statuses);

    void deleteByOwnerId(String ownerId);
}
