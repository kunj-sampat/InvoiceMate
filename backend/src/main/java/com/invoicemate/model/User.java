package com.invoicemate.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "users")
public class User {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    
    @Column(nullable = false)
    private String fullName;
    
    @Column(nullable = false, unique = true)
    private String email;
    
    @JsonIgnore
    @Column(nullable = false)
    private String password;
    
    private String businessName;
    private String businessAddress;
    private String businessPhone;
    private String businessEmail;
    private String logoPath;

    @JsonIgnore
    @Column(name = "logo_data_b64", columnDefinition = "TEXT")
    private String logoDataBase64;

    private String signaturePath;

    @JsonIgnore
    @Column(name = "signature_data_b64", columnDefinition = "TEXT")
    private String signatureDataBase64;
    
    private String invoicePrefix = "INV";
    private int nextInvoiceNumber = 1;
    
    @Column(name = "next_estimate_number", nullable = false)
    private int nextEstimateNumber = 1;

    @Column(name = "next_credit_note_number")
    private Integer nextCreditNoteNumber = 1;
    
    private double defaultGst = 18.0;
    private int defaultPaymentTermsDays = 30;
    private String defaultNotes;
    
    private String accentColor = "#1e40af";
    private String invoiceHeading = "INVOICE";
    private String footerText;
    private String paymentInstructions;
    @Column(name = "upi_id")
    private String upiId;
    private String theme = "light";
    
    @Column(name = "subscription_tier")
    private String subscriptionTier = "FREE";
    
    @Column(name = "pro_expiry_date")
    private LocalDateTime proExpiryDate;

    @Column(name = "welcome_email_sent")
    private Boolean welcomeEmailSent = false;

    @JsonIgnore
    @Column(name = "role", length = 32)
    private String role = "USER";
    
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public User() {}

    @PrePersist
    protected void onCreate() {
        if (role == null || role.isBlank()) {
            role = "USER";
        }
        createdAt = LocalDateTime.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    protected void onUpdate() {
        if (role == null || role.isBlank()) {
            role = "USER";
        }
        updatedAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    public String getBusinessName() { return businessName; }
    public void setBusinessName(String businessName) { this.businessName = businessName; }
    public String getBusinessAddress() { return businessAddress; }
    public void setBusinessAddress(String businessAddress) { this.businessAddress = businessAddress; }
    public String getBusinessPhone() { return businessPhone; }
    public void setBusinessPhone(String businessPhone) { this.businessPhone = businessPhone; }
    public String getBusinessEmail() { return businessEmail; }
    public void setBusinessEmail(String businessEmail) { this.businessEmail = businessEmail; }
    public String getLogoPath() { return logoPath; }
    public void setLogoPath(String logoPath) { this.logoPath = logoPath; }
    public String getLogoDataBase64() { return logoDataBase64; }
    public void setLogoDataBase64(String logoDataBase64) { this.logoDataBase64 = logoDataBase64; }
    public String getSignaturePath() { return signaturePath; }
    public void setSignaturePath(String signaturePath) { this.signaturePath = signaturePath; }
    public String getSignatureDataBase64() { return signatureDataBase64; }
    public void setSignatureDataBase64(String signatureDataBase64) { this.signatureDataBase64 = signatureDataBase64; }
    public String getInvoicePrefix() { return invoicePrefix; }
    public void setInvoicePrefix(String invoicePrefix) { this.invoicePrefix = invoicePrefix; }
    public int getNextInvoiceNumber() { return nextInvoiceNumber; }
    public void setNextInvoiceNumber(int nextInvoiceNumber) { this.nextInvoiceNumber = nextInvoiceNumber; }
    public int getNextEstimateNumber() { return nextEstimateNumber; }
    public void setNextEstimateNumber(int nextEstimateNumber) { this.nextEstimateNumber = nextEstimateNumber; }
    public int getNextCreditNoteNumber() { return nextCreditNoteNumber != null && nextCreditNoteNumber > 0 ? nextCreditNoteNumber : 1; }
    public void setNextCreditNoteNumber(Integer nextCreditNoteNumber) { this.nextCreditNoteNumber = nextCreditNoteNumber; }
    public double getDefaultGst() { return defaultGst; }
    public void setDefaultGst(double defaultGst) { this.defaultGst = defaultGst; }
    public int getDefaultPaymentTermsDays() { return defaultPaymentTermsDays; }
    public void setDefaultPaymentTermsDays(int defaultPaymentTermsDays) { this.defaultPaymentTermsDays = defaultPaymentTermsDays; }
    public String getDefaultNotes() { return defaultNotes; }
    public void setDefaultNotes(String defaultNotes) { this.defaultNotes = defaultNotes; }
    public String getAccentColor() { return accentColor; }
    public void setAccentColor(String accentColor) { this.accentColor = accentColor; }
    public String getInvoiceHeading() { return invoiceHeading; }
    public void setInvoiceHeading(String invoiceHeading) { this.invoiceHeading = invoiceHeading; }
    public String getFooterText() { return footerText; }
    public void setFooterText(String footerText) { this.footerText = footerText; }
    public String getPaymentInstructions() { return paymentInstructions; }
    public void setPaymentInstructions(String paymentInstructions) { this.paymentInstructions = paymentInstructions; }
    public String getUpiId() { return upiId; }
    public void setUpiId(String upiId) { this.upiId = upiId; }
    public String getTheme() { return theme; }
    public void setTheme(String theme) { this.theme = theme; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    public String getSubscriptionTier() { return subscriptionTier != null ? subscriptionTier : "FREE"; }
    public void setSubscriptionTier(String subscriptionTier) { this.subscriptionTier = subscriptionTier; }
    public LocalDateTime getProExpiryDate() { return proExpiryDate; }
    public void setProExpiryDate(LocalDateTime proExpiryDate) { this.proExpiryDate = proExpiryDate; }
    public boolean isWelcomeEmailSent() { return Boolean.TRUE.equals(welcomeEmailSent); }
    public void setWelcomeEmailSent(boolean welcomeEmailSent) { this.welcomeEmailSent = welcomeEmailSent; }
    public String getRole() { return (role == null || role.isBlank()) ? "USER" : role.trim().toUpperCase(); }
    public void setRole(String role) { this.role = (role == null || role.isBlank()) ? "USER" : role.trim().toUpperCase(); }
}
