package com.invoicemate.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping("/api/public")
public class HealthController {

    @Value("${google.client-id:${GOOGLE_CLIENT_ID:}}")
    private String googleClientId;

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
}
