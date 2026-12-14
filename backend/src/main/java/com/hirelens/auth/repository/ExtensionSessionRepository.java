package com.hirelens.auth.repository;

import com.hirelens.auth.model.ExtensionSession;
import java.util.List;
import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface ExtensionSessionRepository extends MongoRepository<ExtensionSession, String> {

    List<ExtensionSession> findByOwnerIdOrderByIssuedAtDesc(String ownerId);

    Optional<ExtensionSession> findByJtiAndOwnerId(String jti, String ownerId);

    void deleteByOwnerId(String ownerId);
}
