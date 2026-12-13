package com.smarthire.backend;

import com.smarthire.backend.core.config.DatabaseSeeder;
import com.smarthire.backend.core.config.SecurityConfig;
import com.smarthire.backend.core.config.SwaggerConfig;
import com.smarthire.backend.core.exception.BadRequestException;
import com.smarthire.backend.core.exception.ConflictException;
import com.smarthire.backend.core.exception.ForbiddenException;
import com.smarthire.backend.core.security.AuthRateLimitInterceptor;
import com.smarthire.backend.core.security.CustomAccessDeniedHandler;
import com.smarthire.backend.core.security.CustomAuthenticationEntryPoint;
import com.smarthire.backend.core.security.CustomUserDetails;
import com.smarthire.backend.core.security.CustomUserDetailsService;
import com.smarthire.backend.core.security.JwtAuthenticationFilter;
import com.smarthire.backend.core.security.JwtUtil;
import com.smarthire.backend.core.security.WebSocketAuthInterceptor;
import com.smarthire.backend.features.application.controller.ApplicationController;
import com.smarthire.backend.features.application.controller.EmployerApplicationController;
import com.smarthire.backend.features.application.dto.ApplyJobRequest;
import com.smarthire.backend.features.application.dto.ChangeStageRequest;
import com.smarthire.backend.features.application.entity.Application;
import com.smarthire.backend.features.application.repository.ApplicationAiResultRepository;
import com.smarthire.backend.features.application.repository.ApplicationNoteRepository;
import com.smarthire.backend.features.application.repository.ApplicationRepository;
import com.smarthire.backend.features.application.service.AiFilterService;
import com.smarthire.backend.features.application.service.ApplicationService;
import com.smarthire.backend.features.application.service.ApplicationServiceImpl;
import com.smarthire.backend.features.application.service.EmployerApplicationService;
import com.smarthire.backend.features.application.service.EmployerApplicationServiceImpl;
import com.smarthire.backend.features.auth.controller.AuthController;
import com.smarthire.backend.features.auth.dto.AuthResponse;
import com.smarthire.backend.features.auth.dto.ForgotPasswordRequest;
import com.smarthire.backend.features.auth.dto.OAuthExchangeRequest;
import com.smarthire.backend.features.auth.dto.RefreshTokenRequest;
import com.smarthire.backend.features.auth.entity.AuthProvider;
import com.smarthire.backend.features.auth.entity.RefreshToken;
import com.smarthire.backend.features.auth.entity.User;
import com.smarthire.backend.features.auth.repository.PasswordResetTokenRepository;
import com.smarthire.backend.features.auth.repository.RefreshTokenRepository;
import com.smarthire.backend.features.auth.repository.UserRepository;
import com.smarthire.backend.features.auth.service.AuthService;
import com.smarthire.backend.features.auth.service.AuthServiceImpl;
import com.smarthire.backend.features.auth.service.OAuthFlowService;
import com.smarthire.backend.features.candidate.controller.CvFileController;
import com.smarthire.backend.features.candidate.entity.AiCvParsed;
import com.smarthire.backend.features.candidate.entity.CandidateProfile;
import com.smarthire.backend.features.candidate.entity.CvFile;
import com.smarthire.backend.features.candidate.repository.AiCvParsedRepository;
import com.smarthire.backend.features.candidate.repository.CandidateEducationRepository;
import com.smarthire.backend.features.candidate.repository.CandidateExperienceRepository;
import com.smarthire.backend.features.candidate.repository.CandidateProfileRepository;
import com.smarthire.backend.features.candidate.repository.CandidateSkillRepository;
import com.smarthire.backend.features.candidate.repository.CvFileRepository;
import com.smarthire.backend.features.candidate.service.CvFileService;
import com.smarthire.backend.features.company.entity.Company;
import com.smarthire.backend.features.company.repository.CompanyRepository;
import com.smarthire.backend.features.interview.controller.InterviewController;
import com.smarthire.backend.features.interview.dto.CreateInterviewRequest;
import com.smarthire.backend.features.interview.dto.UpdateInterviewRequest;
import com.smarthire.backend.features.interview.entity.InterviewRoom;
import com.smarthire.backend.features.interview.repository.InterviewRoomRepository;
import com.smarthire.backend.features.interview.service.InterviewServiceImpl;
import com.smarthire.backend.features.job.entity.Job;
import com.smarthire.backend.features.job.repository.JobRepository;
import com.smarthire.backend.features.notification.service.NotificationService;
import com.smarthire.backend.features.notification.service.RealtimeEventService;
import com.smarthire.backend.features.onboarding.controller.OnboardingDocumentController;
import com.smarthire.backend.features.onboarding.repository.OnboardingDocumentRepository;
import com.smarthire.backend.features.onboarding.service.OnboardingDocumentService;
import com.smarthire.backend.features.onboarding.service.OnboardingServiceImpl;
import com.smarthire.backend.features.report.service.ReportExportServiceImpl;
import com.smarthire.backend.infrastructure.ai.service.AiService;
import com.smarthire.backend.infrastructure.storage.FileStorageService;
import com.smarthire.backend.shared.dto.ApiResponse;
import com.smarthire.backend.shared.enums.ApplicationStage;
import com.smarthire.backend.shared.enums.JobLevel;
import com.smarthire.backend.shared.enums.JobStatus;
import com.smarthire.backend.shared.enums.JobType;
import com.smarthire.backend.shared.enums.ParseStatus;
import com.smarthire.backend.shared.enums.Role;
import com.smarthire.backend.shared.service.EmailService;
import com.smarthire.backend.shared.service.EmailTemplates;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class SecurityHardeningTest {

    @TempDir
    Path tempDir;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private TransactionTemplate immediateTx() {
        return new TransactionTemplate() {
            @Override
            public <T> T execute(TransactionCallback<T> action) {
                return action.doInTransaction(mock(TransactionStatus.class));
            }
        };
    }

    private void authenticateAs(User user) {
        CustomUserDetails details = new CustomUserDetails(user);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(details, null, details.getAuthorities())
        );
    }

    private byte[] validPngBytes() {
        return new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00};
    }

    private byte[] validJpegBytes() {
        return new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10};
    }

    private byte[] validWebpBytes() {
        return new byte[]{'R', 'I', 'F', 'F', 0x24, 0x00, 0x00, 0x00, 'W', 'E', 'B', 'P', 'V', 'P', '8', ' '};
    }

    private byte[] validPdfBytes() {
        return "%PDF-1.7\n1 0 obj\n<<>>\nendobj\n".getBytes(StandardCharsets.US_ASCII);
    }

    private byte[] validDocxBytes() throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            zos.putNextEntry(new ZipEntry("[Content_Types].xml"));
            zos.write("<Types/>".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("word/document.xml"));
            zos.write("<document/>".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        return baos.toByteArray();
    }

    // ═══════════════════════════════════════════════════════════
    // 1. RBAC & Ownership (IDOR)
    // ═══════════════════════════════════════════════════════════

    @Test
    void rbacAnnotations_PresentOnApplicationEmployerAndInterviewControllers() throws NoSuchMethodException {
        Method changeStage = ApplicationController.class.getMethod("changeStage", Long.class, ChangeStageRequest.class);
        PreAuthorize stageAuth = changeStage.getAnnotation(PreAuthorize.class);
        assertNotNull(stageAuth);
        assertEquals("hasAnyRole('HR', 'ADMIN')", stageAuth.value());

        Method byJob = ApplicationController.class.getMethod("getApplicationsByJob", Long.class, String.class);
        PreAuthorize jobAuth = byJob.getAnnotation(PreAuthorize.class);
        assertNotNull(jobAuth);
        assertEquals("hasAnyRole('HR', 'ADMIN')", jobAuth.value());

        PreAuthorize empAuth = EmployerApplicationController.class.getAnnotation(PreAuthorize.class);
        assertNotNull(empAuth);
        assertEquals("hasAnyRole('HR', 'ADMIN')", empAuth.value());

        for (String methodName : List.of("createInterview", "updateInterview", "changeStatus", "deleteInterview", "generateQuestions")) {
            Method m = Arrays.stream(InterviewController.class.getMethods())
                    .filter(it -> it.getName().equals(methodName))
                    .findFirst()
                    .orElseThrow();
            PreAuthorize ann = m.getAnnotation(PreAuthorize.class);
            assertNotNull(ann, "Missing @PreAuthorize on InterviewController." + methodName);
            assertEquals("hasAnyRole('HR', 'ADMIN')", ann.value());
        }
    }

    @Test
    void applicationService_BlocksIdorAndCandidateStageChange() {
        ApplicationRepository appRepo = mock(ApplicationRepository.class);
        RealtimeEventService realtime = mock(RealtimeEventService.class);
        CandidateProfileRepository profileRepo = mock(CandidateProfileRepository.class);
        CvFileRepository cvRepo = mock(CvFileRepository.class);
        NotificationService notif = mock(NotificationService.class);
        JobRepository jobRepo = mock(JobRepository.class);
        AiService ai = mock(AiService.class);
        ApplicationAiResultRepository aiResultRepo = mock(ApplicationAiResultRepository.class);

        ApplicationServiceImpl service = new ApplicationServiceImpl(
                appRepo, realtime, profileRepo, cvRepo, notif, jobRepo, ai, aiResultRepo, immediateTx());

        User candidateA = User.builder().id(10L).email("a@ex.com").role(Role.CANDIDATE).isActive(true).build();
        User candidateB = User.builder().id(20L).email("b@ex.com").role(Role.CANDIDATE).isActive(true).build();
        User hrOwner = User.builder().id(30L).email("hr1@ex.com").role(Role.HR).isActive(true).build();
        User otherHr = User.builder().id(40L).email("hr2@ex.com").role(Role.HR).isActive(true).build();

        CandidateProfile profileA = CandidateProfile.builder().id(100L).user(candidateA).build();
        CandidateProfile profileB = CandidateProfile.builder().id(200L).user(candidateB).build();
        CvFile cvOfB = CvFile.builder().id(500L).candidateProfile(profileB).fileName("b.pdf").filePath("cv/b.pdf").build();
        Job job = Job.builder().id(70L).title("Dev").status(JobStatus.OPEN).createdBy(hrOwner).build();
        Application appOfA = Application.builder()
                .id(90L).job(job).candidateProfile(profileA).cvFile(cvOfB).stage(ApplicationStage.APPLIED).build();

        when(profileRepo.findByUserId(10L)).thenReturn(Optional.of(profileA));
        when(jobRepo.findById(70L)).thenReturn(Optional.of(job));
        when(cvRepo.findById(500L)).thenReturn(Optional.of(cvOfB));
        when(appRepo.findById(90L)).thenReturn(Optional.of(appOfA));

        // Candidate A cannot apply with Candidate B's CV
        authenticateAs(candidateA);
        ApplyJobRequest applyReq = new ApplyJobRequest();
        applyReq.setJobId(70L);
        applyReq.setCvFileId(500L);
        assertThrows(ForbiddenException.class, () -> service.apply(applyReq));

        // Candidate A cannot change stage on own application
        ChangeStageRequest stageReq = new ChangeStageRequest();
        stageReq.setStage("HIRED");
        assertThrows(ForbiddenException.class, () -> service.changeStage(90L, stageReq));

        // Candidate B cannot read Candidate A's application
        authenticateAs(candidateB);
        assertThrows(ForbiddenException.class, () -> service.getApplicationById(90L));

        // Other HR cannot list applications of hrOwner's job or change stage
        authenticateAs(otherHr);
        assertThrows(ForbiddenException.class, () -> service.getApplicationsByJob(70L, null));
        assertThrows(ForbiddenException.class, () -> service.changeStage(90L, stageReq));
    }

    @Test
    void employerApplicationService_EnforcesJobOwnership() {
        ApplicationRepository appRepo = mock(ApplicationRepository.class);
        ApplicationAiResultRepository aiResultRepo = mock(ApplicationAiResultRepository.class);
        ApplicationNoteRepository noteRepo = mock(ApplicationNoteRepository.class);
        UserRepository userRepo = mock(UserRepository.class);
        JobRepository jobRepo = mock(JobRepository.class);
        ApplicationService coreApp = mock(ApplicationService.class);
        AiService ai = mock(AiService.class);
        OnboardingDocumentRepository docRepo = mock(OnboardingDocumentRepository.class);
        FileStorageService storage = mock(FileStorageService.class);

        EmployerApplicationServiceImpl service = new EmployerApplicationServiceImpl(
                appRepo, aiResultRepo, noteRepo, userRepo, jobRepo, coreApp, ai, docRepo, storage, immediateTx());

        User ownerHr = User.builder().id(1L).email("owner@hr.com").role(Role.HR).isActive(true).build();
        User intruderHr = User.builder().id(2L).email("other@hr.com").role(Role.HR).isActive(true).build();
        Company company = Company.builder().id(5L).createdBy(ownerHr).build();
        Job job = Job.builder().id(11L).createdBy(ownerHr).company(company).build();
        Application app = Application.builder().id(22L).job(job).build();

        when(jobRepo.findById(11L)).thenReturn(Optional.of(job));
        when(appRepo.findById(22L)).thenReturn(Optional.of(app));

        authenticateAs(intruderHr);
        assertThrows(ForbiddenException.class,
                () -> service.getApplicantsByJob(11L, 2L, null, null, PageRequest.of(0, 10)));
        assertThrows(ForbiddenException.class,
                () -> service.getApplicantDetail(11L, 22L, 2L));
        assertThrows(ForbiddenException.class,
                () -> service.downloadApplicantCv(11L, 22L, 2L));
    }

    @Test
    void interviewService_RestrictsManageAndGenerateQuestionsToJobOwningHrOrAdmin() {
        InterviewRoomRepository roomRepo = mock(InterviewRoomRepository.class);
        ApplicationRepository appRepo = mock(ApplicationRepository.class);
        CandidateProfileRepository profileRepo = mock(CandidateProfileRepository.class);
        EmailService emailService = mock(EmailService.class);
        AiService aiService = mock(AiService.class);

        InterviewServiceImpl service = new InterviewServiceImpl(
                roomRepo, appRepo, profileRepo, emailService, aiService, immediateTx());

        User candidate = User.builder().id(10L).email("cand@ex.com").role(Role.CANDIDATE).isActive(true).build();
        User ownerHr = User.builder().id(20L).email("hr1@ex.com").role(Role.HR).isActive(true).build();
        User otherHr = User.builder().id(30L).email("hr2@ex.com").role(Role.HR).isActive(true).build();
        CandidateProfile cp = CandidateProfile.builder().id(100L).user(candidate).build();
        Job job = Job.builder().id(50L).title("Backend").createdBy(ownerHr).build();
        Application app = Application.builder().id(60L).job(job).candidateProfile(cp).build();
        InterviewRoom room = InterviewRoom.builder().id(70L).application(app).createdBy(ownerHr).roomName("R1").build();

        when(appRepo.findById(60L)).thenReturn(Optional.of(app));
        when(roomRepo.findById(70L)).thenReturn(Optional.of(room));
        when(aiService.generateInterviewQuestions(app)).thenReturn("{\"questions\":[]}");

        CreateInterviewRequest createReq = new CreateInterviewRequest();
        createReq.setApplicationId(60L);
        createReq.setRoomName("Tech Round");

        // Candidate cannot create, edit, delete, or generate questions
        authenticateAs(candidate);
        assertThrows(ForbiddenException.class, () -> service.createInterview(createReq));
        assertThrows(ForbiddenException.class, () -> service.updateInterview(70L, new UpdateInterviewRequest()));
        assertThrows(ForbiddenException.class, () -> service.deleteInterview(70L));
        assertThrows(ForbiddenException.class, () -> service.generateQuestions(60L));

        // Non-owner HR cannot create, edit, delete, or generate questions
        authenticateAs(otherHr);
        assertThrows(ForbiddenException.class, () -> service.createInterview(createReq));
        assertThrows(ForbiddenException.class, () -> service.updateInterview(70L, new UpdateInterviewRequest()));
        assertThrows(ForbiddenException.class, () -> service.deleteInterview(70L));
        assertThrows(ForbiddenException.class, () -> service.generateQuestions(60L));

        // Owner HR can generate questions
        authenticateAs(ownerHr);
        assertEquals("{\"questions\":[]}", service.generateQuestions(60L));
    }

    @Test
    void onboardingService_GetParseStatusBlocksOtherUsers() {
        CandidateProfileRepository profileRepo = mock(CandidateProfileRepository.class);
        CvFileService cvFileService = mock(CvFileService.class);
        CvFileRepository cvFileRepo = mock(CvFileRepository.class);
        AiCvParsedRepository parsedRepo = mock(AiCvParsedRepository.class);
        UserRepository userRepo = mock(UserRepository.class);
        AiService aiService = mock(AiService.class);
        CandidateSkillRepository skillRepo = mock(CandidateSkillRepository.class);
        CandidateExperienceRepository expRepo = mock(CandidateExperienceRepository.class);
        CandidateEducationRepository eduRepo = mock(CandidateEducationRepository.class);

        OnboardingServiceImpl service = new OnboardingServiceImpl(
                profileRepo, cvFileService, cvFileRepo, parsedRepo, userRepo, aiService, skillRepo, expRepo, eduRepo, immediateTx());

        User owner = User.builder().id(1L).email("owner@ex.com").role(Role.CANDIDATE).isActive(true).build();
        User attacker = User.builder().id(2L).email("attacker@ex.com").role(Role.CANDIDATE).isActive(true).build();
        CandidateProfile ownerProfile = CandidateProfile.builder().id(10L).user(owner).build();
        CvFile cv = CvFile.builder().id(99L).candidateProfile(ownerProfile).build();
        AiCvParsed parsed = AiCvParsed.builder().id(5L).cvFile(cv).status(ParseStatus.COMPLETED).build();

        when(parsedRepo.findByCvFileId(99L)).thenReturn(Optional.of(parsed));

        authenticateAs(attacker);
        assertThrows(ForbiddenException.class, () -> service.getParseStatus(99L));
    }

    // ═══════════════════════════════════════════════════════════
    // 2. File Upload Magic Bytes, Allowlist & Secure Download Headers
    // ═══════════════════════════════════════════════════════════

    @Test
    void fileStorage_EnforcesMagicBytesAllowlistAndRejectsSpoofedOrTraversal() throws IOException {
        FileStorageService storage = new FileStorageService(
                tempDir.toString(),
                5_242_880L,
                List.of("image/jpeg", "image/png", "image/webp"),
                List.of("application/pdf", "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
        );
        storage.init();

        assertThrows(BadRequestException.class, () -> storage.getFilePath("../secret.txt"));
        assertThrows(BadRequestException.class, () -> storage.getFilePath("avatars/../../etc/passwd"));

        // Spoofed HTML pretending to be image/png MUST be rejected by magic bytes
        MockMultipartFile htmlAsPng = new MockMultipartFile(
                "file", "xss.html", "image/png", "<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8));
        assertThrows(BadRequestException.class, () -> storage.storeImage(htmlAsPng, "avatars"));

        // GIF not in jpg/png/webp allowlist MUST be rejected
        MockMultipartFile gifFile = new MockMultipartFile(
                "file", "anim.gif", "image/gif", "GIF89a......".getBytes(StandardCharsets.US_ASCII));
        assertThrows(BadRequestException.class, () -> storage.storeImage(gifFile, "avatars"));

        // Valid PNG/JPEG/WebP with malicious filename must force canonical allowlist extension
        String storedPng = storage.storeImage(
                new MockMultipartFile("file", "xss.html", "text/html", validPngBytes()), "avatars");
        assertTrue(storedPng.startsWith("avatars/") && storedPng.endsWith(".png"));

        String storedJpg = storage.storeImage(
                new MockMultipartFile("file", "photo.exe", "application/octet-stream", validJpegBytes()), "avatars");
        assertTrue(storedJpg.endsWith(".jpg"));

        String storedWebp = storage.storeImage(
                new MockMultipartFile("file", "pic.svg", "image/svg+xml", validWebpBytes()), "avatars");
        assertTrue(storedWebp.endsWith(".webp"));

        // Valid PDF & DOCX force .pdf / .docx; spoofed PDF or plain ZIP rejected
        String storedPdf = storage.storeDocument(
                new MockMultipartFile("file", "resume.php", "application/octet-stream", validPdfBytes()), "cv");
        assertTrue(storedPdf.startsWith("cv/") && storedPdf.endsWith(".pdf"));

        String storedDocx = storage.storeDocument(
                new MockMultipartFile("file", "resume.js", "application/octet-stream", validDocxBytes()), "cv");
        assertTrue(storedDocx.endsWith(".docx"));

        MockMultipartFile fakePdf = new MockMultipartFile(
                "file", "fake.pdf", "application/pdf", "not a real pdf".getBytes(StandardCharsets.UTF_8));
        assertThrows(BadRequestException.class, () -> storage.storeDocument(fakePdf, "cv"));
    }

    @Test
    void privateDownloadEndpoints_ReturnAttachmentAndNosniffHeaders() throws IOException {
        Path pdfFile = tempDir.resolve("sample.pdf");
        Files.write(pdfFile, validPdfBytes());
        Resource resource = new FileSystemResource(pdfFile);

        // Candidate CV download
        CvFileService cvFileService = mock(CvFileService.class);
        when(cvFileService.downloadCvFile(1L)).thenReturn(resource);
        CvFileController cvController = new CvFileController(cvFileService);
        ResponseEntity<Resource> cvResp = cvController.downloadCvFile(1L);
        assertTrue(cvResp.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION).startsWith("attachment"));
        assertEquals("nosniff", cvResp.getHeaders().getFirst("X-Content-Type-Options"));

        // Onboarding document download
        OnboardingDocumentService docService = mock(OnboardingDocumentService.class);
        when(docService.downloadDocument(2L, 10L)).thenReturn(resource);
        OnboardingDocumentController docController = new OnboardingDocumentController(docService);
        User cand = User.builder().id(10L).email("c@ex.com").role(Role.CANDIDATE).isActive(true).build();
        ResponseEntity<Resource> docResp = docController.downloadDocument(2L, new CustomUserDetails(cand));
        assertTrue(docResp.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION).startsWith("attachment"));
        assertEquals("nosniff", docResp.getHeaders().getFirst("X-Content-Type-Options"));

        // Employer applicant CV download
        EmployerApplicationService empService = mock(EmployerApplicationService.class);
        AiFilterService filterService = mock(AiFilterService.class);
        User hr = User.builder().id(20L).email("hr@ex.com").role(Role.HR).isActive(true).build();
        authenticateAs(hr);
        when(empService.downloadApplicantCv(5L, 6L, 20L)).thenReturn(resource);
        EmployerApplicationController empController = new EmployerApplicationController(empService, filterService);
        ResponseEntity<Resource> empResp = empController.downloadApplicantCv(5L, 6L);
        assertTrue(empResp.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION).startsWith("attachment"));
        assertEquals("nosniff", empResp.getHeaders().getFirst("X-Content-Type-Options"));
    }

    // ═══════════════════════════════════════════════════════════
    // 3. GitHub OAuth: State CSRF, One-time Exchange Code, No Local Auto-link
    // ═══════════════════════════════════════════════════════════

    @Test
    void oauthFlow_VerifiesStateCookieUsesOneTimeShortLivedCodeAndNeverExposesTokensInRedirect() {
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-01-01T00:00:00Z"));
        Clock mutableClock = new Clock() {
            @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return now.get(); }
        };

        OAuthFlowService flowService = new OAuthFlowService(mutableClock);
        AuthService authService = mock(AuthService.class);
        AuthController controller = new AuthController(authService, flowService);
        ReflectionTestUtils.setField(controller, "frontendUrl", "https://app.smarthire.vn");
        ReflectionTestUtils.setField(controller, "githubClientId", "gh-client-123");
        ReflectionTestUtils.setField(controller, "githubRedirectUri", "");

        // Step 1: /github sets HttpOnly SameSite=Lax cookie and redirects with matching state
        MockHttpServletRequest initReq = new MockHttpServletRequest("GET", "/api/v1/auth/github");
        initReq.setSecure(true);
        ResponseEntity<Void> initResp = controller.githubAuthorize(initReq);
        assertEquals(HttpStatus.FOUND, initResp.getStatusCode());
        String setCookie = initResp.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertNotNull(setCookie);
        assertTrue(setCookie.contains("oauth_state="));
        assertTrue(setCookie.contains("HttpOnly"));
        assertTrue(setCookie.contains("SameSite=Lax"));
        String location = initResp.getHeaders().getLocation().toString();
        String state = location.substring(location.indexOf("state=") + 6);

        // Step 2: Callback with wrong/missing state fails
        MockHttpServletResponse badResp = new MockHttpServletResponse();
        assertThrows(BadRequestException.class,
                () -> controller.githubCallback("gh-code", "wrong-state", state, initReq, badResp));
        assertThrows(BadRequestException.class,
                () -> controller.githubCallback("gh-code", state, null, initReq, badResp));

        // Step 3: Callback with valid state returns redirect with one-time code, NEVER tokens
        AuthResponse expectedTokens = AuthResponse.builder()
                .accessToken("secret-jwt-access")
                .refreshToken("secret-refresh-token")
                .role("CANDIDATE")
                .isOnboarded(true)
                .build();
        when(authService.githubLogin("gh-code")).thenReturn(expectedTokens);

        MockHttpServletResponse okHttpResp = new MockHttpServletResponse();
        ResponseEntity<Void> cbResp = controller.githubCallback("gh-code", state, state, initReq, okHttpResp);
        assertEquals(HttpStatus.FOUND, cbResp.getStatusCode());
        String redirectUri = cbResp.getHeaders().getLocation().toString();
        assertFalse(redirectUri.contains("access_token"), "Must never leak access_token in redirect query string");
        assertFalse(redirectUri.contains("refresh_token"), "Must never leak refresh_token in redirect query string");
        assertTrue(redirectUri.startsWith("https://app.smarthire.vn/oauth/github-success?code="));
        String exchangeCode = redirectUri.substring(redirectUri.indexOf("code=") + 5);

        // Step 4: POST /oauth/exchange succeeds once, then replay fails
        OAuthExchangeRequest exReq = new OAuthExchangeRequest();
        exReq.setCode(exchangeCode);
        ResponseEntity<ApiResponse<AuthResponse>> exchanged = controller.exchangeOAuthCode(exReq);
        assertEquals(HttpStatus.OK, exchanged.getStatusCode());
        assertEquals("secret-jwt-access", exchanged.getBody().getData().getAccessToken());
        assertThrows(BadRequestException.class, () -> controller.exchangeOAuthCode(exReq));

        // Step 5: Code expires after 60 seconds
        String expiringCode = flowService.issueExchangeCode(expectedTokens);
        now.set(now.get().plusSeconds(61));
        assertThrows(BadRequestException.class, () -> flowService.exchangeCode(expiringCode));
    }

    @Test
    void authService_RefusesAutoLinkingGitHubToExistingUnverifiedLocalAccount() {
        UserRepository userRepo = mock(UserRepository.class);
        RefreshTokenRepository refreshRepo = mock(RefreshTokenRepository.class);
        PasswordResetTokenRepository resetRepo = mock(PasswordResetTokenRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        JwtUtil jwtUtil = mock(JwtUtil.class);
        AuthenticationManager authManager = mock(AuthenticationManager.class);
        EmailService emailService = mock(EmailService.class);

        AuthServiceImpl authService = new AuthServiceImpl(
                userRepo, refreshRepo, resetRepo, encoder, jwtUtil, authManager, emailService);

        User localUser = User.builder()
                .id(7L)
                .email("victim@example.com")
                .passwordHash("bcrypt-hash")
                .authProvider(AuthProvider.LOCAL)
                .githubId(null)
                .role(Role.CANDIDATE)
                .isActive(true)
                .build();

        when(userRepo.findByGithubId("gh-999")).thenReturn(Optional.empty());
        when(userRepo.findByEmail("victim@example.com")).thenReturn(Optional.of(localUser));

        assertThrows(ConflictException.class,
                () -> authService.resolveOrCreateGitHubUser("gh-999", "victim@example.com", "Victim", null));
        verify(userRepo, never()).save(any());
    }

    // ═══════════════════════════════════════════════════════════
    // 4. CORS: Environment-configured origins, no hardcoded localhost
    // ═══════════════════════════════════════════════════════════

    @Test
    void securityConfig_CorsReadsConfiguredAllowedOriginsWithoutHardcodedLocalhost() {
        SecurityConfig config = new SecurityConfig(
                mock(JwtAuthenticationFilter.class),
                mock(CustomAuthenticationEntryPoint.class),
                mock(CustomAccessDeniedHandler.class)
        );
        ReflectionTestUtils.setField(config, "corsAllowedOrigins", "https://smarthire.vn, https://admin.smarthire.vn");
        ReflectionTestUtils.setField(config, "frontendUrl", "");

        CorsConfigurationSource source = config.corsConfigurationSource();
        CorsConfiguration cors = source.getCorsConfiguration(new MockHttpServletRequest("GET", "/api/v1/health"));
        assertNotNull(cors);
        assertEquals(List.of("https://smarthire.vn", "https://admin.smarthire.vn"), cors.getAllowedOrigins());
        assertFalse(cors.getAllowedOrigins().stream().anyMatch(o -> o.contains("localhost")));
    }

    // ═══════════════════════════════════════════════════════════
    // 5. WebSocketAuthInterceptor: Rejects missing/invalid JWT
    // ═══════════════════════════════════════════════════════════

    @Test
    void webSocketAuthInterceptor_RejectsMissingInvalidJwtAndUnauthenticatedSubscribe() {
        JwtUtil jwtUtil = mock(JwtUtil.class);
        CustomUserDetailsService uds = mock(CustomUserDetailsService.class);
        JobRepository jobRepo = mock(JobRepository.class);
        WebSocketAuthInterceptor interceptor = new WebSocketAuthInterceptor(jwtUtil, uds, jobRepo);
        MessageChannel channel = mock(MessageChannel.class);

        // Missing Authorization header
        StompHeaderAccessor missingAuth = StompHeaderAccessor.create(StompCommand.CONNECT);
        Message<byte[]> msg1 = MessageBuilder.createMessage(new byte[0], missingAuth.getMessageHeaders());
        assertThrows(MessageDeliveryException.class, () -> interceptor.preSend(msg1, channel));

        // Invalid JWT token
        when(jwtUtil.parseToken("bad.jwt.token")).thenThrow(new RuntimeException("Invalid signature"));
        StompHeaderAccessor badJwt = StompHeaderAccessor.create(StompCommand.CONNECT);
        badJwt.addNativeHeader("Authorization", "Bearer bad.jwt.token");
        Message<byte[]> msg2 = MessageBuilder.createMessage(new byte[0], badJwt.getMessageHeaders());
        assertThrows(MessageDeliveryException.class, () -> interceptor.preSend(msg2, channel));

        // Unauthenticated SUBSCRIBE frame
        StompHeaderAccessor unauthSub = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        unauthSub.setDestination("/topic/jobs/1/applications");
        Message<byte[]> msg3 = MessageBuilder.createMessage(new byte[0], unauthSub.getMessageHeaders());
        assertThrows(MessageDeliveryException.class, () -> interceptor.preSend(msg3, channel));
    }

    // ═══════════════════════════════════════════════════════════
    // 6. forgot-password: Uniform 200 response & Rate Limiting
    // ═══════════════════════════════════════════════════════════

    @Test
    void forgotPassword_ReturnsUniform200AndIsRateLimited() throws Exception {
        AuthService authService = mock(AuthService.class);
        AuthController controller = new AuthController(authService, new OAuthFlowService());

        ForgotPasswordRequest existing = new ForgotPasswordRequest();
        existing.setEmail("exists@example.com");
        ForgotPasswordRequest missing = new ForgotPasswordRequest();
        missing.setEmail("nobody@example.com");

        ResponseEntity<ApiResponse<Void>> r1 = controller.forgotPassword(existing);
        ResponseEntity<ApiResponse<Void>> r2 = controller.forgotPassword(missing);
        assertEquals(HttpStatus.OK, r1.getStatusCode());
        assertEquals(HttpStatus.OK, r2.getStatusCode());
        assertEquals(r1.getBody().getMessage(), r2.getBody().getMessage());

        AuthRateLimitInterceptor interceptor = new AuthRateLimitInterceptor();
        for (int i = 0; i < 10; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/forgot-password");
            req.setRemoteAddr("10.0.0.99");
            assertTrue(interceptor.preHandle(req, new MockHttpServletResponse(), new Object()));
        }
        MockHttpServletRequest blockedReq = new MockHttpServletRequest("POST", "/api/v1/auth/forgot-password");
        blockedReq.setRemoteAddr("10.0.0.99");
        MockHttpServletResponse blockedRes = new MockHttpServletResponse();
        assertFalse(interceptor.preHandle(blockedReq, blockedRes, new Object()));
        assertEquals(429, blockedRes.getStatus());
        assertTrue(blockedRes.getContentAsString().contains("TOO_MANY_REQUESTS"));
    }

    @Test
    void authService_ForgotPasswordDoesNotLeakMissingUser_AndRefreshRejectsDisabledUser() {
        UserRepository userRepo = mock(UserRepository.class);
        RefreshTokenRepository refreshRepo = mock(RefreshTokenRepository.class);
        PasswordResetTokenRepository resetRepo = mock(PasswordResetTokenRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        JwtUtil jwtUtil = mock(JwtUtil.class);
        AuthenticationManager authManager = mock(AuthenticationManager.class);
        EmailService emailService = mock(EmailService.class);

        AuthServiceImpl authService = new AuthServiceImpl(
                userRepo, refreshRepo, resetRepo, encoder, jwtUtil, authManager, emailService);

        when(userRepo.findByEmail("unknown@example.com")).thenReturn(Optional.empty());
        ForgotPasswordRequest forgotReq = new ForgotPasswordRequest();
        forgotReq.setEmail("unknown@example.com");
        assertDoesNotThrow(() -> authService.forgotPassword(forgotReq));
        verifyNoInteractions(emailService);

        User disabledUser = User.builder()
                .id(42L)
                .email("banned@example.com")
                .role(Role.CANDIDATE)
                .isActive(false)
                .build();
        RefreshToken token = RefreshToken.builder()
                .user(disabledUser)
                .token("tok-1")
                .expiresAt(LocalDateTime.now().plusDays(1))
                .isRevoked(false)
                .build();
        when(refreshRepo.findByTokenAndIsRevokedFalse("tok-1")).thenReturn(Optional.of(token));

        RefreshTokenRequest refreshReq = new RefreshTokenRequest();
        refreshReq.setRefreshToken("tok-1");
        assertThrows(ForbiddenException.class, () -> authService.refreshToken(refreshReq));
    }

    // ═══════════════════════════════════════════════════════════
    // 7. CSV Formula Injection & Email HTML Escaping
    // ═══════════════════════════════════════════════════════════

    @Test
    void reportExport_NeutralizesAllCsvFormulaInjectionPrefixes() {
        ApplicationRepository appRepo = mock(ApplicationRepository.class);
        JobRepository jobRepo = mock(JobRepository.class);
        Job job1 = Job.builder()
                .id(1L).title("=CMD|' /C calc'!A0").location("+1234")
                .status(JobStatus.OPEN).jobType(JobType.FULL_TIME).jobLevel(JobLevel.MID)
                .salaryCurrency("-VND").build();
        Job job2 = Job.builder()
                .id(2L).title("@SUM(A1:A2)").location("\tHYPERLINK")
                .status(JobStatus.OPEN).jobType(JobType.FULL_TIME).jobLevel(JobLevel.MID)
                .salaryCurrency("\r=1+1").build();
        when(jobRepo.findAllWithCompany()).thenReturn(List.of(job1, job2));

        ReportExportServiceImpl service = new ReportExportServiceImpl(appRepo, jobRepo);
        String csv = new String(service.exportJobsCsv(), StandardCharsets.UTF_8);

        assertTrue(csv.contains("'=CMD|' /C calc'!A0"));
        assertTrue(csv.contains("'+1234"));
        assertTrue(csv.contains("'-VND"));
        assertTrue(csv.contains("'@SUM(A1:A2)"));
        assertTrue(csv.contains("'\tHYPERLINK"));
        assertTrue(csv.contains("\"'\r=1+1\""));
    }

    @Test
    void emailTemplates_EscapesHtmlInUserName() {
        String html = EmailTemplates.buildResetPasswordEmail(
                "<script>alert(1)</script>",
                "https://example.com/reset?token=abc"
        );
        assertFalse(html.contains("<script>"));
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"));
    }

    // ═══════════════════════════════════════════════════════════
    // 8. Swagger Disabled in Prod Profile
    // ═══════════════════════════════════════════════════════════

    @Test
    void swagger_DisabledInProductionProfile() throws IOException {
        Profile profile = SwaggerConfig.class.getAnnotation(Profile.class);
        assertNotNull(profile);
        assertTrue(Arrays.asList(profile.value()).contains("!prod"));

        Properties prodProps = new Properties();
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("application-prod.properties")) {
            assertNotNull(is, "application-prod.properties must exist");
            prodProps.load(is);
        }
        assertEquals("false", prodProps.getProperty("springdoc.api-docs.enabled"));
        assertEquals("false", prodProps.getProperty("springdoc.swagger-ui.enabled"));
        assertFalse(prodProps.getProperty("app.cors.allowed-origins", "").contains("localhost"));
    }

    // ═══════════════════════════════════════════════════════════
    // 9. DatabaseSeeder: Gated by APP_SEED_ENABLED & No Hardcoded Password
    // ═══════════════════════════════════════════════════════════

    @Test
    void databaseSeeder_RespectsFlagAndAvoidsHardcodedPassword() throws Exception {
        ConditionalOnProperty cond = DatabaseSeeder.class.getAnnotation(ConditionalOnProperty.class);
        assertNotNull(cond);
        assertEquals("app.seed.enabled", cond.name()[0]);
        assertEquals("true", cond.havingValue());

        UserRepository userRepo = mock(UserRepository.class);
        CompanyRepository companyRepo = mock(CompanyRepository.class);
        JobRepository jobRepo = mock(JobRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);

        DatabaseSeeder disabledSeeder = new DatabaseSeeder(userRepo, companyRepo, jobRepo, encoder);
        ReflectionTestUtils.setField(disabledSeeder, "seedEnabled", false);
        disabledSeeder.run();
        verifyNoInteractions(userRepo, companyRepo, jobRepo, encoder);

        // When enabled without APP_SEED_PASSWORD, generates a random password (never "Password123!")
        DatabaseSeeder randomPassSeeder = new DatabaseSeeder(userRepo, companyRepo, jobRepo, encoder);
        ReflectionTestUtils.setField(randomPassSeeder, "seedEnabled", true);
        ReflectionTestUtils.setField(randomPassSeeder, "configuredSeedPassword", "");
        when(userRepo.findByEmail("hr@vng.com.vn")).thenReturn(Optional.empty());
        when(encoder.encode(anyString())).thenReturn("hashed");

        randomPassSeeder.run();
        ArgumentCaptor<String> passCaptor = ArgumentCaptor.forClass(String.class);
        verify(encoder).encode(passCaptor.capture());
        String usedPassword = passCaptor.getValue();
        assertNotNull(usedPassword);
        assertTrue(usedPassword.length() >= 16);
        assertNotEquals("Password123!", usedPassword);
    }
}
