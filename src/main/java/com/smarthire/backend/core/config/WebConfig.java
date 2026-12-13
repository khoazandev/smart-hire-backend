package com.smarthire.backend.core.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import com.smarthire.backend.core.security.AuthRateLimitInterceptor;

import java.nio.file.Paths;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Value("${app.storage.upload-dir}")
    private String uploadDir;

    private final AuthRateLimitInterceptor authRateLimitInterceptor;

    public WebConfig(AuthRateLimitInterceptor authRateLimitInterceptor) {
        this.authRateLimitInterceptor = authRateLimitInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authRateLimitInterceptor)
                .addPathPatterns(
                        "/api/v1/auth/login",
                        "/api/v1/auth/register",
                        "/api/v1/auth/forgot-password",
                        "/api/v1/auth/verify-reset-token",
                        "/api/v1/auth/reset-password",
                        "/api/v1/auth/oauth/exchange");
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String absolutePath = Paths.get(uploadDir).toAbsolutePath().normalize().toUri().toString();
        if (!absolutePath.endsWith("/")) {
            absolutePath += "/";
        }
        // Expose ONLY public static asset subdirectories; never expose cv/ or onboarding_docs/
        registry.addResourceHandler("/uploads/avatars/**")
                .addResourceLocations(absolutePath + "avatars/");
        registry.addResourceHandler("/uploads/logos/**")
                .addResourceLocations(absolutePath + "logos/");
        registry.addResourceHandler("/uploads/covers/**")
                .addResourceLocations(absolutePath + "covers/");
    }
}
