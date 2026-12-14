package com.hirelens.apply.profile.controller;

import com.hirelens.apply.profile.dto.AnswerBankEntryResponse;
import com.hirelens.apply.profile.dto.AnswerBankListResponse;
import com.hirelens.apply.profile.dto.CandidateProfileResponse;
import com.hirelens.apply.profile.dto.CreateAnswerBankEntryRequest;
import com.hirelens.apply.profile.dto.ImportResumeLinksRequest;
import com.hirelens.apply.profile.dto.ImportResumeLinksResponse;
import com.hirelens.apply.profile.dto.UpdateAnswerBankEntryRequest;
import com.hirelens.apply.profile.dto.UpsertCandidateProfileRequest;
import com.hirelens.apply.profile.model.AnswerCategory;
import com.hirelens.apply.profile.model.SensitivityLevel;
import com.hirelens.apply.profile.service.AnswerBankService;
import com.hirelens.apply.profile.service.CandidateProfileService;
import com.hirelens.common.util.PaginationUtils;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/apply")
public class ApplyProfileController {

    private final CandidateProfileService candidateProfileService;
    private final AnswerBankService answerBankService;

    public ApplyProfileController(
            CandidateProfileService candidateProfileService,
            AnswerBankService answerBankService) {
        this.candidateProfileService = candidateProfileService;
        this.answerBankService = answerBankService;
    }

    @GetMapping("/profile")
    public ResponseEntity<CandidateProfileResponse> getProfile() {
        return ResponseEntity.ok(candidateProfileService.getProfile());
    }

    @PutMapping("/profile")
    public ResponseEntity<CandidateProfileResponse> upsertProfile(
            @Valid @RequestBody UpsertCandidateProfileRequest request) {
        return ResponseEntity.ok(candidateProfileService.upsertProfile(request));
    }

    @PostMapping("/profile/import-resume-links")
    public ResponseEntity<ImportResumeLinksResponse> importResumeLinks(
            @Valid @RequestBody ImportResumeLinksRequest request) {
        return ResponseEntity.ok(candidateProfileService.importLinksFromResume(request));
    }

    @GetMapping("/answers")
    public ResponseEntity<AnswerBankListResponse> listAnswers(
            @RequestParam(required = false) AnswerCategory category,
            @RequestParam(required = false) SensitivityLevel sensitivityLevel,
            @RequestParam(defaultValue = "" + PaginationUtils.DEFAULT_PAGE) int page,
            @RequestParam(defaultValue = "" + PaginationUtils.DEFAULT_SIZE) int size) {
        return ResponseEntity.ok(answerBankService.listAnswers(category, sensitivityLevel, page, size));
    }

    @PostMapping("/answers")
    public ResponseEntity<AnswerBankEntryResponse> createAnswer(
            @Valid @RequestBody CreateAnswerBankEntryRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(answerBankService.createAnswer(request));
    }

    @PatchMapping("/answers/{id}")
    public ResponseEntity<AnswerBankEntryResponse> updateAnswer(
            @PathVariable String id,
            @Valid @RequestBody UpdateAnswerBankEntryRequest request) {
        return ResponseEntity.ok(answerBankService.updateAnswer(id, request));
    }

    @DeleteMapping("/answers/{id}")
    public ResponseEntity<Void> deleteAnswer(@PathVariable String id) {
        answerBankService.deleteAnswer(id);
        return ResponseEntity.noContent().build();
    }
}
