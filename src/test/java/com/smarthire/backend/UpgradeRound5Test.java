package com.smarthire.backend;

import com.smarthire.backend.core.security.CustomUserDetails;
import com.smarthire.backend.core.security.CustomUserDetailsService;
import com.smarthire.backend.core.security.JwtUtil;
import com.smarthire.backend.core.security.WebSocketAuthInterceptor;
import com.smarthire.backend.features.application.dto.ApplyJobRequest;
import com.smarthire.backend.features.application.entity.Application;
import com.smarthire.backend.features.application.entity.ApplicationAiResult;
import com.smarthire.backend.features.application.repository.ApplicationAiResultRepository;
import com.smarthire.backend.features.application.repository.ApplicationRepository;
import com.smarthire.backend.features.application.service.AiFilterServiceImpl;
import com.smarthire.backend.features.application.service.ApplicationServiceImpl;
import com.smarthire.backend.features.application.service.CvJdMatchServiceImpl;
import com.smarthire.backend.features.application.service.EmployerApplicationServiceImpl;
import com.smarthire.backend.features.auth.entity.User;
import com.smarthire.backend.features.auth.repository.UserRepository;
import com.smarthire.backend.features.candidate.entity.AiCvReview;
import com.smarthire.backend.features.candidate.entity.CandidateEducation;
import com.smarthire.backend.features.candidate.entity.CandidateExperience;
import com.smarthire.backend.features.candidate.entity.CandidateProfile;
import com.smarthire.backend.features.candidate.entity.CandidateSkill;
import com.smarthire.backend.features.candidate.entity.CvFile;
import com.smarthire.backend.features.candidate.repository.AiCvParsedRepository;
import com.smarthire.backend.features.candidate.repository.AiCvReviewRepository;
import com.smarthire.backend.features.candidate.repository.CandidateEducationRepository;
import com.smarthire.backend.features.candidate.repository.CandidateExperienceRepository;
import com.smarthire.backend.features.candidate.repository.CandidateProfileRepository;
import com.smarthire.backend.features.candidate.repository.CandidateSkillRepository;
import com.smarthire.backend.features.candidate.repository.CvFileRepository;
import com.smarthire.backend.features.candidate.service.CvFileService;
import com.smarthire.backend.features.candidate.service.CvReviewServiceImpl;
import com.smarthire.backend.features.company.entity.Company;
import com.smarthire.backend.features.company.repository.CompanyRepository;
import com.smarthire.backend.features.dashboard.dto.AdminDashboardResponse;
import com.smarthire.backend.features.dashboard.dto.CandidateDashboardResponse;
import com.smarthire.backend.features.dashboard.service.AdminDashboardServiceImpl;
import com.smarthire.backend.features.dashboard.service.CandidateDashboardServiceImpl;
import com.smarthire.backend.features.interview.controller.InterviewController;
import com.smarthire.backend.features.interview.repository.InterviewRoomRepository;
import com.smarthire.backend.features.interview.service.InterviewService;
import com.smarthire.backend.features.interview.service.InterviewServiceImpl;
import com.smarthire.backend.features.job.controller.PublicJobController;
import com.smarthire.backend.features.job.dto.JobResponse;
import com.smarthire.backend.features.job.entity.Job;
import com.smarthire.backend.features.job.repository.JobRepository;
import com.smarthire.backend.features.job.service.JobService;
import com.smarthire.backend.features.notification.service.NotificationService;
import com.smarthire.backend.features.notification.service.RealtimeEventService;
import com.smarthire.backend.features.onboarding.dto.OnboardingCompleteRequest;
import com.smarthire.backend.features.onboarding.dto.VerifiedCvData;
import com.smarthire.backend.features.onboarding.service.OnboardingDocumentServiceImpl;
import com.smarthire.backend.features.onboarding.service.OnboardingServiceImpl;
import com.smarthire.backend.infrastructure.ai.client.CvTextExtractor;
import com.smarthire.backend.infrastructure.ai.service.AiService;
import com.smarthire.backend.shared.dto.ApiResponse;
import com.smarthire.backend.shared.enums.ApplicationStage;
import com.smarthire.backend.shared.enums.InterviewStatus;
import com.smarthire.backend.shared.enums.JobLevel;
import com.smarthire.backend.shared.enums.JobStatus;
import com.smarthire.backend.shared.enums.JobType;
import com.smarthire.backend.shared.enums.Role;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

