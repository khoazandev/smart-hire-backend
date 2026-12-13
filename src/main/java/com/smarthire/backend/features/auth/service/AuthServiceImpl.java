package com.smarthire.backend.features.auth.service;

import com.smarthire.backend.core.exception.BadRequestException;
import com.smarthire.backend.core.exception.ConflictException;
import com.smarthire.backend.core.exception.ForbiddenException;
import com.smarthire.backend.core.security.JwtUtil;
import com.smarthire.backend.core.security.SecurityUtils;
import com.smarthire.backend.features.auth.dto.*;
import com.smarthire.backend.features.auth.entity.AuthProvider;
import com.smarthire.backend.features.auth.entity.PasswordResetToken;
import com.smarthire.backend.features.auth.entity.RefreshToken;
import com.smarthire.backend.features.auth.entity.User;
import com.smarthire.backend.features.auth.repository.PasswordResetTokenRepository;
import com.smarthire.backend.features.auth.repository.RefreshTokenRepository;
import com.smarthire.backend.features.auth.repository.UserRepository;
import com.smarthire.backend.shared.enums.Role;
import com.smarthire.backend.shared.service.EmailService;
import com.smarthire.backend.shared.service.EmailTemplates;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class AuthServiceImpl implements AuthService {

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final AuthenticationManager authenticationManager;
    private final EmailService emailService;

    @Value("${app.jwt.refresh-token-expiration}")
    private long refreshTokenExpiration;

    @Value("${app.frontend.url}")
    private String frontendUrl;

    @Override
    @Transactional
    public AuthResponse register(RegisterRequest request) {
        if (userRepository.existsByEmail(request.getEmail())) {
            throw new BadRequestException("Email already exists");
        }

        Role role = parseRole(request.getRole());

        User user = User.builder()
                .email(request.getEmail())
                .passwordHash(passwordEncoder.encode(request.getPassword()))
                .fullName(request.getFullName())
                .phone(request.getPhone())
                .role(role)
                .isActive(true)
                .build();

        user = userRepository.save(user);

        String accessToken = jwtUtil.generateAccessToken(user.getId(), user.getEmail(), user.getRole().name());
        String refreshToken = createRefreshToken(user);

        return buildAuthResponse(user, accessToken, refreshToken);
    }

    @Override
    @Transactional
    public AuthResponse login(LoginRequest request) {
        authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(request.getEmail(), request.getPassword())
        );

        User user = userRepository.findByEmail(request.getEmail())
                .orElseThrow(() -> new BadCredentialsException("Invalid email or password"));

        String accessToken = jwtUtil.generateAccessToken(user.getId(), user.getEmail(), user.getRole().name());
        String refreshToken = createRefreshToken(user);

        return buildAuthResponse(user, accessToken, refreshToken);
    }

    @Override
    @Transactional
    public AuthResponse refreshToken(RefreshTokenRequest request) {
        RefreshToken storedToken = refreshTokenRepository
                .findByTokenAndIsRevokedFalse(request.getRefreshToken())
                .orElseThrow(() -> new BadRequestException("Invalid or revoked refresh token"));

        if (storedToken.getExpiresAt().isBefore(LocalDateTime.now())) {
            storedToken.setIsRevoked(true);
            refreshTokenRepository.save(storedToken);
            throw new BadRequestException("Refresh token expired");
        }

        // Revoke old token
        storedToken.setIsRevoked(true);
        refreshTokenRepository.save(storedToken);

        User user = storedToken.getUser();
        if (!Boolean.TRUE.equals(user.getIsActive())) {
            throw new ForbiddenException("Account is disabled");
        }
        String accessToken = jwtUtil.generateAccessToken(user.getId(), user.getEmail(), user.getRole().name());
        String newRefreshToken = createRefreshToken(user);

        return buildAuthResponse(user, accessToken, newRefreshToken);
    }

    @Override
    @Transactional
    public void logout(RefreshTokenRequest request) {
        Long currentUserId = SecurityUtils.getCurrentUserId();
        RefreshToken storedToken = refreshTokenRepository
                .findByTokenAndIsRevokedFalse(request.getRefreshToken())
                .orElse(null);

        if (storedToken != null && storedToken.getUser().getId().equals(currentUserId)) {
            storedToken.setIsRevoked(true);
            refreshTokenRepository.save(storedToken);
        }
    }

    @Override
    @Transactional
    public void forgotPassword(ForgotPasswordRequest request) {
        User user = userRepository.findByEmail(request.getEmail()).orElse(null);
        if (user == null || !Boolean.TRUE.equals(user.getIsActive())) {
            // Silently return to avoid leaking account existence (user enumeration)
            log.debug("Password reset requested for non-existent or inactive email");
            return;
        }

        // Hủy tất cả token cũ
        passwordResetTokenRepository.invalidateAllByUserId(user.getId());

        // Tạo token mới, hết hạn sau 15 phút
        String token = UUID.randomUUID().toString();
        PasswordResetToken resetToken = PasswordResetToken.builder()
                .user(user)
                .token(token)
                .expiresAt(LocalDateTime.now().plusMinutes(15))
                .isUsed(false)
                .build();

        passwordResetTokenRepository.save(resetToken);

        // Gửi email chứa link reset password
        String resetLink = frontendUrl + "/reset-password?token=" + token;
        String userName = user.getFullName() != null ? user.getFullName() : user.getEmail();
        String htmlContent = EmailTemplates.buildResetPasswordEmail(userName, resetLink);
        emailService.sendHtmlEmail(user.getEmail(), "[SmartHire] Đặt lại mật khẩu", htmlContent);

        log.info("Password reset email sent to {}", user.getEmail());
    }

    @Override
    @Transactional(readOnly = true)
    public void verifyResetToken(String token) {
        if (token == null || token.isBlank()) {
            throw new BadRequestException("Invalid or already used reset token");
        }
        PasswordResetToken resetToken = passwordResetTokenRepository
                .findByTokenAndIsUsedFalse(token.trim())
                .orElseThrow(() -> new BadRequestException("Invalid or already used reset token"));

        if (resetToken.isExpired()) {
            throw new BadRequestException("Reset token has expired. Please request a new one.");
        }
    }

    @Override
    @Transactional
    public void resetPassword(ResetPasswordRequest request) {
        PasswordResetToken resetToken = passwordResetTokenRepository
                .findByTokenAndIsUsedFalse(request.getToken())
                .orElseThrow(() -> new BadRequestException("Invalid or already used reset token"));

        if (resetToken.isExpired()) {
            resetToken.setIsUsed(true);
            passwordResetTokenRepository.save(resetToken);
            throw new BadRequestException("Reset token has expired. Please request a new one.");
        }

        // Đánh dấu token đã dùng
        resetToken.setIsUsed(true);
        passwordResetTokenRepository.save(resetToken);

        // Cập nhật mật khẩu
        User user = resetToken.getUser();
        user.setPasswordHash(passwordEncoder.encode(request.getNewPassword()));
        userRepository.save(user);

        // Revoke tất cả refresh token (force re-login)
        refreshTokenRepository.revokeAllByUserId(user.getId());

        log.info("Password reset successfully for user: {}", user.getEmail());
    }

    @Override
    @Transactional
    public void changePassword(ChangePasswordRequest request) {
        User user = SecurityUtils.getCurrentUser();

        // Kiểm tra mật khẩu hiện tại
        if (!passwordEncoder.matches(request.getCurrentPassword(), user.getPasswordHash())) {
            throw new BadRequestException("Current password is incorrect");
        }

        // Cập nhật mật khẩu mới
        user.setPasswordHash(passwordEncoder.encode(request.getNewPassword()));
        userRepository.save(user);

        // Revoke tất cả refresh token (force re-login)
        refreshTokenRepository.revokeAllByUserId(user.getId());

        log.info("Password changed successfully for user: {}", user.getEmail());
    }

    private String createRefreshToken(User user) {
        String token = UUID.randomUUID().toString();
        long expirationMs = refreshTokenExpiration;

        RefreshToken refreshToken = RefreshToken.builder()
                .user(user)
                .token(token)
                .expiresAt(LocalDateTime.now().plusSeconds(expirationMs / 1000))
                .isRevoked(false)
                .build();

        refreshTokenRepository.save(refreshToken);
        return token;
    }

    private Role parseRole(String roleStr) {
        try {
            Role role = Role.valueOf(roleStr.toUpperCase());
            if (role == Role.ADMIN) {
                throw new BadRequestException("Cannot register as ADMIN");
            }
            return role;
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Invalid role. Must be CANDIDATE or HR");
        }
    }

    private AuthResponse buildAuthResponse(User user, String accessToken, String refreshToken) {
        return AuthResponse.builder()
                .accessToken(accessToken)
                .refreshToken(refreshToken)
                .tokenType("Bearer")
                .userId(user.getId())
                .email(user.getEmail())
                .fullName(user.getFullName())
                .role(user.getRole().name())
                .isOnboarded(user.getIsOnboarded() != null ? user.getIsOnboarded() : false)
                .build();
    }

    // ── GitHub OAuth fields ───────────────────────────────────────────────────

    @Value("${github.client-id}")
    private String githubClientId;

    @Value("${github.client-secret}")
    private String githubClientSecret;

    @Override
    @Transactional
    @SuppressWarnings("unchecked")
    public AuthResponse githubLogin(String code) {
        RestClient restClient = RestClient.create();

        // ── Step 1: Exchange code → access_token ──────────────────────
        Map<String, Object> tokenResponse = restClient.post()
                .uri("https://github.com/login/oauth/access_token")
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .body(Map.of(
                        "client_id", githubClientId,
                        "client_secret", githubClientSecret,
                        "code", code
                ))
                .retrieve()
                .body(Map.class);

        if (tokenResponse == null || !tokenResponse.containsKey("access_token")) {
            throw new BadRequestException("Invalid GitHub OAuth code");
        }
        String githubAccessToken = (String) tokenResponse.get("access_token");

        // ── Step 2: Fetch GitHub user profile ─────────────────────────
        Map<String, Object> githubUser = restClient.get()
                .uri("https://api.github.com/user")
                .header("Authorization", "Bearer " + githubAccessToken)
                .header("Accept", "application/vnd.github+json")
                .retrieve()
                .body(Map.class);

        if (githubUser == null) {
            throw new BadRequestException("Failed to fetch GitHub user info");
        }

        String githubId  = String.valueOf(githubUser.get("id"));
        String login     = (String) githubUser.get("login");
        String fullName  = githubUser.get("name") != null ? (String) githubUser.get("name") : login;
        String avatarUrl = (String) githubUser.get("avatar_url");

        log.info("📋 GitHub profile: login={}, githubId={}, name={}", login, githubId, fullName);

        // ── Step 3: Always resolve primary VERIFIED email from /user/emails ──
        List<Map<String, Object>> emails = restClient.get()
                .uri("https://api.github.com/user/emails")
                .header("Authorization", "Bearer " + githubAccessToken)
                .header("Accept", "application/vnd.github+json")
                .retrieve()
                .body(List.class);

        String email = null;
        if (emails != null) {
            email = emails.stream()
                    .filter(e -> Boolean.TRUE.equals(e.get("primary")) && Boolean.TRUE.equals(e.get("verified")))
                    .map(e -> (String) e.get("email"))
                    .findFirst()
                    .orElse(null);
        }

        if (email == null || email.isBlank()) {
            throw new BadRequestException("Could not retrieve a verified primary email from GitHub.");
        }

        log.info("🔑 GitHub OAuth: resolved verified email for githubId={}, login={}", githubId, login);

        // ── Step 4: Find or create user (refuse auto-linking to unverified local accounts) ──
        User user = resolveOrCreateGitHubUser(githubId, email, fullName, avatarUrl);

        // ── Step 5: Issue JWT tokens ──────────────────────────────────
        String accessToken  = jwtUtil.generateAccessToken(user.getId(), user.getEmail(), user.getRole().name());
        String refreshToken = createRefreshToken(user);

        return buildAuthResponse(user, accessToken, refreshToken);
    }

    /**
     * Resolves an existing GitHub-linked user or registers a new GitHub user.
     * Refuses automatic OAuth linking to an existing unverified LOCAL account to prevent pre-hijacking.
     */
    public User resolveOrCreateGitHubUser(String githubId, String verifiedEmail, String fullName, String avatarUrl) {
        User user = userRepository.findByGithubId(githubId).orElse(null);

        if (user == null) {
            User existingByEmail = userRepository.findByEmail(verifiedEmail).orElse(null);
            if (existingByEmail != null) {
                // Local accounts do not have verified email ownership — refuse silent OAuth linking
                log.warn("Blocked automatic GitHub OAuth linking for existing unverified local email (githubId={})", githubId);
                throw new ConflictException(
                        "An account with this email already exists. Please sign in with your email and password.");
            }

            // ── Case A: Brand new user — create CANDIDATE account ─────
            user = User.builder()
                    .email(verifiedEmail)
                    .passwordHash(passwordEncoder.encode(UUID.randomUUID().toString()))
                    .fullName(fullName != null ? fullName : verifiedEmail.split("@")[0])
                    .avatarUrl(avatarUrl)
                    .githubId(githubId)
                    .authProvider(AuthProvider.GITHUB)
                    .role(Role.CANDIDATE)
                    .isActive(true)
                    .build();
            user = userRepository.save(user);
            log.info("✅ New GitHub user registered: githubId={}", githubId);
        } else {
            // ── Case B: Returning GitHub user — sync latest info ───────
            boolean updated = false;
            if (avatarUrl != null && !avatarUrl.equals(user.getAvatarUrl())) {
                user.setAvatarUrl(avatarUrl);
                updated = true;
            }
            if (fullName != null && !fullName.equals(user.getFullName())) {
                user.setFullName(fullName);
                updated = true;
            }
            if (updated) {
                user = userRepository.save(user);
                log.info("🔄 GitHub user profile synced: githubId={}", githubId);
            } else {
                log.info("✅ Returning GitHub user: githubId={}", githubId);
            }
        }

        if (!Boolean.TRUE.equals(user.getIsActive())) {
            throw new ForbiddenException("Account is disabled");
        }
        return user;
    }
}

