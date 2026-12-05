package com.invoicemate.dto;

import com.invoicemate.model.CreditNote;
import java.time.LocalDate;
import java.time.LocalDateTime;

public class CreditNoteResponse {
    private Long id;
    private Long invoiceId;
    private String invoiceNumber;
    private Long customerId;
    private String customerName;
    private String creditNoteNumber;
    private LocalDate issueDate;
    private double amount;
    private String reason;
    private String refundMethod;
    private String notes;
    private boolean restockItems;
    private String currency = "INR";
    private double exchangeRate = 1.0;
    private LocalDateTime createdAt;

    public static CreditNoteResponse from(CreditNote cn, String invoiceNumber, String customerName) {
        return from(cn, invoiceNumber, customerName, "INR", 1.0);
    }

    public static CreditNoteResponse from(CreditNote cn, String invoiceNumber, String customerName, String currency, double exchangeRate) {
        CreditNoteResponse r = new CreditNoteResponse();
        r.setId(cn.getId());
        r.setInvoiceId(cn.getInvoiceId());
        r.setInvoiceNumber(invoiceNumber);
        r.setCustomerId(cn.getCustomerId());
        r.setCustomerName(customerName);
        r.setCreditNoteNumber(cn.getCreditNoteNumber());
        r.setIssueDate(cn.getIssueDate());
        r.setAmount(cn.getAmount());
        r.setReason(cn.getReason());
        r.setRefundMethod(cn.getRefundMethod());
        r.setNotes(cn.getNotes());
        r.setRestockItems(cn.isRestockItems());
        r.setCurrency(currency != null ? currency : "INR");
        r.setExchangeRate(exchangeRate > 0 ? exchangeRate : 1.0);
        r.setCreatedAt(cn.getCreatedAt());
        return r;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getInvoiceId() { return invoiceId; }
    public void setInvoiceId(Long invoiceId) { this.invoiceId = invoiceId; }
    public String getInvoiceNumber() { return invoiceNumber; }
    public void setInvoiceNumber(String invoiceNumber) { this.invoiceNumber = invoiceNumber; }
    public Long getCustomerId() { return customerId; }
    public void setCustomerId(Long customerId) { this.customerId = customerId; }
    public String getCustomerName() { return customerName; }
    public void setCustomerName(String customerName) { this.customerName = customerName; }
    public String getCreditNoteNumber() { return creditNoteNumber; }
    public void setCreditNoteNumber(String creditNoteNumber) { this.creditNoteNumber = creditNoteNumber; }
    public LocalDate getIssueDate() { return issueDate; }
    public void setIssueDate(LocalDate issueDate) { this.issueDate = issueDate; }
    public double getAmount() { return amount; }
    public void setAmount(double amount) { this.amount = amount; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public String getRefundMethod() { return refundMethod; }
    public void setRefundMethod(String refundMethod) { this.refundMethod = refundMethod; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public boolean isRestockItems() { return restockItems; }
    public void setRestockItems(boolean restockItems) { this.restockItems = restockItems; }
    public String getCurrency() { return currency != null ? currency : "INR"; }
    public void setCurrency(String currency) { this.currency = currency; }
    public double getExchangeRate() { return exchangeRate > 0 ? exchangeRate : 1.0; }
    public void setExchangeRate(double exchangeRate) { this.exchangeRate = exchangeRate; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
