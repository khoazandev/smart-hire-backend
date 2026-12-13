package com.smarthire.backend.core.config;

import com.smarthire.backend.core.security.CustomAccessDeniedHandler;
import com.smarthire.backend.core.security.CustomAuthenticationEntryPoint;
import com.smarthire.backend.core.security.JwtAuthenticationFilter;
import com.smarthire.backend.shared.constants.ApiPaths;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final CustomAuthenticationEntryPoint authenticationEntryPoint;
    private final CustomAccessDeniedHandler accessDeniedHandler;

    @Value("${app.frontend.url:}")
    private String frontendUrl;

    @Value("${app.cors.allowed-origins:}")
    private String corsAllowedOrigins;

    @Value("${springdoc.swagger-ui.enabled:true}")
    private boolean swaggerUiEnabled;

    @Value("${springdoc.api-docs.enabled:true}")
    private boolean apiDocsEnabled;

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .authorizeHttpRequests(auth -> auth
                        // ── Public endpoints ──
                        .requestMatchers("/api/v1/health", "/api/health").permitAll()
                        .requestMatchers(
                                ApiPaths.AUTH + "/register",
                                ApiPaths.AUTH + "/login",
                                ApiPaths.AUTH + "/refresh-token",
                                ApiPaths.AUTH + "/forgot-password",
                                ApiPaths.AUTH + "/verify-reset-token",
                                ApiPaths.AUTH + "/reset-password",
                                ApiPaths.AUTH + "/github",
                                ApiPaths.AUTH + "/github/callback",
                                ApiPaths.AUTH + "/oauth/exchange",
                                "/api/auth/github",
                                "/api/auth/github/callback")
                        .permitAll()

                        // ── Public browsable content (no login required) ──
                        .requestMatchers(HttpMethod.GET, ApiPaths.PUBLIC + "/**").permitAll()

                        // ── Swagger / OpenAPI (disabled in prod via springdoc.*.enabled=false) ──
                        .requestMatchers("/swagger-ui/**", "/swagger-ui.html")
                        .access((authz, ctx) -> new org.springframework.security.authorization.AuthorizationDecision(swaggerUiEnabled))
                        .requestMatchers("/v3/api-docs/**")
                        .access((authz, ctx) -> new org.springframework.security.authorization.AuthorizationDecision(apiDocsEnabled))

                        // ── Static public uploads only (avatars, logos, covers); never expose cv/ or onboarding_docs/ ──
                        .requestMatchers("/uploads/cv/**", "/uploads/onboarding_docs/**").denyAll()
                        .requestMatchers(HttpMethod.GET, "/uploads/avatars/**", "/uploads/logos/**", "/uploads/covers/**").permitAll()
                        .requestMatchers("/uploads/**").denyAll()

                        // ── WebSocket STOMP endpoint (auth at STOMP layer) ──
                        .requestMatchers("/ws/**").permitAll()

                        // ── Public company listing ──
                        .requestMatchers(HttpMethod.GET, ApiPaths.COMPANIES, ApiPaths.COMPANIES + "/**").permitAll()

                        // ── Admin-only endpoints ──
                        .requestMatchers(ApiPaths.ADMIN + "/**").hasRole("ADMIN")

                        // ── HR + Admin endpoints ──
                        .requestMatchers(HttpMethod.POST, ApiPaths.JOBS).hasAnyRole("HR", "ADMIN")
                        .requestMatchers(HttpMethod.PUT, ApiPaths.JOBS + "/**").hasAnyRole("HR", "ADMIN")
                        .requestMatchers(HttpMethod.PATCH, ApiPaths.JOBS + "/**").hasAnyRole("HR", "ADMIN")
                        .requestMatchers(HttpMethod.DELETE, ApiPaths.JOBS + "/**").hasAnyRole("HR", "ADMIN")
                        .requestMatchers(ApiPaths.COMPANIES + "/**").hasAnyRole("HR", "ADMIN")
                        .requestMatchers(ApiPaths.BASE + "/employer/**").hasAnyRole("HR", "ADMIN")
                        // ── Dashboards & Reports endpoints ──
                        .requestMatchers(ApiPaths.DASHBOARD + "/candidate/**").hasAnyRole("CANDIDATE", "ADMIN")
                        .requestMatchers(ApiPaths.DASHBOARD + "/hr/**").hasAnyRole("HR", "ADMIN")
                        .requestMatchers(ApiPaths.DASHBOARD + ApiPaths.REPORTS + "/**").hasAnyRole("HR", "ADMIN")
                        .requestMatchers(ApiPaths.DASHBOARD + "/**").hasAnyRole("HR", "ADMIN", "CANDIDATE")

                        // ── Everything else requires authentication ──
                        .anyRequest().authenticated())
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    // ── CORS ──

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        Set<String> origins = new LinkedHashSet<>();
        if (corsAllowedOrigins != null && !corsAllowedOrigins.isBlank()) {
            Arrays.stream(corsAllowedOrigins.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .forEach(origins::add);
        }
        if (frontendUrl != null && !frontendUrl.isBlank()) {
            origins.add(frontendUrl.trim());
        }
        config.setAllowedOrigins(List.copyOf(origins));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setExposedHeaders(List.of("X-Total-Count", "X-Total-Pages", "X-Page", "X-Page-Size"));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    // ── Beans ──

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }
}
