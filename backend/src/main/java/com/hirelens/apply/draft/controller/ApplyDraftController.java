package com.hirelens.apply.draft.controller;

import com.hirelens.apply.draft.dto.AnalyzeQuestionsRequest;
import com.hirelens.apply.draft.dto.ApplicationDraftListResponse;
import com.hirelens.apply.draft.dto.ApplicationDraftResponse;
import com.hirelens.apply.draft.dto.CreateApplicationDraftRequest;
import com.hirelens.apply.draft.dto.DraftAiAnswersRequest;
import com.hirelens.apply.draft.dto.UpdateDraftAnswersRequest;
import com.hirelens.apply.draft.dto.UpdateDraftResumeRequest;
import com.hirelens.apply.draft.model.DraftWorkflowStatus;
import com.hirelens.apply.draft.service.ApplicationDraftService;
import com.hirelens.apply.draft.service.ApplicationDraftService.DeliverableResumeFile;
import com.hirelens.apply.draft.service.ApplicationQuestionService;
import com.hirelens.apply.draft.service.GroundedAnswerDrafter;
import com.hirelens.common.util.PaginationUtils;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Authenticated HireLens Apply Draft creation, resume binding, and deliverable download endpoints.
 */
@RestController
@RequestMapping("/api/v1/apply/drafts")
public class ApplyDraftController {

    private final ApplicationDraftService draftService;
    private final ApplicationQuestionService questionService;
    private final GroundedAnswerDrafter groundedAnswerDrafter;

    public ApplyDraftController(
            ApplicationDraftService draftService,
            ApplicationQuestionService questionService,
            GroundedAnswerDrafter groundedAnswerDrafter) {
        this.draftService = draftService;
        this.questionService = questionService;
        this.groundedAnswerDrafter = groundedAnswerDrafter;
    }

    @PostMapping
    public ResponseEntity<ApplicationDraftResponse> createDraft(
            @Valid @RequestBody CreateApplicationDraftRequest request) {
        ApplicationDraftResponse created = draftService.createDraft(
                request.jobId(),
                request.resumeId(),
                request.fixerSessionId(),
                request.sourceType());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping
    public ResponseEntity<ApplicationDraftListResponse> listDrafts(
            @RequestParam(defaultValue = "" + PaginationUtils.DEFAULT_PAGE) int page,
            @RequestParam(defaultValue = "" + PaginationUtils.DEFAULT_SIZE) int size,
            @RequestParam(required = false) DraftWorkflowStatus status) {
        return ResponseEntity.ok(draftService.listDrafts(status, page, size));
    }

    @GetMapping("/{draftId}")
    public ResponseEntity<ApplicationDraftResponse> getDraft(@PathVariable String draftId) {
        return ResponseEntity.ok(draftService.getDraft(draftId));
    }

    @PatchMapping("/{draftId}/resume")
    public ResponseEntity<ApplicationDraftResponse> updateDraftResume(
            @PathVariable String draftId,
            @Valid @RequestBody UpdateDraftResumeRequest request) {
        ApplicationDraftResponse updated = draftService.updateDraftResume(
                draftId,
                request.resumeId(),
                request.fixerSessionId(),
                request.sourceType());
        return ResponseEntity.ok(updated);
    }

    @GetMapping("/{draftId}/resume-file")
    public ResponseEntity<byte[]> downloadBoundResume(@PathVariable String draftId) {
        DeliverableResumeFile file = draftService.loadDeliverableResumeBytes(draftId);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(file.contentType()));
        headers.setContentDisposition(ContentDisposition.attachment().filename(file.filename()).build());
        headers.setContentLength(file.content().length);
        if (file.artifactSha256() != null) {
            headers.set("X-Artifact-Sha256", file.artifactSha256());
        }
        return ResponseEntity.ok().headers(headers).body(file.content());
    }

    @PostMapping("/{draftId}/questions/analyze")
    public ResponseEntity<ApplicationDraftResponse> analyzeQuestions(
            @PathVariable String draftId,
            @Valid @RequestBody AnalyzeQuestionsRequest request) {
        return ResponseEntity.ok(
                questionService.ingestAndMapQuestions(draftId, request.questions()));
    }

    @PostMapping("/{draftId}/questions/draft-ai")
    public ResponseEntity<ApplicationDraftResponse> draftAiAnswers(
            @PathVariable String draftId,
            @RequestBody(required = false) DraftAiAnswersRequest request) {
        List<String> targetIds = request != null ? request.questionIds() : null;
        return ResponseEntity.ok(
                groundedAnswerDrafter.draftOpenEndedAnswers(draftId, targetIds));
    }

    @PatchMapping("/{draftId}/answers")
    public ResponseEntity<ApplicationDraftResponse> updateDraftAnswers(
            @PathVariable String draftId,
            @Valid @RequestBody UpdateDraftAnswersRequest request) {
        return ResponseEntity.ok(
                questionService.updateDraftAnswers(
                        draftId, request.answers(), request.saveVerifiedToAnswerBank()));
    }
}
