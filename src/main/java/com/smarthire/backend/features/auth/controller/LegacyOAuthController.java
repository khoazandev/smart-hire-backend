package com.smarthire.backend.features.auth.controller;

import com.smarthire.backend.core.exception.BadRequestException;
import com.smarthire.backend.features.auth.dto.AuthResponse;
import com.smarthire.backend.features.auth.service.AuthService;
import com.smarthire.backend.features.auth.service.OAuthFlowService;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
@Hidden
public class LegacyOAuthController {

    private final AuthService authService;
    private final OAuthFlowService oAuthFlowService;

    @Value("${app.frontend.url:}")
    private String frontendUrl;

    @Value("${github.client-id:}")
    private String githubClientId;

    @Value("${github.redirect-uri:}")
    private String githubRedirectUri;

    @GetMapping("/github")
    public ResponseEntity<Void> githubAuthorizeLegacy(HttpServletRequest request) {
        if (githubClientId == null || githubClientId.isBlank()) {
            throw new BadRequestException("GitHub OAuth is not configured");
        }
        String state = oAuthFlowService.generateState();
        boolean secure = request.isSecure() || (frontendUrl != null && frontendUrl.startsWith("https://"));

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
    public ResponseEntity<Void> githubCallbackLegacy(
            @RequestParam("code") String code,
            @RequestParam(value = "state", required = false) String state,
            @CookieValue(value = OAuthFlowService.STATE_COOKIE_NAME, required = false) String cookieState,
            HttpServletRequest request,
            HttpServletResponse httpResponse) {
        boolean secure = request.isSecure() || (frontendUrl != null && frontendUrl.startsWith("https://"));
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
}
