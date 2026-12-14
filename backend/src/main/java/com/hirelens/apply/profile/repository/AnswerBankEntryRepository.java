package com.hirelens.apply.profile.repository;

import com.hirelens.apply.profile.model.AnswerBankEntry;
import com.hirelens.apply.profile.model.AnswerCategory;
import com.hirelens.apply.profile.model.SensitivityLevel;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface AnswerBankEntryRepository extends MongoRepository<AnswerBankEntry, String> {

    Optional<AnswerBankEntry> findByIdAndOwnerId(String id, String ownerId);

    Optional<AnswerBankEntry> findByOwnerIdAndQuestionKey(String ownerId, String questionKey);

    List<AnswerBankEntry> findByOwnerId(String ownerId);

    boolean existsByOwnerIdAndQuestionKey(String ownerId, String questionKey);

    boolean existsByOwnerIdAndQuestionKeyAndIdNot(String ownerId, String questionKey, String id);

    List<AnswerBankEntry> findByOwnerIdOrderByUpdatedAtDesc(String ownerId, Pageable pageable);

    long countByOwnerId(String ownerId);

    List<AnswerBankEntry> findByOwnerIdAndCategoryOrderByUpdatedAtDesc(
            String ownerId, AnswerCategory category, Pageable pageable);

    long countByOwnerIdAndCategory(String ownerId, AnswerCategory category);

    List<AnswerBankEntry> findByOwnerIdAndSensitivityLevelOrderByUpdatedAtDesc(
            String ownerId, SensitivityLevel sensitivityLevel, Pageable pageable);

    long countByOwnerIdAndSensitivityLevel(String ownerId, SensitivityLevel sensitivityLevel);

    List<AnswerBankEntry> findByOwnerIdAndCategoryAndSensitivityLevelOrderByUpdatedAtDesc(
            String ownerId, AnswerCategory category, SensitivityLevel sensitivityLevel, Pageable pageable);

    long countByOwnerIdAndCategoryAndSensitivityLevel(
            String ownerId, AnswerCategory category, SensitivityLevel sensitivityLevel);

    void deleteByIdAndOwnerId(String id, String ownerId);

    void deleteByOwnerId(String ownerId);
}