import java.io.OutputStream;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.Principal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class UpgradeRound5Test {

    @TempDir
    Path tempDir;

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void authenticateAs(User user) {
        CustomUserDetails details = new CustomUserDetails(user);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(details, null, details.getAuthorities())
        );
    }

    private Principal stompPrincipal(User user) {
        CustomUserDetails details = new CustomUserDetails(user);
        return new UsernamePasswordAuthenticationToken(details, null, details.getAuthorities()) {
            @Override
            public String getName() {
                return user.getId().toString();
            }
        };
    }

    private Message<byte[]> subscribeFrame(Principal principal, String destination) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setUser(principal);
        accessor.setDestination(destination);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    private TransactionTemplate trackingTx(AtomicBoolean inTransaction, AtomicInteger txCount) {
        return new TransactionTemplate() {
            @Override
            public <T> T execute(TransactionCallback<T> action) {
                txCount.incrementAndGet();
                inTransaction.set(true);
                try {
                    return action.doInTransaction(mock(TransactionStatus.class));
                } finally {
                    inTransaction.set(false);
                }
            }
        };
    }

    // ═══════════════════════════════════════════════════════════
    // 1. WebSocket STOMP SUBSCRIBE Authorization
    // ═══════════════════════════════════════════════════════════

    @Test
    void webSocketSubscribe_EnforcesUserAndJobTopicOwnership() {
        JwtUtil jwtUtil = mock(JwtUtil.class);
        CustomUserDetailsService uds = mock(CustomUserDetailsService.class);
        JobRepository jobRepo = mock(JobRepository.class);
        WebSocketAuthInterceptor interceptor = new WebSocketAuthInterceptor(jwtUtil, uds, jobRepo);
        MessageChannel channel = mock(MessageChannel.class);

        User candidate = User.builder().id(10L).email("c@ex.com").role(Role.CANDIDATE).isActive(true).build();
        User ownerHr = User.builder().id(20L).email("hr1@ex.com").role(Role.HR).isActive(true).build();
        User otherHr = User.builder().id(30L).email("hr2@ex.com").role(Role.HR).isActive(true).build();
        User admin = User.builder().id(99L).email("admin@ex.com").role(Role.ADMIN).isActive(true).build();

        when(jobRepo.isOwnedByUser(55L, 20L)).thenReturn(true);
        when(jobRepo.isOwnedByUser(55L, 30L)).thenReturn(false);

        // Self notification queues allowed
        assertNotNull(interceptor.preSend(subscribeFrame(stompPrincipal(candidate), "/user/queue/notifications"), channel));
        assertNotNull(interceptor.preSend(subscribeFrame(stompPrincipal(candidate), "/user/10/queue/notifications"), channel));

        // Subscribing to another user's queue is blocked
        assertThrows(MessageDeliveryException.class, () ->
                interceptor.preSend(subscribeFrame(stompPrincipal(candidate), "/user/20/queue/notifications"), channel));

        // Job topic: owning HR and ADMIN allowed; candidate and non-owning HR blocked
        assertNotNull(interceptor.preSend(subscribeFrame(stompPrincipal(ownerHr), "/topic/jobs/55/applications"), channel));
        assertNotNull(interceptor.preSend(subscribeFrame(stompPrincipal(admin), "/topic/jobs/55/applications"), channel));
        assertThrows(MessageDeliveryException.class, () ->
                interceptor.preSend(subscribeFrame(stompPrincipal(otherHr), "/topic/jobs/55/applications"), channel));
        assertThrows(MessageDeliveryException.class, () ->
                interceptor.preSend(subscribeFrame(stompPrincipal(candidate), "/topic/jobs/55/applications"), channel));

        // Overflowing numeric ID or unknown destinations blocked with MessageDeliveryException
        assertThrows(MessageDeliveryException.class, () ->
                interceptor.preSend(subscribeFrame(stompPrincipal(ownerHr), "/topic/jobs/99999999999999999999999/applications"), channel));
        assertThrows(MessageDeliveryException.class, () ->
                interceptor.preSend(subscribeFrame(stompPrincipal(admin), "/topic/secret"), channel));
        assertThrows(MessageDeliveryException.class, () ->
                interceptor.preSend(subscribeFrame(stompPrincipal(admin), "/queue/notifications"), channel));
    }

    // ═══════════════════════════════════════════════════════════
    // 2. AI Calls Execute Outside DB Transactions
    // ═══════════════════════════════════════════════════════════

    @Test
    void aiCallingMethods_AreNotAnnotatedWithTransactional() throws NoSuchMethodException {
        List<Method> methods = List.of(
                ApplicationServiceImpl.class.getMethod("apply", ApplyJobRequest.class),
                CvJdMatchServiceImpl.class.getMethod("triggerMatch", Long.class, boolean.class),
                EmployerApplicationServiceImpl.class.getMethod("getApplicantDetail", Long.class, Long.class, Long.class),
                EmployerApplicationServiceImpl.class.getMethod("reAnalyzeApplicant", Long.class, Long.class, Long.class),
                CvReviewServiceImpl.class.getMethod("reviewCv", Long.class),
                CvReviewServiceImpl.class.getMethod("optimizeCv", Long.class),
                InterviewServiceImpl.class.getMethod("generateQuestions", Long.class),
                OnboardingServiceImpl.class.getMethod("getParseStatus", Long.class),
                OnboardingDocumentServiceImpl.class.getMethod("uploadDocument", Long.class, Long.class,
                        org.springframework.web.multipart.MultipartFile.class,
                        com.smarthire.backend.features.onboarding.enums.DocumentType.class),
                AiFilterServiceImpl.class.getMethod("runFilter", Long.class, Long.class,
                        com.smarthire.backend.features.application.dto.employer.RunFilterRequest.class)
        );
        for (Method m : methods) {
            assertNull(m.getAnnotation(Transactional.class),
                    m.getDeclaringClass().getSimpleName() + "." + m.getName() + " must not hold a long @Transactional around AI calls");
        }
    }

    @Test
    void cvReviewAndApply_InvokeAiServiceOutsideTransactionBoundary() {
        AtomicBoolean inTx = new AtomicBoolean(false);
        AtomicInteger txCount = new AtomicInteger(0);
        TransactionTemplate tx = trackingTx(inTx, txCount);

        User candidate = User.builder().id(10L).email("c@ex.com").role(Role.CANDIDATE).isActive(true).build();
        CandidateProfile profile = CandidateProfile.builder().id(100L).user(candidate).build();
        CvFile cv = CvFile.builder().id(50L).candidateProfile(profile).fileName("cv.pdf").filePath("cv/cv.pdf").build();
        authenticateAs(candidate);

        // CvReviewServiceImpl.reviewCv: TX1 read -> AI outside TX -> TX2 write
        AiService aiService = mock(AiService.class);
        AiCvReviewRepository reviewRepo = mock(AiCvReviewRepository.class);
        CvFileRepository cvRepo = mock(CvFileRepository.class);
        when(cvRepo.findById(50L)).thenReturn(Optional.of(cv));
        when(aiService.reviewCvFile(50L)).thenAnswer(inv -> {
            assertFalse(inTx.get(), "AI reviewCvFile must run outside any active DB transaction");
            return AiCvReview.builder().cvFile(cv).overallScore(85).build();
        });
        when(reviewRepo.save(any())).thenAnswer(inv -> {
            assertTrue(inTx.get(), "Saving AI review must run inside a short write transaction");
            AiCvReview r = inv.getArgument(0);
            r.setId(1L);
            return r;
        });

        CvReviewServiceImpl reviewService = new CvReviewServiceImpl(aiService, reviewRepo, cvRepo, tx);
        AiCvReview saved = reviewService.reviewCv(50L);
        assertEquals(1L, saved.getId());
        assertEquals(2, txCount.get(), "Expected 2 short transactions (read + write)");
        assertFalse(inTx.get());

        // ApplicationServiceImpl.apply: TX1 persist app -> AI outside TX -> TX2 persist AI result
        txCount.set(0);
        ApplicationRepository appRepo = mock(ApplicationRepository.class);
        CandidateProfileRepository profileRepo = mock(CandidateProfileRepository.class);
        JobRepository jobRepo = mock(JobRepository.class);
        ApplicationAiResultRepository aiResultRepo = mock(ApplicationAiResultRepository.class);
        Job job = Job.builder().id(77L).title("Backend Engineer").status(JobStatus.OPEN).build();

        when(profileRepo.findByUserId(10L)).thenReturn(Optional.of(profile));
        when(jobRepo.findById(77L)).thenReturn(Optional.of(job));
        when(appRepo.existsByJobIdAndCandidateProfileId(77L, 100L)).thenReturn(false);
        when(appRepo.save(any(Application.class))).thenAnswer(inv -> {
            assertTrue(inTx.get());
            Application a = inv.getArgument(0);
            a.setId(300L);
            return a;
        });
        when(appRepo.findById(300L)).thenReturn(Optional.of(
                Application.builder().id(300L).job(job).candidateProfile(profile).cvFile(cv).stage(ApplicationStage.APPLIED).build()));
        when(aiService.matchCvWithJob(any(Application.class))).thenAnswer(inv -> {
            assertFalse(inTx.get(), "AI matchCvWithJob must run outside any active DB transaction");
            return ApplicationAiResult.builder().matchScore(88).build();
        });
        when(aiResultRepo.save(any())).thenAnswer(inv -> {
            assertTrue(inTx.get());
            return inv.getArgument(0);
        });

        ApplicationServiceImpl appService = new ApplicationServiceImpl(
                appRepo, mock(RealtimeEventService.class), profileRepo, cvRepo,
                mock(NotificationService.class), jobRepo, aiService, aiResultRepo, tx);

        ApplyJobRequest req = new ApplyJobRequest();
        req.setJobId(77L);
        req.setCvFileId(50L);
        var resp = appService.apply(req);
        assertEquals(300L, resp.getId());
        assertEquals(2, txCount.get());
        assertFalse(inTx.get());
    }

    // ═══════════════════════════════════════════════════════════
    // 3. Idempotent POST /api/v1/onboarding/complete
    // ═══════════════════════════════════════════════════════════

    @Test
    void completeOnboarding_IsIdempotentAcrossRepeatedCalls() {
        User user = User.builder().id(1L).email("u@ex.com").fullName("Old Name").role(Role.CANDIDATE).isActive(true).build();
        CandidateProfile profile = CandidateProfile.builder().id(10L).user(user).build();
        authenticateAs(user);

        CandidateProfileRepository profileRepo = mock(CandidateProfileRepository.class);
        UserRepository userRepo = mock(UserRepository.class);
        CandidateSkillRepository skillRepo = mock(CandidateSkillRepository.class);
        CandidateExperienceRepository expRepo = mock(CandidateExperienceRepository.class);
        CandidateEducationRepository eduRepo = mock(CandidateEducationRepository.class);

        List<CandidateSkill> storedSkills = new ArrayList<>();
        List<CandidateExperience> storedExps = new ArrayList<>();
        List<CandidateEducation> storedEdus = new ArrayList<>();

        when(profileRepo.findByUserId(1L)).thenReturn(Optional.of(profile));
        when(skillRepo.findByCandidateProfileId(10L)).thenAnswer(i -> List.copyOf(storedSkills));
        when(skillRepo.save(any(CandidateSkill.class))).thenAnswer(i -> {
            CandidateSkill s = i.getArgument(0);
            storedSkills.add(s);
            return s;
        });
        when(expRepo.findByCandidateProfileIdOrderByStartDateDesc(10L)).thenAnswer(i -> List.copyOf(storedExps));
        when(expRepo.save(any(CandidateExperience.class))).thenAnswer(i -> {
            CandidateExperience e = i.getArgument(0);
            storedExps.add(e);
            return e;
        });
        when(eduRepo.findByCandidateProfileIdOrderByStartDateDesc(10L)).thenAnswer(i -> List.copyOf(storedEdus));
        when(eduRepo.save(any(CandidateEducation.class))).thenAnswer(i -> {
            CandidateEducation e = i.getArgument(0);
            storedEdus.add(e);
            return e;
        });

        OnboardingServiceImpl service = new OnboardingServiceImpl(
                profileRepo, mock(CvFileService.class), mock(CvFileRepository.class),
                mock(AiCvParsedRepository.class), userRepo, mock(AiService.class),
                skillRepo, expRepo, eduRepo, new TransactionTemplate());

        VerifiedCvData cvData = VerifiedCvData.builder()
                .firstName("Nguyen")
                .lastName("An")
                .skills(List.of("Java", "java ", "Spring Boot"))
                .experience(List.of(
                        VerifiedCvData.ExperienceData.builder()
                                .company("VNG").title("Engineer").startDate("2023-01").endDate("2025-01").build()))
                .education(List.of(
                        VerifiedCvData.EducationData.builder()
                                .school("HCMUT").degree("BS").major("CS").startDate("2019").endDate("2023").build()))
                .build();

        OnboardingCompleteRequest req = OnboardingCompleteRequest.builder()
                .roleId("Backend Developer")
                .experienceLevel("MID")
                .verifiedCvData(cvData)
                .build();

        service.completeOnboarding(req);
        service.completeOnboarding(req); // Second call must not duplicate rows

        assertTrue(user.getIsOnboarded());
        assertEquals(2, storedSkills.size(), "Duplicate skills (including case/whitespace) must not be inserted");
        assertEquals(1, storedExps.size(), "Duplicate experiences must not be inserted");
        assertEquals(1, storedEdus.size(), "Duplicate educations must not be inserted");
    }

    // ═══════════════════════════════════════════════════════════
    // 4. Performance: DB Aggregation & Public Job Pagination
    // ═══════════════════════════════════════════════════════════

    @Test
    void dashboards_UseDatabaseAggregationAndExistsQueries() {
        UserRepository userRepo = mock(UserRepository.class);
        CompanyRepository companyRepo = mock(CompanyRepository.class);
        JobRepository jobRepo = mock(JobRepository.class);
        ApplicationRepository appRepo = mock(ApplicationRepository.class);

        when(appRepo.countGroupByStage()).thenReturn(List.of(
                new Object[]{ApplicationStage.APPLIED, 6L},
                new Object[]{ApplicationStage.HIRED, 2L},
                new Object[]{ApplicationStage.REJECTED, 2L}
        ));

        AdminDashboardServiceImpl adminService = new AdminDashboardServiceImpl(userRepo, jobRepo, companyRepo, appRepo);
        AdminDashboardResponse adminResp = adminService.getAdminOverview();

        verify(appRepo, never()).findAll();
        verify(appRepo).countGroupByStage();
        assertEquals(10L, adminResp.getTotalApplications());
        assertEquals(20.0, adminResp.getHireRate());
        assertEquals(20.0, adminResp.getRejectRate());

        // Candidate dashboard uses DB count for upcoming interviews & existsBy for completeness
        User cand = User.builder().id(5L).email("c@ex.com").phone("0909").role(Role.CANDIDATE).isActive(true).build();
        authenticateAs(cand);
        CandidateProfile cp = CandidateProfile.builder().id(50L).user(cand).build();
        Job job = Job.builder().id(1L).title("Dev").company(Company.builder().id(2L).name("Acme").build()).build();
        Application app = Application.builder().id(9L).job(job).candidateProfile(cp)
                .stage(ApplicationStage.INTERVIEW).appliedAt(LocalDateTime.now()).build();

        CandidateProfileRepository cpRepo = mock(CandidateProfileRepository.class);
        CandidateEducationRepository eduRepo = mock(CandidateEducationRepository.class);
        CandidateExperienceRepository expRepo = mock(CandidateExperienceRepository.class);
        CandidateSkillRepository skillRepo = mock(CandidateSkillRepository.class);
        CvFileRepository cvRepo = mock(CvFileRepository.class);
        InterviewRoomRepository roomRepo = mock(InterviewRoomRepository.class);

        when(cpRepo.findByUserId(5L)).thenReturn(Optional.of(cp));
        when(appRepo.findByCandidateProfileIdOrderByAppliedAtDesc(50L)).thenReturn(List.of(app));
        when(roomRepo.countByApplicationIdInAndStatusAndScheduledAtAfter(eq(List.of(9L)), eq(InterviewStatus.SCHEDULED), any()))
                .thenReturn(2L);
        when(eduRepo.existsByCandidateProfileId(50L)).thenReturn(true);
        when(expRepo.existsByCandidateProfileId(50L)).thenReturn(true);
        when(skillRepo.existsByCandidateProfileId(50L)).thenReturn(true);
        when(cvRepo.countByCandidateProfileId(50L)).thenReturn(1L);

        CandidateDashboardServiceImpl candService = new CandidateDashboardServiceImpl(
                appRepo, cpRepo, eduRepo, expRepo, skillRepo, cvRepo, roomRepo);
        CandidateDashboardResponse candResp = candService.getCandidateOverview();

        verify(roomRepo, never()).findByStatusOrderByScheduledAtAsc(any());
        assertEquals(2L, candResp.getUpcomingInterviews());
        assertEquals(100, candResp.getProfileCompleteness());
    }

    @Test
    @SuppressWarnings("unchecked")
    void publicJobController_CapsPaginationAndReturnsTotalHeaders() {
        JobRepository jobRepo = mock(JobRepository.class);
        JobService jobService = mock(JobService.class);
        PublicJobController controller = new PublicJobController(jobRepo, jobService);

        User hr = User.builder().id(1L).build();
        Company company = Company.builder().id(2L).name("SmartCorp").build();
        Job job = Job.builder()
                .id(10L).title("Java Dev").company(company).createdBy(hr)
                .jobType(JobType.FULL_TIME).jobLevel(JobLevel.MID).status(JobStatus.OPEN).build();

        when(jobRepo.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(job), org.springframework.data.domain.PageRequest.of(0, 100), 250));

        ResponseEntity<ApiResponse<List<JobResponse>>> resp =
                controller.searchJobs("java", null, null, null, null, null, -5, 999);

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(jobRepo).findAll(any(Specification.class), pageableCaptor.capture());
        assertEquals(0, pageableCaptor.getValue().getPageNumber());
        assertEquals(100, pageableCaptor.getValue().getPageSize());

        assertEquals("250", resp.getHeaders().getFirst("X-Total-Count"));
        assertEquals("3", resp.getHeaders().getFirst("X-Total-Pages"));
        assertEquals("0", resp.getHeaders().getFirst("X-Page"));
        assertEquals("100", resp.getHeaders().getFirst("X-Page-Size"));
        assertEquals(1, resp.getBody().getData().size());
    }

    // ═══════════════════════════════════════════════════════════
    // 5. Upgraded Libraries Smoke Test (PDFBox 3.0.8, POI 6.0.0, Jackson 3)
    // ═══════════════════════════════════════════════════════════

    @Test
    void upgradedLibraries_PdfBoxPoiAndJackson3WorkOnJava17() throws Exception {
        CvTextExtractor extractor = new CvTextExtractor();

        // Real PDF generated & parsed by PDFBox 3.0.8
        Path pdfPath = tempDir.resolve("sample.pdf");
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                cs.newLineAtOffset(50, 700);
                cs.showText("SmartHire PDFBox 3.0.8 Test");
                cs.endText();
            }
            doc.save(pdfPath.toFile());
        }
        String pdfText = extractor.extractText(pdfPath, "application/pdf");
        assertTrue(pdfText.contains("SmartHire PDFBox 3.0.8 Test"));

        // Real DOCX generated & parsed by Apache POI 6.0.0
        Path docxPath = tempDir.resolve("sample.docx");
        try (XWPFDocument doc = new XWPFDocument(); OutputStream os = Files.newOutputStream(docxPath)) {
            doc.createParagraph().createRun().setText("SmartHire POI 6.0.0 Test");
            doc.write(os);
        }
        String docxText = extractor.extractText(docxPath,
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
        assertTrue(docxText.contains("SmartHire POI 6.0.0 Test"));

        // InterviewController parses AI JSON with Jackson 3 (tools.jackson.databind.JsonNode)
        AiService aiService = mock(AiService.class);
        when(aiService.evaluateVirtualInterviewAnswer("Java Dev", "What is JVM?", "Java Virtual Machine"))
                .thenReturn("{\"score\":90,\"feedback\":\"Good\"}");
        InterviewController controller = new InterviewController(mock(InterviewService.class), aiService);
        ResponseEntity<ApiResponse<Object>> resp = controller.evaluateAnswer(
                Map.of("jobTitle", "Java Dev", "question", "What is JVM?", "answer", "Java Virtual Machine"));
        assertInstanceOf(JsonNode.class, resp.getBody().getData());
        assertEquals(90, ((JsonNode) resp.getBody().getData()).get("score").asInt());
    }
}
