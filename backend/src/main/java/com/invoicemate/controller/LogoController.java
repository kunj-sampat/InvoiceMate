package com.invoicemate.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Serves uploaded business logos safely from outside the public frontend root,
 * enforcing strict filename allowlists and nosniff/CSP headers to block active script execution.
 */
@RestController
public class LogoController {

    private static final Pattern SAFE_LOGO_NAME = Pattern.compile("^[a-zA-Z0-9._-]+\\.(png|jpg|jpeg|webp)$");

    @Value("${app.upload-dir:uploads}")
    private String uploadDir = "uploads";

    @GetMapping("/uploads/logos/{filename:.+}")
    public ResponseEntity<byte[]> getLogo(@PathVariable String filename) {
        if (filename == null || filename.contains("..") || !SAFE_LOGO_NAME.matcher(filename).matches()) {
            return ResponseEntity.notFound().build();
        }

        Path logoRoot = Paths.get(uploadDir != null ? uploadDir : "uploads", "logos").toAbsolutePath().normalize();
        Path resolved = logoRoot.resolve(filename).normalize();
        if (!resolved.startsWith(logoRoot) || !Files.isRegularFile(resolved)) {
            return ResponseEntity.notFound().build();
        }

        String lower = filename.toLowerCase(Locale.ROOT);
        MediaType mediaType = MediaType.IMAGE_PNG;
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
            mediaType = MediaType.IMAGE_JPEG;
        } else if (lower.endsWith(".webp")) {
            mediaType = MediaType.parseMediaType("image/webp");
        }

        try {
            byte[] bytes = Files.readAllBytes(resolved);
            return ResponseEntity.ok()
                    .contentType(mediaType)
                    .cacheControl(CacheControl.maxAge(1, TimeUnit.DAYS).cachePublic())
                    .header("X-Content-Type-Options", "nosniff")
                    .header("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'")
                    .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + filename + "\"")
                    .body(bytes);
        } catch (IOException e) {
            return ResponseEntity.notFound().build();
        }
    }
}
