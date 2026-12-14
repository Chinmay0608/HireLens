package com.hirelens.resume.controller;

import com.hirelens.resume.dto.DeleteResumeResponse;
import com.hirelens.resume.dto.ResumeDetailResponse;
import com.hirelens.resume.dto.ResumeListResponse;
import com.hirelens.resume.service.ResumeService;
import java.net.URI;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/resumes")
public class ResumeController {

    private final ResumeService resumeService;

    public ResumeController(ResumeService resumeService) {
        this.resumeService = resumeService;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ResumeDetailResponse> uploadResume(
            @RequestPart("file") MultipartFile file,
            @RequestParam(name = "seniorityProfile", required = false) String seniorityProfile) {
        ResumeDetailResponse created = resumeService.uploadResume(file, seniorityProfile);
        URI location = URI.create("/api/v1/resumes/" + created.id());
        return ResponseEntity.created(location).body(created);
    }

    @GetMapping
    public ResponseEntity<ResumeListResponse> listResumes(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        return ResponseEntity.ok(resumeService.listResumes(page, size));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ResumeDetailResponse> getResume(@PathVariable String id) {
        return ResponseEntity.ok(resumeService.getResume(id));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<DeleteResumeResponse> deleteResume(
            @PathVariable String id,
            @RequestParam(name = "cascade", defaultValue = "false") boolean cascade) {
        return ResponseEntity.ok(resumeService.deleteResume(id, cascade));
    }
}
