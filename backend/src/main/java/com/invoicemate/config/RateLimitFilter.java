package com.invoicemate.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;

/**
 * IP-based sliding-window rate limiter.
 *
 * Limits:
 *  - /api/auth/**  -> 5 requests per 60 seconds per IP  -> 429 Too Many Requests
 *  - /api/**       -> 120 requests per 60 seconds per IP -> 429 Too Many Requests
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final int AUTH_LIMIT = 5;
    private static final int API_LIMIT = 120;
    private static final long WINDOW_MS = 60_000L;
    private static final int MAX_TRACKED_BUCKETS = 5_000;

    // Key: "IP:path-bucket", Value: [count, windowStartMs]
    private final ConcurrentHashMap<String, long[]> counters = new ConcurrentHashMap<>();

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {

        String path = request.getRequestURI();
        String ip = getClientIp(request);

        if (path.startsWith("/api/")) {
            boolean isAuth = path.startsWith("/api/auth/");
            int limit = isAuth ? AUTH_LIMIT : API_LIMIT;
            String bucket = ip + ":" + (isAuth ? "auth" : "api");

            if (!isAllowed(bucket, limit)) {
                response.setStatus(429);
                response.setContentType("application/json");
                response.setHeader("Retry-After", "60");
                response.setHeader("X-RateLimit-Limit", String.valueOf(limit));
                response.getWriter().write(
                    "{\"status\":429,\"error\":\"Too Many Requests\"," +
                    "\"message\":\"Rate limit exceeded. Please slow down.\"}");
                return;
            }
        }

        filterChain.doFilter(request, response);
    }

    /** Sliding-window counter — returns true if request is within limit. */
    private boolean isAllowed(String bucket, int limit) {
        long now = System.currentTimeMillis();
        if (counters.size() > MAX_TRACKED_BUCKETS) {
            counters.entrySet().removeIf(entry -> now - entry.getValue()[1] > WINDOW_MS);
        }
        long[] slot = counters.compute(bucket, (k, v) -> {
            if (v == null || now - v[1] > WINDOW_MS) {
                return new long[]{1L, now};
            }
            v[0]++;
            return v;
        });
        return slot[0] <= limit;
    }

    private String getClientIp(HttpServletRequest request) {
        String xForwardedFor = request.getHeader("X-Forwarded-For");
        if (xForwardedFor != null && !xForwardedFor.isBlank()) {
            return xForwardedFor.split(",")[0].trim();
        }
        String xRealIp = request.getHeader("X-Real-IP");
        if (xRealIp != null && !xRealIp.isBlank()) {
            return xRealIp.trim();
        }
        return request.getRemoteAddr();
    }
}
