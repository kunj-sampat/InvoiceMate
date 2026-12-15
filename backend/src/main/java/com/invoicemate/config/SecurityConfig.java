package com.invoicemate.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.header.writers.XXssProtectionHeaderWriter;
import org.springframework.security.web.util.matcher.RequestMatcher;

import java.util.Locale;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    private static final String COMPATIBLE_CSP =
            "default-src 'self'; " +
            "script-src 'self' 'unsafe-inline' 'unsafe-eval' https://accounts.google.com https://cdn.jsdelivr.net https://www.googletagmanager.com blob:; " +
            "style-src 'self' 'unsafe-inline' https://fonts.googleapis.com https://cdnjs.cloudflare.com https://accounts.google.com; " +
            "font-src 'self' data: https://fonts.gstatic.com https://cdnjs.cloudflare.com; " +
            "img-src 'self' data: blob: https://lh3.googleusercontent.com https://*.google-analytics.com https://*.googletagmanager.com; " +
            "connect-src 'self' https://accounts.google.com https://oauth2.googleapis.com https://cdn.jsdelivr.net https://tessdata.projectnaptha.com https://*.google-analytics.com https://*.analytics.google.com https://*.googletagmanager.com data: blob:; " +
            "frame-src 'self' https://accounts.google.com; " +
            "worker-src 'self' blob:; " +
            "object-src 'none'; " +
            "base-uri 'self'; " +
            "frame-ancestors 'self'; " +
            "form-action 'self'";

    @Value("${spring.datasource.url:}")
    private String datasourceUrl;

    private final Environment environment;

    public SecurityConfig(Environment environment) {
        this.environment = environment;
    }

    private boolean isH2ConsoleAllowed() {
        boolean isProdLike = environment != null && environment.matchesProfiles("prod", "postgres");
        return !isProdLike && datasourceUrl != null && datasourceUrl.startsWith("jdbc:h2");
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http, JwtAuthFilter jwtAuthFilter,
                                           RateLimitFilter rateLimitFilter) throws Exception {
        RequestMatcher sensitiveFileMatcher = request -> {
            String uri = request.getRequestURI();
            if (uri == null) return false;
            String lower = uri.toLowerCase(Locale.ROOT);
            return lower.contains("/.git")
                    || lower.contains("/.env")
                    || lower.endsWith(".env")
                    || lower.endsWith(".sql")
                    || lower.endsWith(".bak")
                    || lower.endsWith(".properties")
                    || lower.endsWith(".yml")
                    || lower.endsWith(".yaml")
                    || lower.endsWith("/hosts.txt")
                    || lower.endsWith("/dockerfile");
        };

        http.csrf(csrf -> csrf.disable())
            .cors(cors -> {})
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint((request, response, authException) -> {
                    response.setStatus(jakarta.servlet.http.HttpServletResponse.SC_UNAUTHORIZED);
                    response.setContentType("application/json");
                    response.getWriter().write("{\"status\":401,\"error\":\"Unauthorized\",\"message\":\"Authentication token is missing or expired\"}");
                })
                .accessDeniedHandler((request, response, accessDeniedException) -> {
                    response.setStatus(jakarta.servlet.http.HttpServletResponse.SC_FORBIDDEN);
                    response.setContentType("application/json");
                    response.getWriter().write("{\"status\":403,\"error\":\"Forbidden\",\"message\":\"Access denied\"}");
                })
            )
            .authorizeHttpRequests(auth -> {
                auth.requestMatchers(sensitiveFileMatcher).denyAll()
                    .requestMatchers("/admin/**", "/api/admin/**").hasRole("ADMIN")
                    .requestMatchers("/api/auth/**", "/api/public/**", "/uploads/logos/**", "/uploads/signatures/**", "/", "/*.html", "/css/**", "/js/**", "/assets/**").permitAll();
                if (isH2ConsoleAllowed()) {
                    auth.requestMatchers("/h2-console/**").permitAll();
                } else {
                    auth.requestMatchers("/h2-console/**").denyAll();
                }
                auth.requestMatchers("/api/**").authenticated()
                    .anyRequest().permitAll();
            })
            .headers(headers -> headers
                .frameOptions(f -> f.sameOrigin())
                .contentTypeOptions(c -> {})
                .xssProtection(x -> x.headerValue(XXssProtectionHeaderWriter.HeaderValue.ENABLED_MODE_BLOCK))
                .referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                .contentSecurityPolicy(csp -> csp.policyDirectives(COMPATIBLE_CSP))
            );

        // Rate limiting before JWT auth — protects login & OTP endpoints from brute force
        http.addFilterBefore(rateLimitFilter, UsernamePasswordAuthenticationFilter.class);
        http.addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration authConfig) throws Exception {
        return authConfig.getAuthenticationManager();
    }
}
