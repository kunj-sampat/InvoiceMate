package com.invoicemate.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

public class SettingsRequest {
    @Size(max = 150, message = "Business name must not exceed 150 characters")
    private String businessName;

    @Size(max = 500, message = "Business address must not exceed 500 characters")
    private String businessAddress;

    @Size(max = 30, message = "Business phone must not exceed 30 characters")
    private String businessPhone;

    @Size(max = 150, message = "Business email must not exceed 150 characters")
    private String businessEmail;

    @Size(max = 20, message = "Invoice prefix must not exceed 20 characters")
    private String invoicePrefix;

    @Min(value = 0, message = "Next invoice number cannot be negative")
    @Max(value = 10000000, message = "Next invoice number is too large")
    private int nextInvoiceNumber;

    @DecimalMin(value = "0.0", message = "Default GST cannot be negative")
    @DecimalMax(value = "100.0", message = "Default GST cannot exceed 100%")
    private double defaultGst;

    @Min(value = 0, message = "Payment terms days cannot be negative")
    @Max(value = 3650, message = "Payment terms cannot exceed 10 years")
    private int defaultPaymentTermsDays;

    @Size(max = 1000, message = "Default notes must not exceed 1000 characters")
    private String defaultNotes;

    @Size(max = 20, message = "Accent color must not exceed 20 characters")
    private String accentColor;

    @Size(max = 80, message = "Invoice heading must not exceed 80 characters")
    private String invoiceHeading;

    @Size(max = 500, message = "Footer text must not exceed 500 characters")
    private String footerText;

    @Size(max = 500, message = "Payment instructions must not exceed 500 characters")
    private String paymentInstructions;

    @Size(max = 100, message = "UPI ID must not exceed 100 characters")
    private String upiId;

    @Size(max = 20, message = "Theme must not exceed 20 characters")
    private String theme;

    @Size(max = 512, message = "Logo path must not exceed 512 characters")
    private String logoPath;

    @Size(max = 512, message = "Signature path must not exceed 512 characters")
    private String signaturePath;

    public SettingsRequest() {}

    public String getLogoPath() { return logoPath; }
    public void setLogoPath(String logoPath) { this.logoPath = logoPath; }
    public String getSignaturePath() { return signaturePath; }
    public void setSignaturePath(String signaturePath) { this.signaturePath = signaturePath; }

    public String getBusinessName() { return businessName; }
    public void setBusinessName(String businessName) { this.businessName = businessName; }
    public String getBusinessAddress() { return businessAddress; }
    public void setBusinessAddress(String businessAddress) { this.businessAddress = businessAddress; }
    public String getBusinessPhone() { return businessPhone; }
    public void setBusinessPhone(String businessPhone) { this.businessPhone = businessPhone; }
    public String getBusinessEmail() { return businessEmail; }
    public void setBusinessEmail(String businessEmail) { this.businessEmail = businessEmail; }
    public String getInvoicePrefix() { return invoicePrefix; }
    public void setInvoicePrefix(String invoicePrefix) { this.invoicePrefix = invoicePrefix; }
    public int getNextInvoiceNumber() { return nextInvoiceNumber; }
    public void setNextInvoiceNumber(int nextInvoiceNumber) { this.nextInvoiceNumber = nextInvoiceNumber; }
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
}
