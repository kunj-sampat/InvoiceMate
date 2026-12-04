package com.invoicemate.controller;

import com.invoicemate.model.User;
import com.invoicemate.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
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
import java.util.Base64;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Serves uploaded business logos safely from outside the public frontend root,
 * enforcing strict filename allowlists and nosniff/CSP headers to block active script execution.
 * Falls back to PostgreSQL/DB-stored image bytes if ephemeral container disk storage was reset.
 */
@RestController
public class LogoController {

    private static final Pattern SAFE_LOGO_NAME = Pattern.compile("^[a-zA-Z0-9._-]+\\.(png|jpg|jpeg|webp)$");

    @Value("${app.upload-dir:uploads}")
    private String uploadDir = "uploads";

    private final UserRepository userRepository;

    @Autowired
    public LogoController(@Autowired(required = false) UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @GetMapping("/uploads/logos/{filename:.+}")
    public ResponseEntity<byte[]> getLogo(@PathVariable String filename) {
        return serveUploadedAsset("logos", filename, true);
    }

    @GetMapping("/uploads/signatures/{filename:.+}")
    public ResponseEntity<byte[]> getSignature(@PathVariable String filename) {
        return serveUploadedAsset("signatures", filename, false);
    }

    private ResponseEntity<byte[]> serveUploadedAsset(String subDir, String filename, boolean isLogo) {
        if (filename == null || filename.contains("..") || !SAFE_LOGO_NAME.matcher(filename).matches()) {
            return ResponseEntity.notFound().build();
        }

        Path assetRoot = Paths.get(uploadDir != null ? uploadDir : "uploads", subDir).toAbsolutePath().normalize();
        Path resolved = assetRoot.resolve(filename).normalize();
        if (!resolved.startsWith(assetRoot)) {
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
            byte[] bytes = null;
            if (Files.isRegularFile(resolved)) {
                bytes = Files.readAllBytes(resolved);
            } else if (userRepository != null) {
                String dbPath = "/uploads/" + subDir + "/" + filename;
                User owner = isLogo
                        ? userRepository.findFirstByLogoPath(dbPath).orElse(null)
                        : userRepository.findFirstBySignaturePath(dbPath).orElse(null);
                String b64 = owner == null ? null : (isLogo ? owner.getLogoDataBase64() : owner.getSignatureDataBase64());
                if (b64 != null && !b64.isBlank()) {
                    bytes = Base64.getDecoder().decode(b64);
                    try {
                        Files.createDirectories(assetRoot);
                        Files.write(resolved, bytes);
                    } catch (IOException ignored) {}
                }
            }
            if (bytes == null || bytes.length == 0) {
                return ResponseEntity.notFound().build();
            }
            return ResponseEntity.ok()
                    .contentType(mediaType)
                    .cacheControl(CacheControl.maxAge(1, TimeUnit.DAYS).cachePublic())
                    .header("X-Content-Type-Options", "nosniff")
                    .header("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'")
                    .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + filename + "\"")
                    .body(bytes);
        } catch (IOException | IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        }
    }
}
