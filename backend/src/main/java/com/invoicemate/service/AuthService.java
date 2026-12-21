package com.invoicemate.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.invoicemate.config.JwtUtil;
import com.invoicemate.config.PasswordPolicy;
import com.invoicemate.dto.AuthResponse;
import com.invoicemate.dto.LoginRequest;
import com.invoicemate.dto.RegisterRequest;
import com.invoicemate.exception.BadRequestException;
import com.invoicemate.exception.UnauthorizedException;
import com.invoicemate.model.EmailOtp;
import com.invoicemate.model.User;
import com.invoicemate.repository.EmailOtpRepository;
import com.invoicemate.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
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
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class AuthService {

    private static final SecureRandom OTP_RANDOM = new SecureRandom();
    private static final int MAX_OTP_ATTEMPTS = 5;
    private static final int OTP_EXPIRY_MINUTES = 5;
    private static final int MAX_LOGIN_ATTEMPTS = 5;
    private static final long LOGIN_LOCKOUT_MS = 5 * 60_000L;
    private static final int MAX_LOGIN_TRACKERS = 5_000;

    // Key: normalized email, Value: [failedCount, lockUntilEpochMs]
    private final ConcurrentHashMap<String, long[]> failedLogins = new ConcurrentHashMap<>();

    @Value("${google.client-id:}")
    private String googleClientId;

    private String googleOAuth2BaseUrl = "https://oauth2.googleapis.com";
    private String googleApiBaseUrl = "https://www.googleapis.com";

    private final UserRepository userRepository;
    private final EmailOtpRepository emailOtpRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final EmailService emailService;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();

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
        String role = user.getRole();
        String token = "USER".equals(role)
                ? jwtUtil.generateToken(user.getEmail(), user.getId(), rememberMe)
                : jwtUtil.generateToken(user.getEmail(), user.getId(), role, rememberMe);
        return new AuthResponse(token, user.getFullName(), user.getEmail(),
                user.getBusinessName(), user.getLogoPath(), user.getSignaturePath(),
                user.getSubscriptionTier(), user.getProExpiryDate());
    }

    /**
     * Enforces strict password rules for newly registered accounts and password resets.
     */
    public void validateNewAccountPassword(String password, String email) {
        PasswordPolicy.validateNewPassword(password, email);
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
        validateAndConsumeOtp(normEmail, req.getOtpCode(), "REGISTER");

        User user = new User();
        user.setFullName(req.getFullName().trim());
        user.setEmail(normEmail);
        if (req.getBusinessName() != null && !req.getBusinessName().isBlank()) {
            user.setBusinessName(req.getBusinessName().trim());
        }
        user.setPassword(passwordEncoder.encode(req.getPassword()));
        user.setRole("USER");
        user.setSubscriptionTier("FREE");
        user.setProExpiryDate(null);
        user = userRepository.save(user);

        dispatchOneTimeWelcomeEmail(user);
        return buildAuthResponse(user, true);
    }

    public AuthResponse login(LoginRequest req) {
        String normEmail = normalizeEmail(req.getEmail());
        long now = System.currentTimeMillis();
        long[] lockInfo = failedLogins.get(normEmail);
        if (lockInfo != null && lockInfo[1] > now) {
            throw new UnauthorizedException("Too many failed sign-in attempts. Please wait a few minutes or reset your password.");
        }

        User user = userRepository.findByEmailIgnoreCase(normEmail).orElse(null);
        if (user == null || !passwordEncoder.matches(req.getPassword(), user.getPassword())) {
            recordFailedLogin(normEmail, now);
            throw new UnauthorizedException("Invalid credentials");
        }

        failedLogins.remove(normEmail);
        return buildAuthResponse(user, req.isRememberMe());
    }

    private void recordFailedLogin(String normEmail, long now) {
        if (normEmail.isEmpty()) return;
        if (failedLogins.size() > MAX_LOGIN_TRACKERS) {
            failedLogins.entrySet().removeIf(e -> e.getValue()[1] > 0 && e.getValue()[1] <= now);
        }
        failedLogins.compute(normEmail, (k, v) -> {
            if (v == null || (v[1] > 0 && v[1] <= now)) {
                return new long[]{1L, 0L};
            }
            long next = v[0] + 1;
            long lockUntil = next >= MAX_LOGIN_ATTEMPTS ? now + LOGIN_LOCKOUT_MS : 0L;
            return new long[]{next, lockUntil};
        });
    }

    @Transactional
    public void requestEmailOtp(String rawEmail, String purpose) {
        String email = normalizeEmail(rawEmail);
        if (email.isEmpty() || !email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) {
            throw new BadRequestException("Please enter a valid email address");
        }

        String normPurpose = "LOGIN";
        if ("RESET_PASSWORD".equalsIgnoreCase(purpose)) {
            normPurpose = "RESET_PASSWORD";
        } else if ("REGISTER".equalsIgnoreCase(purpose)) {
            normPurpose = "REGISTER";
        }

        if ("RESET_PASSWORD".equals(normPurpose) && !userRepository.existsByEmailIgnoreCase(email)) {
            throw new BadRequestException("No account found with this email address");
        }
        if ("REGISTER".equals(normPurpose) && userRepository.existsByEmailIgnoreCase(email)) {
            throw new BadRequestException("An account with this email already exists. Please sign in instead.");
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
            user.setRole("USER");
            user.setSubscriptionTier("FREE");
            user = userRepository.save(user);
            isNewUser = true;
        }

        if (isNewUser) {
            dispatchOneTimeWelcomeEmail(user);
        }

        return buildAuthResponse(user);
    }

    @Transactional
    public void resetPasswordWithOtp(String rawEmail, String rawCode, String newPassword) {
        String email = normalizeEmail(rawEmail);
        validateNewAccountPassword(newPassword, email);
        User user = userRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new BadRequestException("No account found with this email address"));

        validateAndConsumeOtp(email, rawCode, "RESET_PASSWORD");

        user.setPassword(passwordEncoder.encode(newPassword));
        userRepository.save(user);
        failedLogins.remove(email);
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

    static boolean isGoogleJwtIdToken(String token) {
        if (token == null) return false;
        String trimmed = token.trim();
        return trimmed.startsWith("eyJ")
                && trimmed.matches("^[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+$");
    }

    private JsonNode fetchGoogleJson(HttpClient client, String url, String bearerToken) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .GET();
        if (bearerToken != null && !bearerToken.isBlank()) {
            builder.header("Authorization", "Bearer " + bearerToken.trim());
        }
        HttpResponse<String> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new UnauthorizedException("Google authentication failed");
        }
        return objectMapper.readTree(response.body());
    }

    private void verifyGoogleClientAudience(JsonNode tokenInfoNode) {
        if (googleClientId == null || googleClientId.isBlank()) {
            return;
        }
        String expected = googleClientId.trim();
        String aud = tokenInfoNode.path("aud").asText("");
        String azp = tokenInfoNode.path("azp").asText("");
        if (!expected.equals(aud) && !expected.equals(azp)) {
            throw new UnauthorizedException("Google token audience mismatch");
        }
    }

    @Transactional
    public AuthResponse loginWithGoogle(String credential) {
        if (credential == null || credential.isBlank()) {
            throw new BadRequestException("Google credential is required");
        }

        try {
            String trimmedCredential = credential.trim();
            JsonNode profileNode;

            if (isGoogleJwtIdToken(trimmedCredential)) {
                String encodedToken = URLEncoder.encode(trimmedCredential, StandardCharsets.UTF_8);
                profileNode = fetchGoogleJson(httpClient, googleOAuth2BaseUrl + "/tokeninfo?id_token=" + encodedToken, null);
                verifyGoogleClientAudience(profileNode);
            } else {
                String encodedToken = URLEncoder.encode(trimmedCredential, StandardCharsets.UTF_8);
                JsonNode tokenInfo = fetchGoogleJson(httpClient, googleOAuth2BaseUrl + "/tokeninfo?access_token=" + encodedToken, null);
                verifyGoogleClientAudience(tokenInfo);
                profileNode = fetchGoogleJson(httpClient, googleApiBaseUrl + "/oauth2/v3/userinfo", trimmedCredential);
            }

            JsonNode verifiedNode = profileNode.get("email_verified");
            if (verifiedNode == null || !"true".equalsIgnoreCase(verifiedNode.asText())) {
                throw new UnauthorizedException("Google email address is not verified");
            }

            String email = profileNode.has("email") ? profileNode.get("email").asText() : null;
            String name = profileNode.has("name") ? profileNode.get("name").asText() : null;

            if (email == null || email.isBlank()) {
                throw new UnauthorizedException("Unable to retrieve email from Google account");
            }

            // Find existing user or auto-register new user
            String normEmail = normalizeEmail(email);
            boolean[] isNewGoogleUser = {false};
            User user = userRepository.findByEmailIgnoreCase(normEmail).orElseGet(() -> {
                isNewGoogleUser[0] = true;
                User newUser = new User();
                newUser.setEmail(normEmail);
                newUser.setFullName(name != null && !name.isBlank() ? name.trim() : normEmail.split("@")[0]);
                newUser.setPassword(passwordEncoder.encode(UUID.randomUUID().toString()));
                newUser.setRole("USER");
                newUser.setSubscriptionTier("FREE");
                return userRepository.save(newUser);
            });

            if (isNewGoogleUser[0]) {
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

            HttpResponse<String> tokenRes = httpClient.send(tokenReq, HttpResponse.BodyHandlers.ofString());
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

            HttpResponse<String> userRes = httpClient.send(userReq, HttpResponse.BodyHandlers.ofString());
            if (userRes.statusCode() != 200) {
                throw new UnauthorizedException("Failed to fetch LinkedIn profile");
            }

            JsonNode userNode = objectMapper.readTree(userRes.body());
            String email = userNode.has("email") ? userNode.get("email").asText() : null;
            String name = userNode.has("name") ? userNode.get("name").asText() : null;

            if (email == null || email.isBlank()) {
                throw new UnauthorizedException("Unable to retrieve email from LinkedIn profile");
            }

            boolean[] isNewLinkedInUser = {false};
            User user = userRepository.findByEmailIgnoreCase(email).orElseGet(() -> {
                isNewLinkedInUser[0] = true;
                User newUser = new User();
                newUser.setEmail(normalizeEmail(email));
                newUser.setFullName(name != null && !name.isBlank() ? name : email.split("@")[0]);
                newUser.setPassword(passwordEncoder.encode(UUID.randomUUID().toString()));
                newUser.setRole("USER");
                newUser.setSubscriptionTier("FREE");
                return userRepository.save(newUser);
            });

            if (isNewLinkedInUser[0]) {
                dispatchOneTimeWelcomeEmail(user);
            }

            String token = jwtUtil.generateToken(user.getEmail(), user.getId());
            return new AuthResponse(token, user.getFullName(), user.getEmail(), user.getBusinessName(), user.getLogoPath(), user.getSignaturePath(), user.getSubscriptionTier(), user.getProExpiryDate());

        } catch (UnauthorizedException | BadRequestException e) {
            throw e;
        } catch (Exception e) {
            throw new BadRequestException("LinkedIn login failed: " + e.getMessage());
        }
    }
}
