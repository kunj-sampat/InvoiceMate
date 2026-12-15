package com.invoicemate.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;
import java.util.regex.Pattern;

@RestController
@RequestMapping("/api/public")
public class HealthController {

    private static final Pattern SAFE_GA_ID = Pattern.compile("^G-[A-Z0-9]{4,20}$");

    @Value("${google.client-id:${GOOGLE_CLIENT_ID:}}")
    private String googleClientId;

    @Value("${ga.measurement-id:${GA_MEASUREMENT_ID:${GA4_MEASUREMENT_ID:}}}")
    private String gaMeasurementId;

    @GetMapping("/health")
    public Map<String, Object> health() {
        return Map.of(
                "status", "UP",
                "app", "InvoiceMate",
                "timestamp", Instant.now().toString()
        );
    }

    @GetMapping("/auth-config")
    public Map<String, String> authConfig() {
        return Map.of("googleClientId", googleClientId != null ? googleClientId.trim() : "");
    }

    @GetMapping("/analytics-config")
    public Map<String, String> analyticsConfig() {
        String id = gaMeasurementId != null ? gaMeasurementId.trim() : "";
        String safeId = SAFE_GA_ID.matcher(id).matches() ? id : "";
        return Map.of("measurementId", safeId);
    }
}
