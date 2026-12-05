package com.invoicemate.model;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "invoices", indexes = {
    @Index(name = "idx_invoice_user_created",  columnList = "userId, createdAt DESC"),
    @Index(name = "idx_invoice_user_status",   columnList = "userId, status"),
    @Index(name = "idx_invoice_user_customer", columnList = "userId, customerId"),
    @Index(name = "idx_invoice_share_token",   columnList = "shareToken"),
    @Index(name = "idx_invoice_due_date",      columnList = "dueDate")
})
public class Invoice {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    
    @Column(nullable = false)
    private Long userId;
    
    @Column(nullable = false)
    private Long customerId;
    
    @Column(nullable = false)
    private String invoiceNumber;
    
    @Column(nullable = false)
    private LocalDate invoiceDate;
    
    @Column(nullable = false)
    private LocalDate dueDate;
    
    private double subtotal;
    private double discountPercent;
    private double discountAmount;
    private double gstPercent;
    private double gstAmount;
    private double grandTotal;
    private double amountPaid;

    @Column(name = "credited_amount")
    private Double creditedAmount = 0.0;

    @Column(name = "converted_from_estimate_id")
    private Long convertedFromEstimateId;

    @Column(name = "converted_invoice_id")
    private Long convertedInvoiceId;
    
    private String status = "DRAFT"; // DRAFT, PENDING, PAID, PARTIALLY_PAID, OVERDUE
    private String template = "modern";
    private String notes;
    private boolean isDraft = true;
    
    @Column(name = "is_estimate", nullable = false)
    private boolean isEstimate = false;

    @Column(name = "share_token", unique = true)
    private String shareToken;

    @Column(length = 8)
    private String currency = "INR";

    @Column(name = "exchange_rate")
    private Double exchangeRate = 1.0;

    @Column(name = "exchange_rate_date")
    private LocalDate exchangeRateDate;

    @Column(name = "exchange_rate_source", length = 60)
    private String exchangeRateSource;

    @Column(name = "inr_grand_total")
    private Double inrGrandTotal;
    
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    
    @Transient
    private String customerName;

    public Invoice() {}

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = createdAt;
        if (shareToken == null || shareToken.trim().isEmpty()) {
            shareToken = java.util.UUID.randomUUID().toString().replace("-", "");
        }
        normalizeFxFields();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
        normalizeFxFields();
    }

    private void normalizeFxFields() {
        String c = getCurrency();
        this.currency = c;
        double rate = getExchangeRate();
        this.exchangeRate = rate;
        this.inrGrandTotal = toInr(this.grandTotal);
    }

    // Getters and setters
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public Long getCustomerId() { return customerId; }
    public void setCustomerId(Long customerId) { this.customerId = customerId; }
    public String getInvoiceNumber() { return invoiceNumber; }
    public void setInvoiceNumber(String invoiceNumber) { this.invoiceNumber = invoiceNumber; }
    public LocalDate getInvoiceDate() { return invoiceDate; }
    public void setInvoiceDate(LocalDate invoiceDate) { this.invoiceDate = invoiceDate; }
    public LocalDate getDueDate() { return dueDate; }
    public void setDueDate(LocalDate dueDate) { this.dueDate = dueDate; }
    public double getSubtotal() { return subtotal; }
    public void setSubtotal(double subtotal) { this.subtotal = subtotal; }
    public double getDiscountPercent() { return discountPercent; }
    public void setDiscountPercent(double discountPercent) { this.discountPercent = discountPercent; }
    public double getDiscountAmount() { return discountAmount; }
    public void setDiscountAmount(double discountAmount) { this.discountAmount = discountAmount; }
    public double getGstPercent() { return gstPercent; }
    public void setGstPercent(double gstPercent) { this.gstPercent = gstPercent; }
    public double getGstAmount() { return gstAmount; }
    public void setGstAmount(double gstAmount) { this.gstAmount = gstAmount; }
    public double getGrandTotal() { return grandTotal; }
    public void setGrandTotal(double grandTotal) { this.grandTotal = grandTotal; }
    public double getAmountPaid() { return amountPaid; }
    public void setAmountPaid(double amountPaid) { this.amountPaid = amountPaid; }
    public double getCreditedAmount() { return creditedAmount != null ? creditedAmount : 0.0; }
    public void setCreditedAmount(Double creditedAmount) { this.creditedAmount = creditedAmount != null ? creditedAmount : 0.0; }
    public Long getConvertedFromEstimateId() { return convertedFromEstimateId; }
    public void setConvertedFromEstimateId(Long convertedFromEstimateId) { this.convertedFromEstimateId = convertedFromEstimateId; }
    public Long getConvertedInvoiceId() { return convertedInvoiceId; }
    public void setConvertedInvoiceId(Long convertedInvoiceId) { this.convertedInvoiceId = convertedInvoiceId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getTemplate() { return template; }
    public void setTemplate(String template) { this.template = template; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public boolean isDraft() { return isDraft; }
    public void setDraft(boolean draft) { isDraft = draft; }
    public boolean isEstimate() { return isEstimate; }
    public void setEstimate(boolean estimate) { isEstimate = estimate; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    public String getCustomerName() { return customerName; }
    public void setCustomerName(String customerName) { this.customerName = customerName; }

    public String getShareToken() { return shareToken; }
    public void setShareToken(String shareToken) { this.shareToken = shareToken; }

    public String getCurrency() {
        return (currency == null || currency.isBlank()) ? "INR" : currency.trim().toUpperCase(java.util.Locale.ROOT);
    }
    public void setCurrency(String currency) {
        this.currency = (currency == null || currency.isBlank()) ? "INR" : currency.trim().toUpperCase(java.util.Locale.ROOT);
    }

    public double getExchangeRate() {
        if ("INR".equals(getCurrency())) return 1.0;
        return (exchangeRate != null && exchangeRate > 0 && !Double.isNaN(exchangeRate) && !Double.isInfinite(exchangeRate))
                ? exchangeRate : 1.0;
    }
    public void setExchangeRate(Double exchangeRate) { this.exchangeRate = exchangeRate; }

    public LocalDate getExchangeRateDate() { return exchangeRateDate; }
    public void setExchangeRateDate(LocalDate exchangeRateDate) { this.exchangeRateDate = exchangeRateDate; }

    public String getExchangeRateSource() { return exchangeRateSource; }
    public void setExchangeRateSource(String exchangeRateSource) { this.exchangeRateSource = exchangeRateSource; }

    public double getInrGrandTotal() {
        return inrGrandTotal != null ? inrGrandTotal : toInr(this.grandTotal);
    }
    public void setInrGrandTotal(Double inrGrandTotal) { this.inrGrandTotal = inrGrandTotal; }

    public double toInr(double amount) {
        return Math.round(amount * getExchangeRate() * 100.0) / 100.0;
    }

    @com.fasterxml.jackson.annotation.JsonIgnore
    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "invoiceId", insertable = false, updatable = false)
    private java.util.List<Payment> payments;

    public java.util.List<Payment> getPayments() { return payments; }
    public void setPayments(java.util.List<Payment> payments) { this.payments = payments; }
}
