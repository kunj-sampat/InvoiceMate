package com.invoicemate.controller;

import com.invoicemate.dto.SettingsRequest;
import com.invoicemate.dto.SettingsResponse;
import com.invoicemate.model.User;
import com.invoicemate.service.UserService;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/settings")
public class SettingsController {

    private final UserService userService;

    public SettingsController(UserService userService) {
        this.userService = userService;
    }

    private Long getUserId() {
        return (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
    }

    @GetMapping
    public SettingsResponse getSettings() {
        User user = userService.getUserById(getUserId());
        return SettingsResponse.from(user);
    }


    @PutMapping("/profile")
    public SettingsResponse updateProfile(@Valid @RequestBody SettingsRequest req) {
        return SettingsResponse.from(userService.updateSettings(getUserId(), req));
    }

    @PutMapping("/invoice")
    public SettingsResponse updateInvoiceSettings(@Valid @RequestBody SettingsRequest req) {
        return SettingsResponse.from(userService.updateSettings(getUserId(), req));
    }

    @PutMapping("/appearance")
    public SettingsResponse updateAppearance(@Valid @RequestBody SettingsRequest req) {
        return SettingsResponse.from(userService.updateSettings(getUserId(), req));
    }

    @PostMapping("/logo")
    public String uploadLogo(@RequestParam("file") MultipartFile file) {
        return userService.saveLogo(getUserId(), file);
    }

    @DeleteMapping("/logo")
    public java.util.Map<String, String> deleteLogo() {
        userService.deleteLogo(getUserId());
        return java.util.Map.of("message", "Logo removed successfully");
    }

    @PostMapping("/signature")
    public String uploadSignature(@RequestParam("file") MultipartFile file) {
        return userService.saveSignature(getUserId(), file);
    }

    @DeleteMapping("/signature")
    public java.util.Map<String, String> deleteSignature() {
        userService.deleteSignature(getUserId());
        return java.util.Map.of("message", "Signature removed successfully");
    }

    @DeleteMapping("/account")
    public java.util.Map<String, String> deleteAccount() {
        userService.deleteAccount(getUserId());
        return java.util.Map.of("message", "Account and all workspace data permanently deleted");
    }

    @PutMapping("/password")
    public java.util.Map<String, String> changePassword(@jakarta.validation.Valid @RequestBody com.invoicemate.dto.ChangePasswordRequest req) {
        userService.changePassword(getUserId(), req);
        return java.util.Map.of("message", "Password updated successfully. Please use your new password next time you sign in.");
    }
}
