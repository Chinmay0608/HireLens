package com.hirelens.apply.outreach;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.hirelens.agent.core.ResumeEvidenceGrounder;
import com.hirelens.ai.AiGateway;
import com.hirelens.ai.AiResponse;
import com.hirelens.apply.discovery.repository.DiscoveredJobRepository;
import com.hirelens.apply.evaluation.repository.UserJobEvaluationRepository;
import com.hirelens.apply.outreach.dto.OutreachDtos.ExtractContactRequest;
import com.hirelens.apply.outreach.dto.OutreachDtos.GenerateOutreachRequest;
import com.hirelens.apply.outreach.dto.OutreachDtos.OutreachDraftResponse;
import com.hirelens.apply.outreach.model.OutreachDraft;
import com.hirelens.apply.outreach.model.OutreachType;
import com.hirelens.apply.outreach.repository.OutreachDraftRepository;
import com.hirelens.apply.outreach.service.OutreachService;
import com.hirelens.apply.outreach.service.OutreachService.AiOutreachPayload;
import com.hirelens.apply.profile.model.CandidateProfile;
import com.hirelens.apply.profile.repository.CandidateProfileRepository;
import com.hirelens.common.context.OwnerContext;
import com.hirelens.resume.model.Resume;
import com.hirelens.resume.repository.ResumeRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;

class OutreachAiGroundingUnitTest {

    @Test
    void acceptsGroundedAiOutreachDraftAndRejectsUncitedHallucinations() {
        String ownerId = "owner-outreach-1";
        String resumeId = "6751a0000000000000000901";

        OutreachDraftRepository outreachRepo = mock(OutreachDraftRepository.class);
        CandidateProfileRepository profileRepo = mock(CandidateProfileRepository.class);
        ResumeRepository resumeRepo = mock(ResumeRepository.class);
        DiscoveredJobRepository jobRepo = mock(DiscoveredJobRepository.class);
        UserJobEvaluationRepository evalRepo = mock(UserJobEvaluationRepository.class);
        OwnerContext ownerContext = mock(OwnerContext.class);
        AiGateway aiGateway = mock(AiGateway.class);

        when(ownerContext.getCurrentOwnerId()).thenReturn(ownerId);

        CandidateProfile profile = new CandidateProfile();
        profile.setOwnerId(ownerId);
        profile.setFullName("Chinmay Maheshwari");
        profile.setGithubUrl("https://github.com/Chinmay0608");
        profile.setDegree("B.Tech");
        profile.setBranch("IT");
        profile.setGraduationYear(2027);
        when(profileRepo.findByOwnerId(ownerId)).thenReturn(Optional.of(profile));

        Resume resume = new Resume();
        resume.setId(resumeId);
        resume.setOwnerId(ownerId);
        resume.setOriginalFileName("Chinmay_Maheshwari_Resume.pdf");
        resume.setExtractedText("• Built 2 Spring Boot microservices over 3 Kafka topics with Redis distributed locks.\n• Shipped 238 passing tests in Trao.");
        when(resumeRepo.findSummariesByOwnerIdOrderByCreatedAtDesc(eq(ownerId), any(Pageable.class)))
                .thenReturn(List.of(resume));
        when(resumeRepo.findByIdAndOwnerId(resumeId, ownerId)).thenReturn(Optional.of(resume));

        when(outreachRepo.save(any(OutreachDraft.class))).thenAnswer(inv -> {
            OutreachDraft d = inv.getArgument(0);
            d.setId("6751a0000000000000000999");
            return d;
        });

        // 1. Grounded AI response is accepted with AI_GROUNDED mode
        AiOutreachPayload groundedPayload = new AiOutreachPayload(
                "Backend Intern Application — Chinmay Maheshwari",
                "Hi Team, I built 2 Spring Boot microservices over 3 Kafka topics and shipped 238 passing tests in Trao.",
                List.of("Built 2 Spring Boot microservices over 3 Kafka topics"));
        when(aiGateway.executeStructured(any(), eq(AiOutreachPayload.class)))
                .thenReturn(new AiResponse<>(groundedPayload, null));

        OutreachService service = new OutreachService(
                outreachRepo,
                profileRepo,
                resumeRepo,
                jobRepo,
                evalRepo,
                ownerContext,
                null,
                aiGateway,
                new ResumeEvidenceGrounder(),
                null);

        OutreachDraftResponse aiDraft = service.generateDraft(new GenerateOutreachRequest(
                OutreachType.COLD_EMAIL,
                null,
                "Riya",
                "riya@acme.dev",
                "Acme",
                "Backend Intern",
                null,
                "Hiring Backend Intern! Email riya@acme.dev",
                null,
                null));

        assertThat(aiDraft.generationMode()).isEqualTo("AI_GROUNDED");
        assertThat(aiDraft.groundingHighlights()).containsExactly("Built 2 Spring Boot microservices over 3 Kafka topics");
        assertThat(aiDraft.gmailComposeUrl()).startsWith("https://mail.google.com/mail/?view=cm&fs=1&to=riya%40acme.dev");

        // 2. Ungrounded/hallucinated citation falls back cleanly to DETERMINISTIC_TEMPLATE
        AiOutreachPayload hallucinatedPayload = new AiOutreachPayload(
                "Principal Architect at FakeCo",
                "I led 50 engineers at Google for 10 years.",
                List.of("led 50 engineers at Google for 10 years"));
        when(aiGateway.executeStructured(any(), eq(AiOutreachPayload.class)))
                .thenReturn(new AiResponse<>(hallucinatedPayload, null));

        OutreachDraftResponse fallbackDraft = service.generateDraft(new GenerateOutreachRequest(
                OutreachType.REFERRAL_REQUEST,
                null,
                "Ananya",
                "ananya@acme.dev",
                "Acme",
                "Software Engineer I",
                null,
                "DM or email ananya@acme.dev for referral!",
                null,
                null));

        assertThat(fallbackDraft.generationMode()).isEqualTo("DETERMINISTIC_TEMPLATE");
        assertThat(fallbackDraft.body()).contains("Ananya").contains("refer");
        assertThat(fallbackDraft.body()).doesNotContain("50 engineers");

        // 3. No-reply emails are filtered cleanly while real recruiting addresses are preserved
        assertThat(service.extractContacts(new ExtractContactRequest("NoReply@acme.dev careers@acme.dev")).emails())
                .containsExactly("careers@acme.dev");
    }
}
