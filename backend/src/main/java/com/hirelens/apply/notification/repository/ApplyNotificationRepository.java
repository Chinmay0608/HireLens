package com.hirelens.apply.notification.repository;

import com.hirelens.apply.notification.model.ApplyNotification;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface ApplyNotificationRepository extends MongoRepository<ApplyNotification, String> {

    List<ApplyNotification> findByOwnerIdOrderByCreatedAtDesc(String ownerId, Pageable pageable);

    List<ApplyNotification> findByOwnerIdAndDigestDate(String ownerId, String digestDate);

    List<ApplyNotification> findByOwnerIdAndReadFalse(String ownerId);

    Optional<ApplyNotification> findByIdAndOwnerId(String id, String ownerId);

    long countByOwnerId(String ownerId);

    long countByOwnerIdAndReadFalse(String ownerId);

    void deleteByOwnerId(String ownerId);
}
