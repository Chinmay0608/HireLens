package com.hirelens.apply.profile.repository;

import com.hirelens.apply.profile.model.CandidateProfile;
import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface CandidateProfileRepository extends MongoRepository<CandidateProfile, String> {

    Optional<CandidateProfile> findByOwnerId(String ownerId);

    void deleteByOwnerId(String ownerId);
}
