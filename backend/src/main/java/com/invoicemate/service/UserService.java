package com.invoicemate.service;

import com.invoicemate.config.PasswordPolicy;
import com.invoicemate.dto.ChangePasswordRequest;
import com.invoicemate.dto.SettingsRequest;
import com.invoicemate.exception.BadRequestException;
import com.invoicemate.exception.ResourceNotFoundException;
import com.invoicemate.model.*;
import com.invoicemate.repository.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class UserService {

    private static final long MAX_LOGO_BYTES = 2 * 1024 * 1024; // 2 MB
    private static final Set<String> ALLOWED_LOGO_EXTS = Set.of("png", "jpg", "jpeg", "webp");

    @Value("${app.upload-dir:uploads}")
    private String uploadDir = "uploads";

    private final UserRepository userRepository;
    private final InvoiceRepository invoiceRepository;
    private final InvoiceItemRepository invoiceItemRepository;
    private final InvoiceActivityRepository invoiceActivityRepository;
    private final PaymentRepository paymentRepository;
    private final CustomerRepository customerRepository;
    private final ProductRepository productRepository;
    private final ExpenseRepository expenseRepository;
    private final RecurringInvoiceRepository recurringInvoiceRepository;
    private final PasswordEncoder passwordEncoder;

    public UserService(UserRepository userRepository,
                       InvoiceRepository invoiceRepository,
                       InvoiceItemRepository invoiceItemRepository,
                       InvoiceActivityRepository invoiceActivityRepository,
                       PaymentRepository paymentRepository,
                       CustomerRepository customerRepository,
                       ProductRepository productRepository,
                       ExpenseRepository expenseRepository,
                       RecurringInvoiceRepository recurringInvoiceRepository,
                       PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.invoiceRepository = invoiceRepository;
        this.invoiceItemRepository = invoiceItemRepository;
        this.invoiceActivityRepository = invoiceActivityRepository;
        this.paymentRepository = paymentRepository;
        this.customerRepository = customerRepository;
        this.productRepository = productRepository;
        this.expenseRepository = expenseRepository;
        this.recurringInvoiceRepository = recurringInvoiceRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void repairLegacyUserRoles() {
        try {
            int fixed = userRepository.backfillMissingRoles();
            if (fixed > 0) {
                System.out.println(">> [InvoiceMate] Backfilled default USER role on " + fixed + " legacy user record(s).");
            }
            userRepository.backfillWelcomeEmailSent();
        } catch (Exception ignored) {}
    }

    public User getUserById(Long id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    @Transactional
    public User updateSettings(Long userId, SettingsRequest req) {
        User user = getUserById(userId);
        if (req.getBusinessName() != null) user.setBusinessName(req.getBusinessName());
        if (req.getBusinessAddress() != null) user.setBusinessAddress(req.getBusinessAddress());
        if (req.getBusinessPhone() != null) user.setBusinessPhone(req.getBusinessPhone());
        if (req.getBusinessEmail() != null) user.setBusinessEmail(req.getBusinessEmail());
        if (req.getInvoicePrefix() != null) user.setInvoicePrefix(req.getInvoicePrefix());
        if (req.getNextInvoiceNumber() > 0) user.setNextInvoiceNumber(req.getNextInvoiceNumber());
        if (req.getDefaultGst() >= 0) user.setDefaultGst(req.getDefaultGst());
        if (req.getDefaultPaymentTermsDays() > 0) user.setDefaultPaymentTermsDays(req.getDefaultPaymentTermsDays());
        if (req.getDefaultNotes() != null) user.setDefaultNotes(req.getDefaultNotes());
        if (req.getAccentColor() != null) user.setAccentColor(req.getAccentColor());
        if (req.getInvoiceHeading() != null) user.setInvoiceHeading(req.getInvoiceHeading());
        if (req.getFooterText() != null) user.setFooterText(req.getFooterText());
        if (req.getPaymentInstructions() != null) user.setPaymentInstructions(req.getPaymentInstructions());
        if (req.getUpiId() != null) {
            String trimmedUpi = req.getUpiId().trim();
            user.setUpiId(trimmedUpi.isEmpty() ? null : trimmedUpi);
        }
        if (req.getTheme() != null) user.setTheme(req.getTheme());
        if (req.getLogoPath() != null) {
            String sanitized = sanitizeAssetPath(req.getLogoPath(), "logos");
            if (sanitized == null || !sanitized.equals(user.getLogoPath())) {
                user.setLogoDataBase64(null);
            }
            user.setLogoPath(sanitized);
        }
        if (req.getSignaturePath() != null) {
            String sanitizedSig = sanitizeAssetPath(req.getSignaturePath(), "signatures");
            if (sanitizedSig == null || !sanitizedSig.equals(user.getSignaturePath())) {
                user.setSignatureDataBase64(null);
            }
            user.setSignaturePath(sanitizedSig);
        }
        return userRepository.save(user);
    }

    private String sanitizeAssetPath(String raw, String subDir) {
        if (raw == null || raw.trim().isEmpty()) return null;
        String trimmed = raw.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        String prefix = "/uploads/" + subDir + "/";
        if (lower.startsWith(prefix) && !lower.contains("..")
                && lower.matches("^/uploads/(logos|signatures)/[a-z0-9._-]+\\.(png|jpg|jpeg|webp)$")) {
            return trimmed;
        }
        if (lower.matches("^data:image/(png|jpeg|jpg|webp|gif);base64,[a-z0-9+/=]+$")) {
            return trimmed;
        }
        throw new BadRequestException("Invalid or unsupported image path");
    }

    @Transactional
    public void deleteLogo(Long userId) {
        User user = getUserById(userId);
        deleteUploadedFileIfLocal(user.getLogoPath(), "logos");
        user.setLogoPath(null);
        user.setLogoDataBase64(null);
        userRepository.save(user);
    }

    @Transactional
    public void deleteSignature(Long userId) {
        User user = getUserById(userId);
        deleteUploadedFileIfLocal(user.getSignaturePath(), "signatures");
        user.setSignaturePath(null);
        user.setSignatureDataBase64(null);
        userRepository.save(user);
    }

    private void deleteUploadedFileIfLocal(String assetPath, String subDir) {
        String prefix = "/uploads/" + subDir + "/";
        if (assetPath == null || !assetPath.startsWith(prefix)) return;
        try {
            String fileName = Paths.get(assetPath.substring(prefix.length())).getFileName().toString();
            Path assetRoot = Paths.get(uploadDir != null ? uploadDir : "uploads", subDir).toAbsolutePath().normalize();
            Path filePath = assetRoot.resolve(fileName).normalize();
            if (filePath.startsWith(assetRoot)) {
                Files.deleteIfExists(filePath);
            }
        } catch (Exception ignored) {}
    }

    /**
     * Validates and stores an uploaded business logo image.
     */
    @Transactional
    public String saveLogo(Long userId, MultipartFile file) {
        return saveBrandImageAsset(userId, file, "logos", true);
    }

    /**
     * Validates and stores an uploaded authorized signature image.
     */
    @Transactional
    public String saveSignature(Long userId, MultipartFile file) {
        return saveBrandImageAsset(userId, file, "signatures", false);
    }

    /**
     * Validates image upload size, allowlisted extension, and magic bytes before storing under a random UUID.
     */
    private String saveBrandImageAsset(Long userId, MultipartFile file, String subDir, boolean isLogo) {
        String assetLabel = isLogo ? "Logo" : "Signature";
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Please select an image file to upload");
        }
        if (file.getSize() > MAX_LOGO_BYTES) {
            throw new BadRequestException(assetLabel + " file size must not exceed 2 MB");
        }

        String originalName = file.getOriginalFilename() != null ? file.getOriginalFilename().trim() : "";
        String ext = "";
        int dot = originalName.lastIndexOf('.');
        if (dot >= 0 && dot < originalName.length() - 1) {
            ext = originalName.substring(dot + 1).toLowerCase(Locale.ROOT);
        }
        if (!ALLOWED_LOGO_EXTS.contains(ext)) {
            throw new BadRequestException("Only PNG, JPG, JPEG, and WEBP image files are allowed for " + assetLabel.toLowerCase(Locale.ROOT) + "s");
        }

        byte[] content;
        try (InputStream in = file.getInputStream()) {
            content = in.readAllBytes();
        } catch (IOException e) {
            throw new BadRequestException("Unable to read uploaded file");
        }
        if (content.length == 0 || content.length > MAX_LOGO_BYTES) {
            throw new BadRequestException(assetLabel + " file size must be between 1 byte and 2 MB");
        }

        String verifiedExt = detectVerifiedImageExtension(content);
        if (verifiedExt == null) {
            throw new BadRequestException("Uploaded file content does not match a valid PNG, JPG, or WEBP image");
        }
        boolean extMatchesMagic = verifiedExt.equals(ext) || ("jpg".equals(verifiedExt) && "jpeg".equals(ext));
        if (!extMatchesMagic) {
            throw new BadRequestException("File extension does not match the actual image content");
        }

        try {
            Path uploadPath = Paths.get(uploadDir != null ? uploadDir : "uploads", subDir).toAbsolutePath().normalize();
            if (!Files.exists(uploadPath)) {
                Files.createDirectories(uploadPath);
            }
            String randomName = UUID.randomUUID() + "." + verifiedExt;
            Path targetFile = uploadPath.resolve(randomName).normalize();
            if (!targetFile.startsWith(uploadPath)) {
                throw new BadRequestException("Invalid upload target path");
            }
            Files.write(targetFile, content);

            String webPath = "/uploads/" + subDir + "/" + randomName;
            User user = getUserById(userId);
            String b64 = java.util.Base64.getEncoder().encodeToString(content);
            if (isLogo) {
                deleteUploadedFileIfLocal(user.getLogoPath(), "logos");
                user.setLogoPath(webPath);
                user.setLogoDataBase64(b64);
            } else {
                deleteUploadedFileIfLocal(user.getSignaturePath(), "signatures");
                user.setSignaturePath(webPath);
                user.setSignatureDataBase64(b64);
            }
            userRepository.save(user);
            return webPath;
        } catch (IOException e) {
            throw new RuntimeException("Failed to save " + assetLabel.toLowerCase(Locale.ROOT) + ": " + e.getMessage());
        }
    }

    static String detectVerifiedImageExtension(byte[] data) {
        if (data == null || data.length < 12) return null;
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if ((data[0] & 0xFF) == 0x89 && data[1] == 'P' && data[2] == 'N' && data[3] == 'G'
                && data[4] == 0x0D && data[5] == 0x0A && data[6] == 0x1A && data[7] == 0x0A) {
            return "png";
        }
        // JPEG: FF D8 FF
        if ((data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8 && (data[2] & 0xFF) == 0xFF) {
            return "jpg";
        }
        // WEBP: RIFF....WEBP
        if (data[0] == 'R' && data[1] == 'I' && data[2] == 'F' && data[3] == 'F'
                && data[8] == 'W' && data[9] == 'E' && data[10] == 'B' && data[11] == 'P') {
            return "webp";
        }
        return null;
    }

    @Transactional
    public void deleteAccount(Long userId) {
        User user = getUserById(userId);

        // 1. Delete all payments of this user
        List<Payment> payments = paymentRepository.findByUserId(userId);
        if (payments != null && !payments.isEmpty()) {
            paymentRepository.deleteAll(payments);
        }

        // 2. Delete all invoice items & activities for this user's invoices
        List<Invoice> invoices = invoiceRepository.findByUserIdOrderByCreatedAtDesc(userId);
        if (invoices != null) {
            for (Invoice inv : invoices) {
                invoiceItemRepository.deleteByInvoiceId(inv.getId());
                invoiceActivityRepository.deleteByInvoiceId(inv.getId());
            }
            invoiceRepository.deleteAll(invoices);
        }

        // 3. Delete recurring invoices
        List<RecurringInvoice> recurring = recurringInvoiceRepository.findByUserIdOrderByCreatedAtDesc(userId);
        if (recurring != null && !recurring.isEmpty()) {
            recurringInvoiceRepository.deleteAll(recurring);
        }

        // 4. Delete expenses
        List<Expense> expenses = expenseRepository.findByUserIdOrderByExpenseDateDesc(userId);
        if (expenses != null && !expenses.isEmpty()) {
            expenseRepository.deleteAll(expenses);
        }

        // 5. Delete products
        List<Product> products = productRepository.findByUserId(userId);
        if (products != null && !products.isEmpty()) {
            productRepository.deleteAll(products);
        }

        // 6. Delete customers
        List<Customer> customers = customerRepository.findByUserId(userId);
        if (customers != null && !customers.isEmpty()) {
            customerRepository.deleteAll(customers);
        }

        // 7. Delete uploaded logo and signature files if they exist
        deleteUploadedFileIfLocal(user.getLogoPath(), "logos");
        deleteUploadedFileIfLocal(user.getSignaturePath(), "signatures");

        // 8. Delete user account from database
        userRepository.delete(user);
    }

    @Transactional
    public void changePassword(Long userId, ChangePasswordRequest req) {
        User user = getUserById(userId);

        if (req.getCurrentPassword() == null || req.getCurrentPassword().trim().isEmpty()) {
            throw new BadRequestException("Current password cannot be empty");
        }

        if (!passwordEncoder.matches(req.getCurrentPassword(), user.getPassword())) {
            throw new BadRequestException("Current password is incorrect");
        }

        PasswordPolicy.validateNewPassword(req.getNewPassword(), user.getEmail());

        if (req.getConfirmPassword() != null && !req.getNewPassword().equals(req.getConfirmPassword())) {
            throw new BadRequestException("New password and confirmation do not match");
        }

        user.setPassword(passwordEncoder.encode(req.getNewPassword()));
        userRepository.save(user);
    }
}
