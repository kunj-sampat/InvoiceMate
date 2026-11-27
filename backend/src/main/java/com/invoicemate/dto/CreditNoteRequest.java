package com.invoicemate.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public class CreditNoteRequest {
    @NotNull(message = "Invoice ID is required")
    private Long invoiceId;

    @Positive(message = "Credit note amount must be positive")
    private double amount;

    private LocalDate issueDate;

    @NotBlank(message = "Reason is required")
    @Size(max = 120, message = "Reason must not exceed 120 characters")
    private String reason;

    private String refundMethod = "Credit Balance";

    @Size(max = 500, message = "Notes must not exceed 500 characters")
    private String notes;

    private boolean restockItems = false;

    public CreditNoteRequest() {}

    public Long getInvoiceId() { return invoiceId; }
    public void setInvoiceId(Long invoiceId) { this.invoiceId = invoiceId; }
    public double getAmount() { return amount; }
    public void setAmount(double amount) { this.amount = amount; }
    public LocalDate getIssueDate() { return issueDate; }
    public void setIssueDate(LocalDate issueDate) { this.issueDate = issueDate; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public String getRefundMethod() { return refundMethod; }
    public void setRefundMethod(String refundMethod) { this.refundMethod = refundMethod; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public boolean isRestockItems() { return restockItems; }
    public void setRestockItems(boolean restockItems) { this.restockItems = restockItems; }
}
