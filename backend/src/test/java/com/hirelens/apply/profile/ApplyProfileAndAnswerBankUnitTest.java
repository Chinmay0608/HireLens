package com.hirelens.apply.profile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hirelens.apply.profile.dto.AnswerBankEntryResponse;
import com.hirelens.apply.profile.dto.CandidateProfileResponse;
import com.hirelens.apply.profile.dto.CreateAnswerBankEntryRequest;
import com.hirelens.apply.profile.dto.EligibilityPolicyDto;
import com.hirelens.apply.profile.dto.ImportResumeLinksRequest;
import com.hirelens.apply.profile.dto.ImportResumeLinksResponse;
import com.hirelens.apply.profile.dto.ImportResumeLinksResponse.ProfileLinksDto;
import com.hirelens.apply.profile.dto.UpsertCandidateProfileRequest;
import com.hirelens.apply.profile.model.AnswerBankEntry;
import com.hirelens.apply.profile.model.AnswerCategory;
import com.hirelens.apply.profile.model.CandidateProfile;
import com.hirelens.apply.profile.model.SensitivityLevel;
import com.hirelens.apply.profile.repository.AnswerBankEntryRepository;
import com.hirelens.apply.profile.repository.CandidateProfileRepository;
import com.hirelens.apply.profile.service.AnswerBankService;
import com.hirelens.apply.profile.service.CandidateProfileService;
import com.hirelens.apply.profile.service.ProfileInputSanitizer;
import com.hirelens.apply.profile.service.ResumeLinkProfileMapper;
import com.hirelens.common.context.OwnerContext;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.config.MongoIndexInitializer;
import com.hirelens.resume.model.ExtractedLink;
import com.hirelens.resume.model.ExtractedLink.LinkSource;
import com.hirelens.resume.model.Resume;
import com.hirelens.resume.model.StructuralAtsReport;
import com.hirelens.resume.repository.ResumeRepository;
import java.util.List;
import java.util.Optional;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.IndexOperations;

class ApplyProfileAndAnswerBankUnitTest {

    private CandidateProfileRepository profileRepository;
    private AnswerBankEntryRepository answerRepository;
    private ResumeRepository resumeRepository;
    private ResumeLinkProfileMapper linkMapper;
    private OwnerContext ownerContext;
    private CandidateProfileService profileService;
    private AnswerBankService answerBankService;

    @BeforeEach
    void setUp() {
        profileRepository = mock(CandidateProfileRepository.class);
        answerRepository = mock(AnswerBankEntryRepository.class);
        resumeRepository = mock(ResumeRepository.class);
        linkMapper = new ResumeLinkProfileMapper();
        ownerContext = () -> "owner-unit-1";
        profileService = new CandidateProfileService(profileRepository, resumeRepository, linkMapper, ownerContext);
        answerBankService = new AnswerBankService(answerRepository, ownerContext);
    }

    @Test
    void emptyProfileStartsWithoutHardcodedPiiAndUsesSafePolicyDefaults() {
        when(profileRepository.findByOwnerId("owner-unit-1")).thenReturn(Optional.empty());

        CandidateProfileResponse response = profileService.getProfile();

        assertThat(response.initialized()).isFalse();
        assertThat(response.fullName()).isNull();
        assertThat(response.email()).isNull();
        assertThat(response.phone()).isNull();
        assertThat(response.linkedinUrl()).isNull();
        assertThat(response.githubUrl()).isNull();
        assertThat(response.eligibilityPolicy().minExperienceYears()).isEqualTo(0.0);
        assertThat(response.eligibilityPolicy().maxExperienceYears()).isEqualTo(1.0);
        assertThat(response.eligibilityPolicy().allowExplicitFresherOverride()).isTrue();
        assertThat(response.eligibilityPolicy().indiaRemoteEligible()).isTrue();
        assertThat(response.eligibilityPolicy().willingToRelocateIndia()).isTrue();
        assertThat(response.eligibilityPolicy().allowInternationalRemoteOnlyWhenIndiaExplicit()).isTrue();
        assertThat(response.eligibilityPolicy().includeUndisclosedCompensationInReviewQueue()).isTrue();
        assertThat(response.eligibilityPolicy().targetGraduationYear()).isNull();
        assertThat(response.eligibilityPolicy().minTargetCompensationInrLpa()).isNull();
    }

