package com.smarthire.backend.features.auth.controller;

import com.smarthire.backend.core.exception.BadRequestException;
import com.smarthire.backend.features.auth.dto.*;
import com.smarthire.backend.features.auth.service.AuthService;
import com.smarthire.backend.features.auth.service.OAuthFlowService;
import com.smarthire.backend.shared.constants.ApiPaths;
import com.smarthire.backend.shared.dto.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.Map;

@RestController
@RequestMapping(ApiPaths.AUTH)
@RequiredArgsConstructor
@Tag(name = "Authentication", description = "Register, login, refresh token, logout APIs")
public class AuthController {

    private final AuthService authService;
    private final OAuthFlowService oAuthFlowService;

    @Value("${app.frontend.url:}")
    private String frontendUrl;

    @Value("${github.client-id:}")
    private String githubClientId;

    @Value("${github.redirect-uri:}")
    private String githubRedirectUri;

    @PostMapping("/register")
    @Operation(summary = "Register a new user", description = "Creates a new CANDIDATE or HR account and returns JWT tokens")
    public ResponseEntity<ApiResponse<AuthResponse>> register(@Valid @RequestBody RegisterRequest request) {
        AuthResponse response = authService.register(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Registration successful", response));
    }

    @PostMapping("/login")
    @Operation(summary = "Login", description = "Authenticates user by email/password and returns JWT tokens")
    public ResponseEntity<ApiResponse<AuthResponse>> login(@Valid @RequestBody LoginRequest request) {
        AuthResponse response = authService.login(request);
        return ResponseEntity.ok(ApiResponse.success("Login successful", response));
    }

    @GetMapping("/github")
    @Operation(summary = "Initiate GitHub OAuth", description = "Sets HttpOnly/SameSite=Lax state cookie and redirects to GitHub authorize URL")
    public ResponseEntity<Void> githubAuthorize(HttpServletRequest request) {
        if (githubClientId == null || githubClientId.isBlank()) {
            throw new BadRequestException("GitHub OAuth is not configured");
        }
        String state = oAuthFlowService.generateState();
        boolean secure = isSecureCookie(request);

        UriComponentsBuilder builder = UriComponentsBuilder
                .fromUriString("https://github.com/login/oauth/authorize")
                .queryParam("client_id", githubClientId)
                .queryParam("scope", "user:email")
                .queryParam("state", state);
        if (githubRedirectUri != null && !githubRedirectUri.isBlank()) {
            builder.queryParam("redirect_uri", githubRedirectUri);
        }

        return ResponseEntity.status(HttpStatus.FOUND)
                .header(HttpHeaders.SET_COOKIE, oAuthFlowService.buildStateCookie(state, secure).toString())
                .location(builder.build(true).toUri())
                .build();
    }

    @GetMapping("/github/callback")
    @Operation(summary = "GitHub OAuth Callback", description = "Verifies OAuth state and redirects to frontend with a short-lived one-time exchange code")
    public ResponseEntity<Void> githubCallback(
            @RequestParam("code") String code,
            @RequestParam(value = "state", required = false) String state,
            @CookieValue(value = OAuthFlowService.STATE_COOKIE_NAME, required = false) String cookieState,
            HttpServletRequest request,
            HttpServletResponse httpResponse) {
        boolean secure = isSecureCookie(request);
        httpResponse.addHeader(HttpHeaders.SET_COOKIE, oAuthFlowService.clearStateCookie(secure).toString());

        oAuthFlowService.verifyState(state, cookieState);
        AuthResponse response = authService.githubLogin(code);
        String exchangeCode = oAuthFlowService.issueExchangeCode(response);

        String redirectUrl = UriComponentsBuilder.fromUriString(frontendUrl + "/oauth/github-success")
                .queryParam("code", exchangeCode)
                .build()
                .toUriString();

        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create(redirectUrl))
                .build();
    }

    @PostMapping("/oauth/exchange")
    @Operation(summary = "Exchange one-time OAuth code", description = "Exchanges a short-lived single-use OAuth code for JWT tokens")
    public ResponseEntity<ApiResponse<AuthResponse>> exchangeOAuthCode(
            @Valid @RequestBody OAuthExchangeRequest request) {
        AuthResponse response = oAuthFlowService.exchangeCode(request.getCode());
        return ResponseEntity.ok(ApiResponse.success("OAuth login successful", response));
    }

    private boolean isSecureCookie(HttpServletRequest request) {
        return request.isSecure() || (frontendUrl != null && frontendUrl.startsWith("https://"));
    }

    @PostMapping("/refresh-token")
    @Operation(summary = "Refresh token", description = "Issues new access + refresh tokens using a valid refresh token (rotation)")
    public ResponseEntity<ApiResponse<AuthResponse>> refreshToken(@Valid @RequestBody RefreshTokenRequest request) {
        AuthResponse response = authService.refreshToken(request);
        return ResponseEntity.ok(ApiResponse.success("Token refreshed", response));
    }

    @PostMapping("/logout")
    @Operation(summary = "Logout", description = "Revokes the given refresh token")
    public ResponseEntity<ApiResponse<Void>> logout(@Valid @RequestBody RefreshTokenRequest request) {
        authService.logout(request);
        return ResponseEntity.ok(ApiResponse.success("Logged out successfully", null));
    }

    @PostMapping("/forgot-password")
    @Operation(summary = "Forgot password", description = "Sends a password reset link to the user's email")
    public ResponseEntity<ApiResponse<Void>> forgotPassword(
            @Valid @RequestBody ForgotPasswordRequest request) {
        authService.forgotPassword(request);
        return ResponseEntity.ok(ApiResponse.success(
                "If an account with that email exists, a password reset link has been sent.", null));
    }

    @GetMapping("/verify-reset-token")
    @Operation(summary = "Verify reset token", description = "Checks whether a password reset token is valid without disclosing user information")
    public ResponseEntity<ApiResponse<Void>> verifyResetToken(
            @RequestParam(value = "token", required = false) String token) {
        authService.verifyResetToken(token);
        return ResponseEntity.ok(ApiResponse.success("Reset token is valid", null));
    }

    @PostMapping("/reset-password")
    public ResponseEntity<ApiResponse<Void>> resetPassword(
            @Valid @RequestBody ResetPasswordRequest request) {
        authService.resetPassword(request);
        return ResponseEntity.ok(ApiResponse.success("Password reset successfully. Please login with new password.", null));
    }

    @PostMapping("/change-password")
    public ResponseEntity<ApiResponse<Void>> changePassword(
            @Valid @RequestBody ChangePasswordRequest request) {
        authService.changePassword(request);
        return ResponseEntity.ok(ApiResponse.success("Password changed successfully", null));
    }

    @GetMapping("/me")
    @Operation(summary = "Get current user", description = "Returns basic info of the authenticated user")
    public ResponseEntity<ApiResponse<Map<String, String>>> me(Authentication authentication) {
        return ResponseEntity.ok(ApiResponse.success("Current user", Map.of("email", authentication.getName())));
    }
}
