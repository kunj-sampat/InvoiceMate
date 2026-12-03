package com.invoicemate.service;

import com.invoicemate.config.JwtUtil;
import com.invoicemate.dto.AuthResponse;
import com.invoicemate.dto.RegisterRequest;
import com.invoicemate.exception.UnauthorizedException;
import com.invoicemate.model.EmailOtp;
import com.invoicemate.model.User;
import com.invoicemate.repository.EmailOtpRepository;
import com.invoicemate.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthOtpAndWelcomeTest {

    @Mock private UserRepository userRepository;
    @Mock private EmailOtpRepository emailOtpRepository;
    @Mock private JwtUtil jwtUtil;
    @Mock private EmailService emailService;

    private final PasswordEncoder realEncoder = new BCryptPasswordEncoder();

    private AuthService buildService() {
        return new AuthService(userRepository, emailOtpRepository, realEncoder, jwtUtil, emailService);
    }

    @Test
    void registerRequiresValidRegisterOtpAndSendsOneTimeWelcomeEmail() {
        AuthService authService = buildService();
        RegisterRequest req = new RegisterRequest();
        req.setFullName("Kunj Sampat");
        req.setEmail("Kunj@Example.com");
        req.setBusinessName("K.D Caterers");
        req.setPassword("Secret@123");
        req.setConfirmPassword("Secret@123");

        when(userRepository.existsByEmailIgnoreCase("kunj@example.com")).thenReturn(false);

        // 1. Attempting to register without a valid email OTP is rejected (blocks hijacking someone else's email)
        assertThrows(com.invoicemate.exception.BadRequestException.class, () -> authService.register(req));
        verify(userRepository, never()).save(any(User.class));

        // 2. Request a REGISTER OTP for the email
        when(emailOtpRepository.findTopByEmailIgnoreCaseAndPurposeAndUsedFalseOrderByCreatedAtDesc("kunj@example.com", "REGISTER"))
                .thenReturn(Optional.empty());
        authService.requestEmailOtp("Kunj@Example.com", "REGISTER");

        ArgumentCaptor<String> codeCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendOtpEmail(eq("kunj@example.com"), codeCaptor.capture(), eq("REGISTER"));
        String code = codeCaptor.getValue();

        EmailOtp regOtp = new EmailOtp();
        regOtp.setEmail("kunj@example.com");
        regOtp.setPurpose("REGISTER");
        regOtp.setCodeHash(realEncoder.encode(code));
        regOtp.setExpiresAt(LocalDateTime.now().plusMinutes(5));
        when(emailOtpRepository.findTopByEmailIgnoreCaseAndPurposeAndUsedFalseOrderByCreatedAtDesc("kunj@example.com", "REGISTER"))
                .thenReturn(Optional.of(regOtp));

        // 3. Wrong OTP fails
        req.setOtpCode("000000".equals(code) ? "111111" : "000000");
        assertThrows(UnauthorizedException.class, () -> authService.register(req));
        verify(userRepository, never()).save(any(User.class));

        // 4. Valid OTP completes workspace creation & sends one-time welcome email
        req.setOtpCode(code);
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            if (u.getId() == null) u.setId(10L);
            return u;
        });
        when(jwtUtil.generateToken("kunj@example.com", 10L, true)).thenReturn("jwt-token");

        AuthResponse res = authService.register(req);

        assertEquals("jwt-token", res.getToken());
        assertTrue(regOtp.isUsed());
        verify(emailService, times(1)).sendWelcomeEmail("kunj@example.com", "Kunj Sampat", "K.D Caterers");

        // 5. Requesting REGISTER OTP for an already-registered email is blocked
        when(userRepository.existsByEmailIgnoreCase("taken@example.com")).thenReturn(true);
        assertThrows(com.invoicemate.exception.BadRequestException.class,
                () -> authService.requestEmailOtp("taken@example.com", "REGISTER"));
    }

    @Test
    void emailOtpSignInSendsWelcomeOnlyOnFirstRegistrationNotRepeatLogin() {
        AuthService authService = buildService();

        when(emailOtpRepository.findTopByEmailIgnoreCaseAndPurposeAndUsedFalseOrderByCreatedAtDesc("new@biz.in", "LOGIN"))
                .thenReturn(Optional.empty());
        authService.requestEmailOtp("new@biz.in", "LOGIN");

        ArgumentCaptor<String> codeCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendOtpEmail(eq("new@biz.in"), codeCaptor.capture(), eq("LOGIN"));
        String code = codeCaptor.getValue();
        assertTrue(code.matches("\\d{6}"));

        EmailOtp storedOtp = new EmailOtp();
        storedOtp.setEmail("new@biz.in");
        storedOtp.setPurpose("LOGIN");
        storedOtp.setCodeHash(realEncoder.encode(code));
        storedOtp.setExpiresAt(LocalDateTime.now().plusMinutes(10));
        storedOtp.setUsed(false);

        when(emailOtpRepository.findTopByEmailIgnoreCaseAndPurposeAndUsedFalseOrderByCreatedAtDesc("new@biz.in", "LOGIN"))
                .thenReturn(Optional.of(storedOtp));
        when(userRepository.findByEmailIgnoreCase("new@biz.in")).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            if (u.getId() == null) u.setId(77L);
            return u;
        });
        when(jwtUtil.generateToken("new@biz.in", 77L, false)).thenReturn("otp-jwt-1");

        AuthResponse firstRes = authService.verifyEmailOtpLogin("new@biz.in", code, "New Founder", "New Biz");
        assertEquals("otp-jwt-1", firstRes.getToken());
        verify(emailService, times(1)).sendWelcomeEmail("new@biz.in", "New Founder", "New Biz");

        // Second OTP login by same user where welcomeEmailSent == true must NOT resend welcome email
        User existing = new User();
        existing.setId(77L);
        existing.setEmail("new@biz.in");
        existing.setFullName("New Founder");
        existing.setWelcomeEmailSent(true);

        EmailOtp secondOtp = new EmailOtp();
        secondOtp.setEmail("new@biz.in");
        secondOtp.setPurpose("LOGIN");
        secondOtp.setCodeHash(realEncoder.encode("654321"));
        secondOtp.setExpiresAt(LocalDateTime.now().plusMinutes(10));
        when(emailOtpRepository.findTopByEmailIgnoreCaseAndPurposeAndUsedFalseOrderByCreatedAtDesc("new@biz.in", "LOGIN"))
                .thenReturn(Optional.of(secondOtp));
        when(userRepository.findByEmailIgnoreCase("new@biz.in")).thenReturn(Optional.of(existing));

        authService.verifyEmailOtpLogin("new@biz.in", "654321", null, null);
        verify(emailService, times(1)).sendWelcomeEmail(anyString(), anyString(), any());
    }

    @Test
    void forgotPasswordResetsPasswordWithValidOtpAndRejectsWrongCode() {
        AuthService authService = buildService();
        User user = new User();
        user.setId(5L);
        user.setEmail("user@test.in");
        user.setPassword(realEncoder.encode("oldPass123"));

        EmailOtp resetOtp = new EmailOtp();
        resetOtp.setEmail("user@test.in");
        resetOtp.setPurpose("RESET_PASSWORD");
        resetOtp.setCodeHash(realEncoder.encode("112233"));
        resetOtp.setExpiresAt(LocalDateTime.now().plusMinutes(10));

        when(userRepository.findByEmailIgnoreCase("user@test.in")).thenReturn(Optional.of(user));
        when(emailOtpRepository.findTopByEmailIgnoreCaseAndPurposeAndUsedFalseOrderByCreatedAtDesc("user@test.in", "RESET_PASSWORD"))
                .thenReturn(Optional.of(resetOtp));

        assertThrows(UnauthorizedException.class,
                () -> authService.resetPasswordWithOtp("user@test.in", "999999", "newPass123"));
        assertEquals(1, resetOtp.getAttempts());

        authService.resetPasswordWithOtp("user@test.in", "112233", "newPass123");
        assertTrue(realEncoder.matches("newPass123", user.getPassword()));
        assertTrue(resetOtp.isUsed());
    }

    @Test
    void newAccountPasswordRulesEnforcedStrictlyWhileLegacyLoginsWork() {
        AuthService authService = buildService();

        // Reject too short (<8), missing upper/lower, missing number, weak, or matching email
        assertThrows(com.invoicemate.exception.BadRequestException.class,
                () -> authService.validateNewAccountPassword("Ab1", "u@test.in"));
        assertThrows(com.invoicemate.exception.BadRequestException.class,
                () -> authService.validateNewAccountPassword("A".repeat(65) + "a1", "u@test.in"));
        assertThrows(com.invoicemate.exception.BadRequestException.class,
                () -> authService.validateNewAccountPassword("lowercase123", "u@test.in"));
        assertThrows(com.invoicemate.exception.BadRequestException.class,
                () -> authService.validateNewAccountPassword("UPPERCASE123", "u@test.in"));
        assertThrows(com.invoicemate.exception.BadRequestException.class,
                () -> authService.validateNewAccountPassword("NoNumbersHere", "u@test.in"));
        assertThrows(com.invoicemate.exception.BadRequestException.class,
                () -> authService.validateNewAccountPassword("Qwerty123", "u@test.in"));
        assertThrows(com.invoicemate.exception.BadRequestException.class,
                () -> authService.validateNewAccountPassword("Password123", "u@test.in"));
        assertThrows(com.invoicemate.exception.BadRequestException.class,
                () -> authService.validateNewAccountPassword("12345678", "u@test.in"));
        assertThrows(com.invoicemate.exception.BadRequestException.class,
                () -> authService.validateNewAccountPassword("Kunj@Example1.com", "Kunj@Example1.com"));

        // Accept valid strong password (with spaces/specials optional)
        assertDoesNotThrow(() -> authService.validateNewAccountPassword("My Safe Pass 99", "kunj@biz.in"));
        assertDoesNotThrow(() -> authService.validateNewAccountPassword("AlphaBeta9", "kunj@biz.in"));

        // Existing legacy account with old password (e.g., 6 chars lowercase) still logs in cleanly with rememberMe=true
        User legacy = new User();
        legacy.setId(9L);
        legacy.setEmail("legacy@biz.in");
        legacy.setFullName("Legacy User");
        legacy.setPassword(realEncoder.encode("secret"));
        when(userRepository.findByEmailIgnoreCase("legacy@biz.in")).thenReturn(Optional.of(legacy));
        when(jwtUtil.generateToken("legacy@biz.in", 9L, true)).thenReturn("lifetime-jwt");

        com.invoicemate.dto.LoginRequest loginReq = new com.invoicemate.dto.LoginRequest();
        loginReq.setEmail("legacy@biz.in");
        loginReq.setPassword("secret");
        loginReq.setRememberMe(true);
        assertEquals("lifetime-jwt", authService.login(loginReq).getToken());
    }
}
