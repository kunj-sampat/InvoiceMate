package com.invoicemate.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.invoicemate.config.JwtUtil;
import com.invoicemate.dto.AuthResponse;
import com.invoicemate.dto.LoginRequest;
import com.invoicemate.dto.RegisterRequest;
import com.invoicemate.exception.BadRequestException;
import com.invoicemate.exception.UnauthorizedException;
import com.invoicemate.model.EmailOtp;
import com.invoicemate.model.User;
import com.invoicemate.repository.EmailOtpRepository;
import com.invoicemate.repository.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class AuthService {

    private static final SecureRandom OTP_RANDOM = new SecureRandom();
    private static final int MAX_OTP_ATTEMPTS = 5;
    private static final int OTP_EXPIRY_MINUTES = 10;
    private static final Set<String> COMMON_WEAK_PASSWORDS = Set.of(
            "12345678", "123456789", "1234567890", "87654321",
            "password", "password1", "password12", "password123", "passw0rd", "p@ssword1",
            "qwerty123", "qwerty1234", "qwertyui", "qwertyuiop",
            "abc12345", "welcome1", "welcome123", "admin123", "admin1234",
            "letmein1", "letmein123", "iloveyou1", "changeme1", "test1234",
            "invoicemate", "invoicemate1", "invoicemate123", "00000000", "11111111"
    );

    private final UserRepository userRepository;
    private final EmailOtpRepository emailOtpRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final EmailService emailService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public AuthService(UserRepository userRepository, EmailOtpRepository emailOtpRepository,
                       PasswordEncoder passwordEncoder, JwtUtil jwtUtil, EmailService emailService) {
        this.userRepository = userRepository;
        this.emailOtpRepository = emailOtpRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
        this.emailService = emailService;
    }

    private String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    private void dispatchOneTimeWelcomeEmail(User user) {
        if (user == null || user.isWelcomeEmailSent()) {
            return;
        }
        user.setWelcomeEmailSent(true);
        userRepository.save(user);
        emailService.sendWelcomeEmail(user.getEmail(), user.getFullName(), user.getBusinessName());
    }

    private AuthResponse buildAuthResponse(User user) {
        return buildAuthResponse(user, false);
    }

    private AuthResponse buildAuthResponse(User user, boolean rememberMe) {
        String token = jwtUtil.generateToken(user.getEmail(), user.getId(), rememberMe);
        return new AuthResponse(token, user.getFullName(), user.getEmail(),
                user.getBusinessName(), user.getLogoPath(),
                user.getSubscriptionTier(), user.getProExpiryDate());
    }

    /**
     * Enforces strict password rules for newly registered accounts only.
     */
    public void validateNewAccountPassword(String password, String email) {
        if (password == null || password.length() < 8 || password.length() > 64) {
            throw new BadRequestException("Password must be between 8 and 64 characters.");
        }
        boolean hasUpper = false;
        boolean hasLower = false;
        boolean hasDigit = false;
        for (int i = 0; i < password.length(); i++) {
            char ch = password.charAt(i);
            if (Character.isUpperCase(ch)) hasUpper = true;
            else if (Character.isLowerCase(ch)) hasLower = true;
            else if (Character.isDigit(ch)) hasDigit = true;
        }
        if (!hasUpper || !hasLower) {
            throw new BadRequestException("Password must include at least 1 uppercase letter and 1 lowercase letter.");
        }
        if (!hasDigit) {
            throw new BadRequestException("Password must include at least 1 number.");
        }

        String lowerPass = password.trim().toLowerCase(Locale.ROOT);
        if (COMMON_WEAK_PASSWORDS.contains(lowerPass) || password.chars().distinct().count() <= 2) {
            throw new BadRequestException("Please choose a stronger password — common weak passwords are not allowed.");
        }

        String normEmail = normalizeEmail(email);
        if (!normEmail.isEmpty()) {
            String localPart = normEmail.contains("@") ? normEmail.substring(0, normEmail.indexOf('@')) : normEmail;
            if (lowerPass.equals(normEmail) || lowerPass.contains(normEmail)
                    || (localPart.length() >= 4 && lowerPass.equals(localPart))) {
                throw new BadRequestException("Password cannot match your email address.");
            }
        }
    }

    @Transactional
    public AuthResponse register(RegisterRequest req) {
        if (req.getConfirmPassword() != null && !req.getPassword().equals(req.getConfirmPassword())) {
            throw new BadRequestException("Passwords do not match");
        }
        String normEmail = normalizeEmail(req.getEmail());
        validateNewAccountPassword(req.getPassword(), normEmail);
        if (userRepository.existsByEmailIgnoreCase(normEmail)) {
            throw new BadRequestException("Email already taken");
        }
        User user = new User();
        user.setFullName(req.getFullName().trim());
        user.setEmail(normEmail);
        if (req.getBusinessName() != null && !req.getBusinessName().isBlank()) {
            user.setBusinessName(req.getBusinessName().trim());
        }
        user.setPassword(passwordEncoder.encode(req.getPassword()));
        user.setSubscriptionTier("FREE");
        user.setProExpiryDate(null);
        user = userRepository.save(user);

        dispatchOneTimeWelcomeEmail(user);
        return buildAuthResponse(user, true);
    }

    public AuthResponse login(LoginRequest req) {
        String normEmail = normalizeEmail(req.getEmail());
        User user = userRepository.findByEmailIgnoreCase(normEmail)
                .orElseThrow(() -> new UnauthorizedException("Invalid credentials"));
        
        if (!passwordEncoder.matches(req.getPassword(), user.getPassword())) {
            throw new UnauthorizedException("Invalid credentials");
        }
        
        return buildAuthResponse(user, req.isRememberMe());
    }

    @Transactional
    public void requestEmailOtp(String rawEmail, String purpose) {
        String email = normalizeEmail(rawEmail);
        if (email.isEmpty() || !email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) {
            throw new BadRequestException("Please enter a valid email address");
        }

        String normPurpose = "RESET_PASSWORD".equalsIgnoreCase(purpose) ? "RESET_PASSWORD" : "LOGIN";
        if ("RESET_PASSWORD".equals(normPurpose) && !userRepository.existsByEmailIgnoreCase(email)) {
            throw new BadRequestException("No account found with this email address");
        }

        Optional<EmailOtp> existing = emailOtpRepository
                .findTopByEmailIgnoreCaseAndPurposeAndUsedFalseOrderByCreatedAtDesc(email, normPurpose);
        if (existing.isPresent() && existing.get().getCreatedAt() != null
                && existing.get().getCreatedAt().isAfter(LocalDateTime.now().minusSeconds(25))) {
            throw new BadRequestException("Please wait a few seconds before requesting another code");
        }

        emailOtpRepository.invalidatePendingOtps(email, normPurpose);

        String code = String.format("%06d", OTP_RANDOM.nextInt(1_000_000));
        EmailOtp otp = new EmailOtp();
        otp.setEmail(email);
        otp.setPurpose(normPurpose);
        otp.setCodeHash(passwordEncoder.encode(code));
        otp.setCreatedAt(LocalDateTime.now());
        otp.setExpiresAt(LocalDateTime.now().plusMinutes(OTP_EXPIRY_MINUTES));
        otp.setAttempts(0);
        otp.setUsed(false);
        emailOtpRepository.save(otp);

        emailService.sendOtpEmail(email, code, normPurpose);
    }

    @Transactional
    public AuthResponse verifyEmailOtpLogin(String rawEmail, String rawCode, String fullName, String businessName) {
        String email = normalizeEmail(rawEmail);
        validateAndConsumeOtp(email, rawCode, "LOGIN");

        Optional<User> existingOpt = userRepository.findByEmailIgnoreCase(email);
        User user;
        boolean isNewUser = false;
        if (existingOpt.isPresent()) {
            user = existingOpt.get();
        } else {
            user = new User();
            user.setEmail(email);
            user.setFullName(fullName != null && !fullName.isBlank() ? fullName.trim() : email.split("@")[0]);
            if (businessName != null && !businessName.isBlank()) {
                user.setBusinessName(businessName.trim());
            }
            user.setPassword(passwordEncoder.encode(UUID.randomUUID().toString()));
            user.setSubscriptionTier("FREE");
            user = userRepository.save(user);
            isNewUser = true;
        }

        if (isNewUser || !user.isWelcomeEmailSent()) {
            dispatchOneTimeWelcomeEmail(user);
        }

        return buildAuthResponse(user);
    }

    @Transactional
    public void resetPasswordWithOtp(String rawEmail, String rawCode, String newPassword) {
        String email = normalizeEmail(rawEmail);
        if (newPassword == null || newPassword.length() < 6) {
            throw new BadRequestException("New password must be at least 6 characters");
        }
        User user = userRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new BadRequestException("No account found with this email address"));

        validateAndConsumeOtp(email, rawCode, "RESET_PASSWORD");

        user.setPassword(passwordEncoder.encode(newPassword));
        userRepository.save(user);
    }

    private void validateAndConsumeOtp(String email, String rawCode, String purpose) {
        if (email.isEmpty()) {
            throw new BadRequestException("Email address is required");
        }
        String code = rawCode != null ? rawCode.trim() : "";
        if (!code.matches("\\d{6}")) {
            throw new BadRequestException("Please enter a valid 6-digit verification code");
        }

        EmailOtp otp = emailOtpRepository
                .findTopByEmailIgnoreCaseAndPurposeAndUsedFalseOrderByCreatedAtDesc(email, purpose)
                .orElseThrow(() -> new UnauthorizedException("Invalid or expired verification code. Please request a new code."));

        if (otp.getExpiresAt() == null || otp.getExpiresAt().isBefore(LocalDateTime.now())) {
            otp.setUsed(true);
            emailOtpRepository.save(otp);
            throw new UnauthorizedException("Verification code has expired. Please request a new code.");
        }

        if (otp.getAttempts() >= MAX_OTP_ATTEMPTS) {
            otp.setUsed(true);
            emailOtpRepository.save(otp);
            throw new UnauthorizedException("Too many incorrect attempts. Please request a new verification code.");
        }

        if (!passwordEncoder.matches(code, otp.getCodeHash())) {
            otp.setAttempts(otp.getAttempts() + 1);
            if (otp.getAttempts() >= MAX_OTP_ATTEMPTS) {
                otp.setUsed(true);
            }
            emailOtpRepository.save(otp);
            throw new UnauthorizedException("Incorrect verification code");
        }

        otp.setUsed(true);
        emailOtpRepository.save(otp);
    }

    @Transactional
    public AuthResponse loginWithGoogle(String credential) {
        if (credential == null || credential.isBlank()) {
            throw new BadRequestException("Google credential is required");
        }

        try {
            HttpClient client = HttpClient.newHttpClient();
            HttpRequest request;

            // If JWT ID token (3 parts separated by dots) or access token
            if (credential.contains(".")) {
                request = HttpRequest.newBuilder()
                        .uri(URI.create("https://oauth2.googleapis.com/tokeninfo?id_token=" + credential))
                        .GET()
                        .build();
            } else {
                request = HttpRequest.newBuilder()
                        .uri(URI.create("https://www.googleapis.com/oauth2/v3/userinfo"))
                        .header("Authorization", "Bearer " + credential)
                        .GET()
                        .build();
            }

            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new UnauthorizedException("Google authentication failed: " + response.body());
            }

            JsonNode node = objectMapper.readTree(response.body());
            String email = node.has("email") ? node.get("email").asText() : null;
            String name = node.has("name") ? node.get("name").asText() : null;

            if (email == null || email.isBlank()) {
                throw new UnauthorizedException("Unable to retrieve email from Google account");
            }

            // Find existing user or auto-register new user
            String normEmail = normalizeEmail(email);
            User user = userRepository.findByEmailIgnoreCase(normEmail).orElseGet(() -> {
                User newUser = new User();
                newUser.setEmail(normEmail);
                newUser.setFullName(name != null && !name.isBlank() ? name.trim() : normEmail.split("@")[0]);
                newUser.setPassword(passwordEncoder.encode(UUID.randomUUID().toString()));
                newUser.setSubscriptionTier("FREE");
                return userRepository.save(newUser);
            });

            if (!user.isWelcomeEmailSent()) {
                dispatchOneTimeWelcomeEmail(user);
            }

            return buildAuthResponse(user);

        } catch (UnauthorizedException | BadRequestException e) {
            throw e;
        } catch (Exception e) {
            throw new BadRequestException("Google login failed: " + e.getMessage());
        }
    }

    @Transactional
    public AuthResponse loginWithLinkedIn(String code, String redirectUri, String clientId, String clientSecret) {
        if (code == null || code.isBlank()) {
            throw new BadRequestException("LinkedIn authorization code is required");
        }
        if (clientId == null || clientId.isBlank() || clientSecret == null || clientSecret.isBlank()) {
            throw new BadRequestException("LinkedIn integration is not configured yet on this server");
        }

        try {
            HttpClient client = HttpClient.newHttpClient();
            String formBody = "grant_type=authorization_code" +
                    "&code=" + URLEncoder.encode(code, StandardCharsets.UTF_8) +
                    "&redirect_uri=" + URLEncoder.encode(redirectUri, StandardCharsets.UTF_8) +
                    "&client_id=" + URLEncoder.encode(clientId, StandardCharsets.UTF_8) +
                    "&client_secret=" + URLEncoder.encode(clientSecret, StandardCharsets.UTF_8);

            HttpRequest tokenReq = HttpRequest.newBuilder()
                    .uri(URI.create("https://www.linkedin.com/oauth/v2/accessToken"))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(formBody))
                    .build();

            HttpResponse<String> tokenRes = client.send(tokenReq, HttpResponse.BodyHandlers.ofString());
            if (tokenRes.statusCode() != 200) {
                throw new UnauthorizedException("LinkedIn token exchange failed: " + tokenRes.body());
            }

            JsonNode tokenNode = objectMapper.readTree(tokenRes.body());
            String accessToken = tokenNode.get("access_token").asText();

            HttpRequest userReq = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.linkedin.com/v2/userinfo"))
                    .header("Authorization", "Bearer " + accessToken)
                    .GET()
                    .build();

            HttpResponse<String> userRes = client.send(userReq, HttpResponse.BodyHandlers.ofString());
            if (userRes.statusCode() != 200) {
                throw new UnauthorizedException("Failed to fetch LinkedIn profile");
            }

            JsonNode userNode = objectMapper.readTree(userRes.body());
            String email = userNode.has("email") ? userNode.get("email").asText() : null;
            String name = userNode.has("name") ? userNode.get("name").asText() : null;

            if (email == null || email.isBlank()) {
                throw new UnauthorizedException("Unable to retrieve email from LinkedIn profile");
            }

            User user = userRepository.findByEmail(email).orElseGet(() -> {
                User newUser = new User();
                newUser.setEmail(email);
                newUser.setFullName(name != null && !name.isBlank() ? name : email.split("@")[0]);
                newUser.setPassword(passwordEncoder.encode(UUID.randomUUID().toString()));
                User saved = userRepository.save(newUser);
                emailService.sendWelcomeEmail(saved.getEmail(), saved.getFullName());
                return saved;
            });

            String token = jwtUtil.generateToken(user.getEmail(), user.getId());
            return new AuthResponse(token, user.getFullName(), user.getEmail(), user.getBusinessName(), user.getLogoPath(), user.getSubscriptionTier(), user.getProExpiryDate());

        } catch (UnauthorizedException | BadRequestException e) {
            throw e;
        } catch (Exception e) {
            throw new BadRequestException("LinkedIn login failed: " + e.getMessage());
        }
    }
}
