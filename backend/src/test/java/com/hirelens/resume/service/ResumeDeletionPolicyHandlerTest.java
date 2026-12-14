package com.hirelens.resume.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hirelens.common.context.OwnerContext;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.config.ResumeIngestionProperties;
import com.hirelens.config.StructuralAtsProperties;
import com.hirelens.resume.model.Resume;
import com.hirelens.resume.parser.DocumentParserFactory;
import com.hirelens.resume.parser.StructuralAtsAnalyzer;
import com.hirelens.resume.repository.ResumeRepository;
import com.mongodb.client.result.DeleteResult;
import com.mongodb.client.result.UpdateResult;
import java.time.Instant;
import java.util.Optional;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

class ResumeDeletionPolicyHandlerTest {

    private MongoTemplate mongoTemplate;
    private ResumeDeletionPolicyHandler handler;

    @BeforeEach
    void setUp() {
        mongoTemplate = mock(MongoTemplate.class);
        handler = new ResumeDeletionPolicyHandler(mongoTemplate);
    }

    @Test
    void nonCascadeScrubsFixerSessionsAtomicallyAndIsIdempotentOnRetry() {
        Resume resume = sampleResume();
        UpdateResult ack = UpdateResult.acknowledged(2L, 2L, null);
        when(mongoTemplate.updateMulti(any(Query.class), any(Update.class), eq("resume_fixer_sessions")))
                .thenReturn(ack);

        Instant now = Instant.now();
        long first = handler.handleReferencingFixerSessions(resume, false, now);
        long retry = handler.handleReferencingFixerSessions(resume, false, now.plusSeconds(5));

        assertThat(first).isEqualTo(2L);
        assertThat(retry).isEqualTo(2L);
        // 3 atomic updateMulti calls per run (root scrub, suggestion scrub, revisionHistory scrub)
        verify(mongoTemplate, times(6))
                .updateMulti(any(Query.class), any(Update.class), eq("resume_fixer_sessions"));
    }

    @Test
    void cascadeHardDeletesAllReferencingFixerSessions() {
        Resume resume = sampleResume();
        when(mongoTemplate.remove(any(Query.class), eq("resume_fixer_sessions")))
                .thenReturn(DeleteResult.acknowledged(3L));

        long deleted = handler.handleReferencingFixerSessions(resume, true, Instant.now());

        assertThat(deleted).isEqualTo(3L);
        verify(mongoTemplate).remove(any(Query.class), eq("resume_fixer_sessions"));
    }

    @Test
    void unacknowledgedCleanupThrowsAndPreventsResumeDeletionFromSilentlySucceeding() {
        Resume resume = sampleResume();
        ResumeRepository resumeRepo = mock(ResumeRepository.class);
        OwnerContext ownerContext = () -> resume.getOwnerId();
        when(resumeRepo.findByIdAndOwnerId(resume.getId(), resume.getOwnerId()))
                .thenReturn(Optional.of(resume));

        when(mongoTemplate.updateMulti(any(Query.class), any(Update.class), eq("analyses")))
                .thenReturn(UpdateResult.acknowledged(1L, 1L, null));
        when(mongoTemplate.updateMulti(any(Query.class), any(Update.class), eq("resume_fixer_sessions")))
                .thenReturn(UpdateResult.unacknowledged());

        ResumeService resumeService = new ResumeService(
                mock(FileValidationService.class),
                mock(DocumentParserFactory.class),
                mock(StructuralAtsAnalyzer.class),
                resumeRepo,
                handler,
                ownerContext,
                new ResumeIngestionProperties(),
                new StructuralAtsProperties());

        assertThatThrownBy(() -> resumeService.deleteResume(resume.getId(), false))
                .isInstanceOf(HireLensException.class)
                .extracting(ex -> ((HireLensException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INTERNAL_ERROR);

        // Source resume MUST NOT be deleted when cleanup fails!
        verify(resumeRepo, never()).deleteByIdAndOwnerId(any(), any());
    }

    private Resume sampleResume() {
        Resume resume = new Resume(
                "owner-1", "cv.pdf", "application/pdf", "PDF", 2048L, "hash", "Alex Mercer text", null);
        resume.setId(new ObjectId().toHexString());
        return resume;
    }
}
