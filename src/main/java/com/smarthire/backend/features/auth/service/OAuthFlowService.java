package com.smarthire.backend.features.auth.service;

import com.smarthire.backend.core.exception.BadRequestException;
import com.smarthire.backend.features.auth.dto.AuthResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class OAuthFlowService {

    public static final String STATE_COOKIE_NAME = "oauth_state";
    public static final long STATE_COOKIE_MAX_AGE_SECONDS = 300L;
    public static final long EXCHANGE_CODE_TTL_SECONDS = 60L;
    private static final int MAX_PENDING_CODES = 5_000;

    private record ExchangeCodeEntry(AuthResponse authResponse, Instant expiresAt) {}

    private final SecureRandom secureRandom = new SecureRandom();
    private final Clock clock;
    // ponytail: in-memory single-JVM one-time code store; migrate to Redis when horizontally scaling
    private final Map<String, ExchangeCodeEntry> pendingCodes = new ConcurrentHashMap<>();

    @Autowired
    public OAuthFlowService() {
        this(Clock.systemUTC());
    }

    public OAuthFlowService(Clock clock) {
        this.clock = clock;
    }

    public String generateState() {
        return generateRandomToken();
    }

    public ResponseCookie buildStateCookie(String state, boolean secure) {
        return ResponseCookie.from(STATE_COOKIE_NAME, state)
                .httpOnly(true)
                .secure(secure)
                .sameSite("Lax")
                .path("/")
                .maxAge(STATE_COOKIE_MAX_AGE_SECONDS)
                .build();
    }

    public ResponseCookie clearStateCookie(boolean secure) {
        return ResponseCookie.from(STATE_COOKIE_NAME, "")
                .httpOnly(true)
                .secure(secure)
                .sameSite("Lax")
                .path("/")
                .maxAge(0)
                .build();
    }

    public void verifyState(String queryState, String cookieState) {
        if (queryState == null || queryState.isBlank() || cookieState == null || cookieState.isBlank()) {
            throw new BadRequestException("Missing OAuth state parameter or cookie");
        }
        boolean matched = MessageDigest.isEqual(
                queryState.getBytes(StandardCharsets.UTF_8),
                cookieState.getBytes(StandardCharsets.UTF_8)
        );
        if (!matched) {
            throw new BadRequestException("Invalid OAuth state");
        }
    }

    public String issueExchangeCode(AuthResponse authResponse) {
        Instant now = clock.instant();
        if (pendingCodes.size() >= MAX_PENDING_CODES) {
            pendingCodes.entrySet().removeIf(e -> now.isAfter(e.getValue().expiresAt()));
        }
        String code = generateRandomToken();
        pendingCodes.put(code, new ExchangeCodeEntry(authResponse, now.plusSeconds(EXCHANGE_CODE_TTL_SECONDS)));
        return code;
    }

    public AuthResponse exchangeCode(String code) {
        if (code == null || code.isBlank()) {
            throw new BadRequestException("Invalid or expired OAuth exchange code");
        }
        ExchangeCodeEntry entry = pendingCodes.remove(code);
        if (entry == null || clock.instant().isAfter(entry.expiresAt())) {
            throw new BadRequestException("Invalid or expired OAuth exchange code");
        }
        return entry.authResponse();
    }

    private String generateRandomToken() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