    @Test
    void urlSanitizationRejectsUnsafeSchemesAndNormalizesValidHttpUrls() {
        assertThat(ProfileInputSanitizer.sanitizeOptionalUrl("  https://GitHub.com/fixture-user/  ", "githubUrl"))
                .isEqualTo("https://github.com/fixture-user");
        assertThat(ProfileInputSanitizer.sanitizeOptionalUrl("www.linkedin.com/in/fixture-user", "linkedinUrl"))
                .isEqualTo("https://www.linkedin.com/in/fixture-user");
        assertThat(ProfileInputSanitizer.sanitizeOptionalUrl("   ", "portfolioUrl")).isNull();

        for (String unsafe : List.of(
                "javascript:alert(1)",
                "data:text/html,<script>alert(1)</script>",
                "file:///etc/passwd",
                "ftp://example.com/file",
                "not a valid url with spaces",
                "https://user:pass@example.com")) {
            assertThatThrownBy(() -> ProfileInputSanitizer.sanitizeOptionalUrl(unsafe, "portfolioUrl"))
                    .isInstanceOf(HireLensException.class)
                    .extracting(ex -> ((HireLensException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.VALIDATION_FAILED);
        }
    }

    @Test
    void profileUpsertValidatesExperienceRangeAndEmail() {
        when(profileRepository.findByOwnerId("owner-unit-1")).thenReturn(Optional.empty());

        UpsertCandidateProfileRequest invalidRange = new UpsertCandidateProfileRequest(
                "Alex Fixture",
                "alex@example.com",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                2027,
                null,
                new EligibilityPolicyDto(
                        List.of("Software Engineer"),
                        List.of(),
                        List.of("Java"),
                        List.of(),
                        2027,
                        2.0,
                        1.0,
                        true,
                        true,
                        true,
                        List.of("Bengaluru"),
                        true,
                        10.0,
                        true));

        assertThatThrownBy(() -> profileService.upsertProfile(invalidRange))
                .isInstanceOf(HireLensException.class)
                .hasMessageContaining("maxExperienceYears");

        UpsertCandidateProfileRequest invalidEmail = new UpsertCandidateProfileRequest(
                "Alex Fixture",
                "not-an-email",
                null, null, null, null, null, null, null,
                null, null, null, null, null, null);

        assertThatThrownBy(() -> profileService.upsertProfile(invalidEmail))
                .isInstanceOf(HireLensException.class)
                .hasMessageContaining("email");
    }

    @Test
    void sensitivityLevelRulesAlwaysRequireConfirmationForSensitiveAndLegalEntries() {
        when(answerRepository.existsByOwnerIdAndQuestionKey(any(), any())).thenReturn(false);
        when(answerRepository.save(any(AnswerBankEntry.class))).thenAnswer(inv -> {
            AnswerBankEntry saved = inv.getArgument(0);
            saved.setId(new ObjectId().toHexString());
            return saved;
        });

        // Caller explicitly passes false for LEGAL — domain rule must override to true
        AnswerBankEntryResponse legalRes = answerBankService.createAnswer(new CreateAnswerBankEntryRequest(
                AnswerCategory.WORK_AUTHORIZATION,
                "India Work Auth!",
                "Are you legally authorized to work in India?",
                List.of("Eligible to work in India?"),
                "Yes, legally authorized to work in India.",
                SensitivityLevel.LEGAL,
                false,
                true));

        assertThat(legalRes.questionKey()).isEqualTo("india_work_auth");
        assertThat(legalRes.requiresConfirmationPerApplication()).isTrue();

        // Caller omits flag (null) for SENSITIVE — must default to true
        AnswerBankEntryResponse sensitiveRes = answerBankService.createAnswer(new CreateAnswerBankEntryRequest(
                AnswerCategory.COMPENSATION,
                "expected-ctc",
                "Expected CTC",
                List.of(),
                "10+ LPA INR",
                SensitivityLevel.SENSITIVE,
                null,
                true));

        assertThat(sensitiveRes.questionKey()).isEqualTo("expected_ctc");
        assertThat(sensitiveRes.requiresConfirmationPerApplication()).isTrue();

        // STANDARD honors false when requested
        AnswerBankEntryResponse standardRes = answerBankService.createAnswer(new CreateAnswerBankEntryRequest(
                AnswerCategory.EDUCATION,
                "grad_year",
                "Graduation Year",
                List.of(),
                "2027",
                SensitivityLevel.STANDARD,
                false,
                true));

        assertThat(standardRes.requiresConfirmationPerApplication()).isFalse();
    }

    @Test
    void resumeLinkImportMapsProfileUrlsWithoutInventingAndPreservesExistingLinks() {
        String resumeId = new ObjectId().toHexString();
        StructuralAtsReport report = new StructuralAtsReport(
                90, 1, 450,
                List.of("EDUCATION", "SKILLS", "PROJECTS"),
                List.of(), List.of(),
                true, true,
                List.of(),
                false, List.of(), "ENTRY_LEVEL", "disclaimer",
                List.of(), List.of(), List.of(),
                List.of(
                        new ExtractedLink("https://linkedin.com/in/fixture-dev", "LinkedIn", LinkSource.PDF_ANNOTATION, 1, null),
                        new ExtractedLink("https://github.com/fixture-dev/sample-repo", "[Github]", LinkSource.PDF_ANNOTATION, 1, null),
                        new ExtractedLink("https://github.com/fixture-dev", "GitHub", LinkSource.PDF_ANNOTATION, 1, null),
                        new ExtractedLink("https://leetcode.com/u/fixture-dev", "LeetCode", LinkSource.PDF_ANNOTATION, 1, null),
                        new ExtractedLink("https://fixture-dev.vercel.app", "Portfolio", LinkSource.PDF_ANNOTATION, 1, null),
                        new ExtractedLink("https://coursera.org/verify/cert123", "[Certificate]", LinkSource.PDF_ANNOTATION, 1, null),
                        new ExtractedLink("https://arxiv.org/abs/2501.00001", "[Paper]", LinkSource.PDF_ANNOTATION, 1, null)));

        Resume resume = new Resume("owner-unit-1", "fixture.pdf", "application/pdf", "PDF", 1000L, "hash", "text", report);
        resume.setId(resumeId);

        CandidateProfile existingProfile = new CandidateProfile("owner-unit-1");
        existingProfile.setGithubUrl("https://github.com/already-set");

        when(resumeRepository.findByIdAndOwnerId(resumeId, "owner-unit-1")).thenReturn(Optional.of(resume));
        when(profileRepository.findByOwnerId("owner-unit-1")).thenReturn(Optional.of(existingProfile));

        ImportResumeLinksResponse result = profileService.importLinksFromResume(new ImportResumeLinksRequest(resumeId));

        assertThat(result.extracted()).isEqualTo(new ProfileLinksDto(
                "https://linkedin.com/in/fixture-dev",
                "https://github.com/fixture-dev",
                "https://fixture-dev.vercel.app",
                "https://leetcode.com/u/fixture-dev"));
        // Existing githubUrl is preserved while blank fields are filled
        assertThat(result.merged()).isEqualTo(new ProfileLinksDto(
                "https://linkedin.com/in/fixture-dev",
                "https://github.com/already-set",
                "https://fixture-dev.vercel.app",
                "https://leetcode.com/u/fixture-dev"));
        // Project repo, certificate, and paper links remain unmatched (not falsely mapped to portfolio)
        assertThat(result.unmatchedLinks()).containsExactlyInAnyOrder(
                "https://github.com/fixture-dev/sample-repo",
                "https://coursera.org/verify/cert123",
                "https://arxiv.org/abs/2501.00001");
    }

    @Test
    void resumeLinkImportDoesNotInventGithubProfileFromRepositoryOnlyLink() {
        StructuralAtsReport report = new StructuralAtsReport(
                85, 1, 300,
                List.of(), List.of(), List.of(),
                true, true, List.of(), false, List.of(), "ENTRY_LEVEL", "d",
                List.of(), List.of(), List.of(),
                List.of(new ExtractedLink("https://github.com/only-repo-owner/my-project", "Project", LinkSource.PDF_ANNOTATION, 1, null)));

        ResumeLinkProfileMapper.MappedResumeLinks mapped = linkMapper.mapFromReport(report);

        assertThat(mapped.extracted().githubUrl()).isNull();
        assertThat(mapped.extracted().linkedinUrl()).isNull();
        assertThat(mapped.extracted().portfolioUrl()).isNull();
        assertThat(mapped.extracted().leetcodeUrl()).isNull();
        assertThat(mapped.unmatchedLinks()).containsExactly("https://github.com/only-repo-owner/my-project");
    }

    @Test
    void mongoIndexInitializerRegistersCandidateProfileAndAnswerBankIndexes() {
        MongoTemplate mongoTemplate = mock(MongoTemplate.class);
        IndexOperations ops = mock(IndexOperations.class);
        when(mongoTemplate.indexOps(any(Class.class))).thenReturn(ops);

        MongoIndexInitializer initializer = new MongoIndexInitializer(mongoTemplate, true, true);
        initializer.ensureIndexes();

        verify(mongoTemplate).indexOps(CandidateProfile.class);
        verify(mongoTemplate).indexOps(AnswerBankEntry.class);

        ArgumentCaptor<Index> captor = ArgumentCaptor.forClass(Index.class);
        verify(ops, atLeastOnce()).createIndex(captor.capture());

        List<String> indexNames = captor.getAllValues().stream()
                .map(idx -> idx.getIndexOptions().getString("name"))
                .toList();

        assertThat(indexNames).contains(
                "idx_candidate_profiles_owner_unique",
                "idx_answer_bank_owner_category_key",
                "idx_answer_bank_owner_key_unique",
                "idx_answer_bank_owner_updated");
    }
}
