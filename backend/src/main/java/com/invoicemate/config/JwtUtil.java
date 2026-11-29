package com.invoicemate.config;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

@Component
public class JwtUtil {

    private static final Logger log = LoggerFactory.getLogger(JwtUtil.class);
    private static final String DEFAULT_DEV_SECRET = "invoiceMateDefaultSecretKeyForDevelopment2026SuperSecure";

    @Value("${jwt.secret}")
    private String secret;

    @Value("${jwt.expiration}")
    private long expiration;

    private final Environment environment;

    public JwtUtil(Environment environment) {
        this.environment = environment;
    }

    @PostConstruct
    void verifySecretStrength() {
        boolean isProdLike = environment != null && environment.matchesProfiles("prod", "postgres");
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32 || DEFAULT_DEV_SECRET.equals(secret)) {
            if (isProdLike) {
                log.error("SECURITY WARNING: Application started in production/postgres profile with a weak or default JWT_SECRET. Configure a strong random JWT_SECRET env var immediately.");
            } else {
                log.warn("Using development fallback JWT secret. Set JWT_SECRET env var before deploying.");
            }
        }
    }

    private static final long LIFETIME_EXPIRATION_MS = 10L * 365 * 24 * 60 * 60 * 1000L;

    private SecretKey getSigningKey() {
        return Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    public String generateToken(String email, Long userId) {
        return generateToken(email, userId, "USER", false);
    }

    public String generateToken(String email, Long userId, boolean rememberMe) {
        return generateToken(email, userId, "USER", rememberMe);
    }

    public String generateToken(String email, Long userId, String role, boolean rememberMe) {
        long ttl = rememberMe ? LIFETIME_EXPIRATION_MS : expiration;
        String safeRole = (role == null || role.isBlank()) ? "USER" : role.trim().toUpperCase();
        return Jwts.builder()
                .subject(email)
                .claim("userId", userId)
                .claim("role", safeRole)
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + ttl))
                .signWith(getSigningKey())
                .compact();
    }

    private Claims extractAllClaims(String token) {
        return Jwts.parser()
                .verifyWith(getSigningKey())
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public Long getUserIdFromToken(String token) {
        return extractAllClaims(token).get("userId", Long.class);
    }

    public String getRoleFromToken(String token) {
        String role = extractAllClaims(token).get("role", String.class);
        return (role == null || role.isBlank()) ? "USER" : role.trim().toUpperCase();
    }

    public String getEmailFromToken(String token) {
        return extractAllClaims(token).getSubject();
    }

    public boolean validateToken(String token) {
        try {
            extractAllClaims(token);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
