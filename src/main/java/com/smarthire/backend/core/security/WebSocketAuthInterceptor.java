package com.smarthire.backend.core.security;

import com.smarthire.backend.features.job.repository.JobRepository;
import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;

import java.security.Principal;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
@RequiredArgsConstructor
@Slf4j
public class WebSocketAuthInterceptor implements ChannelInterceptor {

    private static final String USER_NOTIFICATIONS_DEST = "/user/queue/notifications";
    private static final Pattern USER_SCOPED_PATTERN = Pattern.compile("^/user/([^/]+)/queue/notifications$");
    private static final Pattern JOB_APPLICATIONS_TOPIC_PATTERN = Pattern.compile("^/topic/jobs/(\\d+)/applications$");

    private final JwtUtil jwtUtil;
    private final CustomUserDetailsService userDetailsService;
    private final JobRepository jobRepository;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null) {
            return message;
        }

        StompCommand command = accessor.getCommand();
        if (StompCommand.CONNECT.equals(command)) {
            authenticateConnect(accessor);
        } else if (StompCommand.SUBSCRIBE.equals(command)) {
            Principal principal = accessor.getUser();
            if (principal == null) {
                log.warn("WebSocket STOMP SUBSCRIBE rejected: unauthenticated session");
                throw new MessageDeliveryException("Authentication required");
            }
            authorizeSubscription(principal, accessor.getDestination());
        } else if (StompCommand.SEND.equals(command) && accessor.getUser() == null) {
            log.warn("WebSocket STOMP SEND rejected: unauthenticated session");
            throw new MessageDeliveryException("Authentication required");
        }

        return message;
    }

    private void authenticateConnect(StompHeaderAccessor accessor) {
        String authHeader = accessor.getFirstNativeHeader("Authorization");

        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            log.warn("WebSocket STOMP connect rejected: missing Authorization header");
            throw new MessageDeliveryException("Authentication required");
        }

        String token = authHeader.substring(7);
        try {
            Claims claims = jwtUtil.parseToken(token);
            String email = claims.getSubject();
            Long userId = claims.get("userId", Long.class);
            if (email == null || userId == null) {
                throw new MessageDeliveryException("Invalid authentication token");
            }

            UserDetails userDetails = userDetailsService.loadUserByUsername(email);
            if (!userDetails.isEnabled() || !userDetails.isAccountNonLocked()) {
                log.warn("WebSocket STOMP connect rejected: account disabled ({})", email);
                throw new MessageDeliveryException("Account is disabled");
            }

            // Principal name = userId.toString()
            // để khớp với convertAndSendToUser(userId.toString(), ...)
            UsernamePasswordAuthenticationToken authentication =
                    new UsernamePasswordAuthenticationToken(
                            userDetails, null, userDetails.getAuthorities()) {
                        @Override
                        public String getName() {
                            return userId.toString();
                        }
                    };

            accessor.setUser(authentication);
            log.info("WebSocket STOMP connected: {} (userId={})", email, userId);
        } catch (MessageDeliveryException e) {
            throw e;
        } catch (Exception e) {
            log.warn("WebSocket STOMP connect rejected: {}", e.getMessage());
            throw new MessageDeliveryException("Invalid or expired authentication token");
        }
    }

    private void authorizeSubscription(Principal principal, String destination) {
        if (destination == null || destination.isBlank()) {
            throw new MessageDeliveryException("Subscription destination is required");
        }

        // 1. Current user's relative notification queue (resolved by Spring to principal.getName())
        if (USER_NOTIFICATIONS_DEST.equals(destination)) {
            return;
        }

        // 2. Explicit /user/{userId}/queue/notifications must match authenticated principal
        Matcher userMatcher = USER_SCOPED_PATTERN.matcher(destination);
        if (userMatcher.matches()) {
            String targetUserId = userMatcher.group(1);
            if (!targetUserId.equals(principal.getName())) {
                log.warn("WebSocket SUBSCRIBE denied: user {} attempted to subscribe to {}",
                        principal.getName(), destination);
                throw new MessageDeliveryException("Access denied to user destination");
            }
            return;
        }

        // 3. /topic/jobs/{jobId}/applications restricted to ADMIN or HR owning the job/company
        Matcher jobMatcher = JOB_APPLICATIONS_TOPIC_PATTERN.matcher(destination);
        if (jobMatcher.matches()) {
            if (hasRole(principal, "ROLE_ADMIN")) {
                return;
            }
            if (hasRole(principal, "ROLE_HR")) {
                Long jobId = parseLongOrNull(jobMatcher.group(1));
                Long userId = parseLongOrNull(principal.getName());
                if (jobId != null && userId != null && jobRepository.isOwnedByUser(jobId, userId)) {
                    return;
                }
            }
            log.warn("WebSocket SUBSCRIBE denied: user {} attempted to subscribe to {}",
                    principal.getName(), destination);
            throw new MessageDeliveryException("Access denied to job applications topic");
        }

        // 4. Deny all other destinations (including other /user/**, /topic/**, raw /queue/**)
        log.warn("WebSocket SUBSCRIBE denied for unsupported destination: {} (user={})",
                destination, principal.getName());
        throw new MessageDeliveryException("Access denied to destination");
    }

    private boolean hasRole(Principal principal, String role) {
        if (principal instanceof Authentication auth) {
            return auth.getAuthorities().stream()
                    .anyMatch(a -> role.equals(a.getAuthority()));
        }
        return false;
    }

    private Long parseLongOrNull(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
