package com.reference.rest.infrastructure.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.lang.NonNull;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Adds an {@code API-Version} response header derived from the request path (/api/v1, /api/v2). */
@Configuration
public class ApiVersionConfig implements WebMvcConfigurer {

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(@NonNull HttpServletRequest req, @NonNull HttpServletResponse res, @NonNull Object h) {
                String uri = req.getRequestURI();
                if (uri.startsWith("/api/v2/")) res.setHeader("API-Version", "2");
                else if (uri.startsWith("/api/v1/")) res.setHeader("API-Version", "1");
                return true;
            }
        }).addPathPatterns("/api/**");
    }
}
