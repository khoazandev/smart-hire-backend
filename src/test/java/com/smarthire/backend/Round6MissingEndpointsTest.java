package com.smarthire.backend;

import com.smarthire.backend.core.security.JwtUtil;
import com.smarthire.backend.features.application.entity.Application;
import com.smarthire.backend.features.application.repository.ApplicationRepository;
import com.smarthire.backend.features.auth.controller.AdminUserController;
import com.smarthire.backend.features.auth.entity.PasswordResetToken;
import com.smarthire.backend.features.auth.entity.RefreshToken;
import com.smarthire.backend.features.auth.entity.User;
import com.smarthire.backend.features.auth.repository.PasswordResetTokenRepository;
import com.smarthire.backend.features.auth.repository.RefreshTokenRepository;
import com.smarthire.backend.features.auth.repository.UserRepository;
import com.smarthire.backend.features.candidate.entity.CandidateProfile;
import com.smarthire.backend.features.candidate.entity.CvFile;
import com.smarthire.backend.features.candidate.repository.CandidateProfileRepository;
import com.smarthire.backend.features.candidate.repository.CvFileRepository;
import com.smarthire.backend.features.company.entity.Company;
import com.smarthire.backend.features.company.repository.CompanyRepository;
import com.smarthire.backend.features.job.entity.Job;
import com.smarthire.backend.features.job.repository.JobRepository;
import com.smarthire.backend.features.notification.entity.Notification;
import com.smarthire.backend.features.notification.repository.NotificationRepository;
import com.smarthire.backend.shared.enums.ApplicationStage;
import com.smarthire.backend.shared.enums.CvFileType;
import com.smarthire.backend.shared.enums.JobStatus;
import com.smarthire.backend.shared.enums.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
class Round6MissingEndpointsTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private PasswordResetTokenRepository passwordResetTokenRepository;

    @Autowired
    private CompanyRepository companyRepository;

    @Autowired
    private JobRepository jobRepository;

    @Autowired
    private CandidateProfileRepository candidateProfileRepository;

    @Autowired
    private CvFileRepository cvFileRepository;

    @Autowired
    private ApplicationRepository applicationRepository;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtUtil jwtUtil;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();
    }

    private User createUser(String prefix, Role role, boolean active) {
        String uid = UUID.randomUUID().toString().substring(0, 8);
        return userRepository.save(User.builder()
                .email(prefix + "-" + uid + "@smarthire.test")
                .passwordHash(passwordEncoder.encode("Secret123!"))
                .fullName(prefix + " " + uid)
                .phone("0900000001")
                .role(role)
                .isActive(active)
                .build());
    }

    private String bearerFor(User user) {
        return "Bearer " + jwtUtil.generateAccessToken(user.getId(), user.getEmail(), user.getRole().name());
    }

    // ── 1. AdminUserController ─────────────────────────────────────────────

    @Test
    void adminUsers_RequiresAdminRole_AndHasPreAuthorize() throws Exception {
        PreAuthorize annotation = AdminUserController.class.getAnnotation(PreAuthorize.class);
        assertNotNull(annotation, "AdminUserController must declare @PreAuthorize");
        assertEquals("hasRole('ADMIN')", annotation.value());

        User candidate = createUser("cand-deny", Role.CANDIDATE, true);
        User hr = createUser("hr-deny", Role.HR, true);

        // Unauthenticated -> 401
        mockMvc.perform(get("/api/v1/admin/users"))
                .andExpect(status().isUnauthorized());

        // Candidate -> 403
        mockMvc.perform(get("/api/v1/admin/users")
                        .header("Authorization", bearerFor(candidate)))
                .andExpect(status().isForbidden());

        // HR -> 403 on all admin user endpoints
        mockMvc.perform(get("/api/v1/admin/users")
                        .header("Authorization", bearerFor(hr)))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/v1/admin/users/" + candidate.getId() + "/toggle-active")
                        .header("Authorization", bearerFor(hr)))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/v1/admin/users/" + candidate.getId() + "/role")
                        .header("Authorization", bearerFor(hr))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"ADMIN\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminUsers_ListFilterDetailToggleActiveRevokesRefreshToken_AndUpdateRole() throws Exception {
        User admin = createUser("admin-main", Role.ADMIN, true);
        User target = createUser("target-filter-xyz", Role.CANDIDATE, true);
        RefreshToken activeRefresh = refreshTokenRepository.save(RefreshToken.builder()
                .user(target)
                .token("rt-" + UUID.randomUUID())
                .expiresAt(LocalDateTime.now().plusDays(7))
                .isRevoked(false)
                .build());

        String adminToken = bearerFor(admin);

        // List with keyword + role + active filters, verifying shape and no sensitive fields
        MvcResult listResult = mockMvc.perform(get("/api/v1/admin/users")
                        .header("Authorization", adminToken)
                        .param("page", "0")
                        .param("size", "10")
                        .param("keyword", target.getEmail())
                        .param("role", "CANDIDATE")
                        .param("active", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].id").value(target.getId()))
                .andExpect(jsonPath("$.data.content[0].email").value(target.getEmail()))
                .andExpect(jsonPath("$.data.content[0].role").value("CANDIDATE"))
                .andExpect(jsonPath("$.data.content[0].active").value(true))
                .andExpect(jsonPath("$.data.content[0].passwordHash").doesNotExist())
                .andReturn();
        assertFalse(listResult.getResponse().getContentAsString().contains("passwordHash"));

        // Get detail by ID
        mockMvc.perform(get("/api/v1/admin/users/" + target.getId())
                        .header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(target.getId()))
                .andExpect(jsonPath("$.data.active").value(true))
                .andExpect(jsonPath("$.data.passwordHash").doesNotExist());

        // Toggle active -> lock user & revoke all refresh tokens
        mockMvc.perform(patch("/api/v1/admin/users/" + target.getId() + "/toggle-active")
                        .header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(false));

        RefreshToken reloadedToken = refreshTokenRepository.findById(activeRefresh.getId()).orElseThrow();
        assertTrue(Boolean.TRUE.equals(reloadedToken.getIsRevoked()),
                "Locking a user must revoke their active refresh tokens");

        // Toggle active again -> unlock user
        mockMvc.perform(patch("/api/v1/admin/users/" + target.getId() + "/toggle-active")
                        .header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(true));

        // Update role
        mockMvc.perform(patch("/api/v1/admin/users/" + target.getId() + "/role")
                        .header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"HR\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("HR"));

        // Invalid role -> 400
        mockMvc.perform(patch("/api/v1/admin/users/" + target.getId() + "/role")
                        .header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"SUPERUSER\"}"))
                .andExpect(status().isBadRequest());

        // Prevent self-lock and self-demotion
        mockMvc.perform(patch("/api/v1/admin/users/" + admin.getId() + "/toggle-active")
                        .header("Authorization", adminToken))
                .andExpect(status().isBadRequest());

        mockMvc.perform(patch("/api/v1/admin/users/" + admin.getId() + "/role")
                        .header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"CANDIDATE\"}"))
                .andExpect(status().isBadRequest());
    }

    // ── 2. GET /api/v1/auth/verify-reset-token ─────────────────────────────

    @Test
    void verifyResetToken_PublicValidInvalidExpiredUsed_NoUserLeak_AndRateLimited() throws Exception {
        User user = createUser("reset-secret-owner", Role.CANDIDATE, true);

        String validToken = "valid-" + UUID.randomUUID();
        String expiredToken = "expired-" + UUID.randomUUID();
        String usedToken = "used-" + UUID.randomUUID();

        passwordResetTokenRepository.save(PasswordResetToken.builder()
                .user(user)
                .token(validToken)
                .expiresAt(LocalDateTime.now().plusMinutes(15))
                .isUsed(false)
                .build());
        passwordResetTokenRepository.save(PasswordResetToken.builder()
                .user(user)
                .token(expiredToken)
                .expiresAt(LocalDateTime.now().minusMinutes(5))
                .isUsed(false)
                .build());
        passwordResetTokenRepository.save(PasswordResetToken.builder()
                .user(user)
                .token(usedToken)
                .expiresAt(LocalDateTime.now().plusMinutes(15))
                .isUsed(true)
                .build());

        // Valid token -> 200 without leaking email or fullName
        MvcResult validRes = mockMvc.perform(get("/api/v1/auth/verify-reset-token")
                        .param("token", validToken)
                        .with(req -> { req.setRemoteAddr("198.51.100.11"); return req; }))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andReturn();
        String validBody = validRes.getResponse().getContentAsString();
        assertFalse(validBody.contains(user.getEmail()), "Response must not expose user email");
        assertFalse(validBody.contains(user.getFullName()), "Response must not expose user fullName");

        // Expired token -> 400 without leaking user info
        MvcResult expiredRes = mockMvc.perform(get("/api/v1/auth/verify-reset-token")
                        .param("token", expiredToken)
                        .with(req -> { req.setRemoteAddr("198.51.100.12"); return req; }))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andReturn();
        assertFalse(expiredRes.getResponse().getContentAsString().contains(user.getEmail()));

        // Used token -> 400
        mockMvc.perform(get("/api/v1/auth/verify-reset-token")
                        .param("token", usedToken)
                        .with(req -> { req.setRemoteAddr("198.51.100.13"); return req; }))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        // Non-existent token -> 400
        mockMvc.perform(get("/api/v1/auth/verify-reset-token")
                        .param("token", "does-not-exist")
                        .with(req -> { req.setRemoteAddr("198.51.100.14"); return req; }))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        // Rate limit enforced on verify-reset-token (>10 req/min -> 429)
        String rateIp = "198.51.100.99";
        for (int i = 0; i < 10; i++) {
            mockMvc.perform(get("/api/v1/auth/verify-reset-token")
                            .param("token", validToken)
                            .with(req -> { req.setRemoteAddr(rateIp); return req; }))
                    .andExpect(status().isOk());
        }
        mockMvc.perform(get("/api/v1/auth/verify-reset-token")
                        .param("token", validToken)
                        .with(req -> { req.setRemoteAddr(rateIp); return req; }))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"));
    }

    // ── 3. Application stage history in GET /api/v1/applications/{id} ──────

    @Test
    void applicationDetail_ReturnsStageHistoryMatchingWebContract_AndPreservesOwnership() throws Exception {
        User hr = createUser("hr-history", Role.HR, true);
        User candidate = createUser("cand-history", Role.CANDIDATE, true);
        User stranger = createUser("stranger-history", Role.CANDIDATE, true);

        Company company = companyRepository.save(Company.builder()
                .name("SmartHire Labs")
                .createdBy(hr)
                .build());
        Job job = jobRepository.save(Job.builder()
                .company(company)
                .createdBy(hr)
                .title("Senior Backend Engineer")
                .description("Java 17 & Spring Boot 4")
                .status(JobStatus.OPEN)
                .build());
        CandidateProfile profile = candidateProfileRepository.save(CandidateProfile.builder()
                .user(candidate)
                .headline("Java Developer")
                .build());
        CvFile cv = cvFileRepository.save(CvFile.builder()
                .candidateProfile(profile)
                .fileName("resume.pdf")
                .filePath("cv/resume.pdf")
                .fileType(CvFileType.PDF)
                .fileSize(1024)
                .build());
        Application app = applicationRepository.save(Application.builder()
                .job(job)
                .candidateProfile(profile)
                .cvFile(cv)
                .stage(ApplicationStage.APPLIED)
                .build());

        // HR changes stage twice
        String hrToken = bearerFor(hr);
        mockMvc.perform(patch("/api/v1/applications/" + app.getId() + "/stage")
                        .header("Authorization", hrToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stage\":\"SCREENING\",\"note\":\"Strong Spring profile\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/v1/applications/" + app.getId() + "/stage")
                        .header("Authorization", hrToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stage\":\"INTERVIEW\",\"note\":\"Technical round scheduled\"}"))
                .andExpect(status().isOk());

        // Candidate reads own application detail with full history[] contract
        mockMvc.perform(get("/api/v1/applications/" + app.getId())
                        .header("Authorization", bearerFor(candidate)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").value(app.getId()))
                .andExpect(jsonPath("$.data.jobId").value(job.getId()))
                .andExpect(jsonPath("$.data.jobTitle").value("Senior Backend Engineer"))
                .andExpect(jsonPath("$.data.companyName").value("SmartHire Labs"))
                .andExpect(jsonPath("$.data.currentStage").value("INTERVIEW"))
                .andExpect(jsonPath("$.data.history", hasSize(2)))
                .andExpect(jsonPath("$.data.history[0].fromStage").value("APPLIED"))
                .andExpect(jsonPath("$.data.history[0].toStage").value("SCREENING"))
                .andExpect(jsonPath("$.data.history[0].note").value("Strong Spring profile"))
                .andExpect(jsonPath("$.data.history[0].changedByName").value(hr.getFullName()))
                .andExpect(jsonPath("$.data.history[0].createdAt").isNotEmpty())
                .andExpect(jsonPath("$.data.history[1].fromStage").value("SCREENING"))
                .andExpect(jsonPath("$.data.history[1].toStage").value("INTERVIEW"))
                .andExpect(jsonPath("$.data.history[1].changedByName").value(hr.getFullName()));

        // Stranger candidate is denied (403)
        mockMvc.perform(get("/api/v1/applications/" + app.getId())
                        .header("Authorization", bearerFor(stranger)))
                .andExpect(status().isForbidden());
    }

    // ── 4. GET /api/v1/notifications?unreadOnly=true ───────────────────────

    @Test
    void notifications_FiltersUnreadOnlyAtRepositoryLevel_WithPagination() throws Exception {
        User owner = createUser("notif-owner", Role.CANDIDATE, true);
        User other = createUser("notif-other", Role.CANDIDATE, true);

        notificationRepository.save(Notification.builder()
                .userId(owner.getId()).type("SYSTEM").title("Unread 1").content("c1").isRead(false).build());
        notificationRepository.save(Notification.builder()
                .userId(owner.getId()).type("SYSTEM").title("Read 1").content("c2").isRead(true).build());
        notificationRepository.save(Notification.builder()
                .userId(owner.getId()).type("SYSTEM").title("Unread 2").content("c3").isRead(false).build());
        notificationRepository.save(Notification.builder()
                .userId(other.getId()).type("SYSTEM").title("Other User Unread").content("c4").isRead(false).build());

        // Unauthenticated -> 401
        mockMvc.perform(get("/api/v1/notifications").param("unreadOnly", "true"))
                .andExpect(status().isUnauthorized());

        String ownerToken = bearerFor(owner);

        // Default (all notifications for owner) -> 3
        mockMvc.perform(get("/api/v1/notifications")
                        .header("Authorization", ownerToken)
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(3))
                .andExpect(jsonPath("$.data.content", hasSize(3)));

        // unreadOnly=true -> only 2 unread notifications, pagination preserved
        mockMvc.perform(get("/api/v1/notifications")
                        .header("Authorization", ownerToken)
                        .param("page", "0")
                        .param("size", "1")
                        .param("unreadOnly", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.content", hasSize(1)))
                .andExpect(jsonPath("$.data.content[0].isRead").value(false));
    }
}
