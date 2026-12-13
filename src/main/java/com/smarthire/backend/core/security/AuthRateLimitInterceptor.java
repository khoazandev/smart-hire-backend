package com.smarthire.backend.core.security;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import com.smarthire.backend.shared.dto.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Basic in-memory rate limiting for auth endpoints (login, register, password reset)
 * to prevent brute-force attacks in v1.0.0.
 */
@Slf4j
@Component
public class AuthRateLimitInterceptor implements HandlerInterceptor {

    private static final int MAX_REQUESTS_PER_MINUTE = 10;
    private static final long WINDOW_MS = TimeUnit.MINUTES.toMillis(1);
    private static final int MAX_TRACKED_IPS = 10_000;

    private record WindowState(int count, long resetTimeMillis) {}

    // ponytail: in-memory per-JVM fixed window; replace with Redis/Bucket4j when scaling to multiple instances
    private final Map<String, WindowState> requestCounts = new ConcurrentHashMap<>();
    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {

        // Only apply to /api/v1/auth paths
        if (!request.getRequestURI().startsWith("/api/v1/auth")) {
            return true;
        }

        String clientIp = getClientIp(request);
        long currentTime = System.currentTimeMillis();

        // Evict expired entries if map grows large to prevent unbounded memory usage
        if (requestCounts.size() >= MAX_TRACKED_IPS) {
            requestCounts.entrySet().removeIf(e -> currentTime > e.getValue().resetTimeMillis());
        }

        WindowState updated = requestCounts.compute(clientIp, (key, existing) -> {
            if (existing == null || currentTime > existing.resetTimeMillis()) {
                return new WindowState(1, currentTime + WINDOW_MS);
            }
            return new WindowState(existing.count() + 1, existing.resetTimeMillis());
        });

        if (updated.count() > MAX_REQUESTS_PER_MINUTE) {
            log.warn("Rate limit exceeded for IP: {} on Auth endpoints", clientIp);
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding("UTF-8");
            ApiResponse<Void> body = ApiResponse.error(
                    "TOO_MANY_REQUESTS",
                    "Too many requests. Please try again later."
            );
            response.getWriter().write(objectMapper.writeValueAsString(body));
            return false;
        }

        return true;
    }

    private String getClientIp(HttpServletRequest request) {
        // Use remoteAddr directly to prevent X-Forwarded-For spoofing bypass;
        // configure server.forward-headers-strategy=framework behind a trusted reverse proxy.
        return request.getRemoteAddr();
    }
}
