package com.invoicemate.config;

import com.invoicemate.exception.BadRequestException;

import java.util.Locale;
import java.util.Set;

/**
 * Shared password strength and blocklist validation across registration,
 * password reset, and authenticated password updates.
 */
public final class PasswordPolicy {

    private static final Set<String> COMMON_WEAK_PASSWORDS = Set.of(
            "12345678", "123456789", "1234567890", "87654321",
            "password", "password1", "password12", "password123", "passw0rd", "p@ssword1",
            "qwerty123", "qwerty1234", "qwertyui", "qwertyuiop",
            "abc12345", "welcome1", "welcome123", "admin123", "admin1234",
            "letmein1", "letmein123", "iloveyou1", "changeme1", "test1234",
            "invoicemate", "invoicemate1", "invoicemate123", "00000000", "11111111"
    );

    private PasswordPolicy() {}

    public static void validateNewPassword(String password, String email) {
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

        String normEmail = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        if (!normEmail.isEmpty()) {
            String localPart = normEmail.contains("@") ? normEmail.substring(0, normEmail.indexOf('@')) : normEmail;
            if (lowerPass.equals(normEmail) || lowerPass.contains(normEmail)
                    || (localPart.length() >= 4 && lowerPass.equals(localPart))) {
                throw new BadRequestException("Password cannot match your email address.");
            }
        }
    }
}
