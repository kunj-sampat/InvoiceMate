package com.invoicemate.controller;

import com.invoicemate.dto.AuthResponse;
import com.invoicemate.dto.LoginRequest;
import com.invoicemate.dto.RegisterRequest;
import com.invoicemate.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    @Value("${linkedin.client-id:${LINKEDIN_CLIENT_ID:}}")
    private String linkedinClientId;

    @Value("${linkedin.client-secret:${LINKEDIN_CLIENT_SECRET:}}")
    private String linkedinClientSecret;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    public AuthResponse register(@Valid @RequestBody RegisterRequest req) {
        return authService.register(req);
    }

    @PostMapping("/register/otp")
    public Map<String, String> requestRegisterOtp(@RequestBody Map<String, String> payload) {
        String email = payload.get("email");
        authService.requestEmailOtp(email, "REGISTER");
        return Map.of("message", "Verification code sent to " + email);
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest req) {
        return authService.login(req);
    }

    @PostMapping("/google")
    public AuthResponse googleLogin(@RequestBody Map<String, String> payload) {
        String credential = payload.get("credential");
        if (credential == null || credential.isBlank()) {
            credential = payload.get("token");
        }
        return authService.loginWithGoogle(credential);
    }

    @PostMapping("/linkedin")
    public AuthResponse linkedinLogin(@RequestBody Map<String, String> payload) {
        String code = payload.get("code");
        String redirectUri = payload.getOrDefault("redirectUri", "http://localhost:8080/oauth-callback.html");
        return authService.loginWithLinkedIn(code, redirectUri, linkedinClientId, linkedinClientSecret);
    }

    @PostMapping("/otp/request")
    public Map<String, String> requestEmailOtp(@RequestBody Map<String, String> payload) {
        String email = payload.get("email");
        authService.requestEmailOtp(email, "LOGIN");
        return Map.of("message", "Verification code sent to " + email);
    }

    @PostMapping("/otp/verify")
    public AuthResponse verifyEmailOtp(@RequestBody Map<String, String> payload) {
        return authService.verifyEmailOtpLogin(
                payload.get("email"),
                payload.get("code"),
                payload.get("fullName"),
                payload.get("businessName")
        );
    }

    @PostMapping("/forgot-password/request")
    public Map<String, String> requestPasswordReset(@RequestBody Map<String, String> payload) {
        String email = payload.get("email");
        authService.requestEmailOtp(email, "RESET_PASSWORD");
        return Map.of("message", "Password reset code sent to " + email);
    }

    @PostMapping("/forgot-password/reset")
    public Map<String, String> resetPassword(@RequestBody Map<String, String> payload) {
        authService.resetPasswordWithOtp(
                payload.get("email"),
                payload.get("code"),
                payload.get("newPassword")
        );
        return Map.of("message", "Password reset successfully! You can now sign in.");
    }
}
