package com.invoicemate.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

public class InvoiceRequest {
    @NotNull(message = "Customer is required")
    private Long customerId;

    private LocalDate invoiceDate;
    private LocalDate dueDate;

    @Valid
    private List<InvoiceItemRequest> items;

    @DecimalMin(value = "0.0", message = "Discount percent cannot be negative")
    @DecimalMax(value = "100.0", message = "Discount percent cannot exceed 100")
    private double discountPercent;

    @DecimalMin(value = "0.0", message = "GST percent cannot be negative")
    @DecimalMax(value = "100.0", message = "GST percent cannot exceed 100")
    private double gstPercent;

    private String template;
    private String notes;

    @JsonProperty("isDraft")
    @JsonAlias("draft")
    private boolean isDraft;

    @JsonProperty("isEstimate")
    @JsonAlias("estimate")
    private boolean isEstimate = false;
    private String businessName;
    private String upiId;

    @PositiveOrZero(message = "Amount paid cannot be negative")
    private double amountPaid;

    private String invoiceNumber;

    @Size(max = 8, message = "Currency code must not exceed 8 characters")
    private String currency;

    @Positive(message = "Exchange rate must be greater than zero")
    private Double exchangeRate;

    private LocalDate exchangeRateDate;

    @Size(max = 60, message = "Exchange rate source must not exceed 60 characters")
    private String exchangeRateSource;

    public InvoiceRequest() {}

    public Long getCustomerId() { return customerId; }
    public void setCustomerId(Long customerId) { this.customerId = customerId; }
    public LocalDate getInvoiceDate() { return invoiceDate; }
    public void setInvoiceDate(LocalDate invoiceDate) { this.invoiceDate = invoiceDate; }
    public LocalDate getDueDate() { return dueDate; }
    public void setDueDate(LocalDate dueDate) { this.dueDate = dueDate; }
    public List<InvoiceItemRequest> getItems() { return items; }
    public void setItems(List<InvoiceItemRequest> items) { this.items = items; }
    public double getDiscountPercent() { return discountPercent; }
    public void setDiscountPercent(double discountPercent) { this.discountPercent = discountPercent; }
    public double getGstPercent() { return gstPercent; }
    public void setGstPercent(double gstPercent) { this.gstPercent = gstPercent; }
    public String getTemplate() { return template; }
    public void setTemplate(String template) { this.template = template; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public boolean isDraft() { return isDraft; }
    public void setDraft(boolean draft) { isDraft = draft; }
    public boolean isEstimate() { return isEstimate; }
    public void setEstimate(boolean estimate) { isEstimate = estimate; }
    public String getBusinessName() { return businessName; }
    public void setBusinessName(String businessName) { this.businessName = businessName; }
    public String getUpiId() { return upiId; }
    public void setUpiId(String upiId) { this.upiId = upiId; }
    public double getAmountPaid() { return amountPaid; }
    public void setAmountPaid(double amountPaid) { this.amountPaid = amountPaid; }
    public String getInvoiceNumber() { return invoiceNumber; }
    public void setInvoiceNumber(String invoiceNumber) { this.invoiceNumber = invoiceNumber; }
    public String getCurrency() { return currency; }
    public void setCurrency(String currency) { this.currency = currency; }
    public Double getExchangeRate() { return exchangeRate; }
    public void setExchangeRate(Double exchangeRate) { this.exchangeRate = exchangeRate; }
    public LocalDate getExchangeRateDate() { return exchangeRateDate; }
    public void setExchangeRateDate(LocalDate exchangeRateDate) { this.exchangeRateDate = exchangeRateDate; }
    public String getExchangeRateSource() { return exchangeRateSource; }
    public void setExchangeRateSource(String exchangeRateSource) { this.exchangeRateSource = exchangeRateSource; }
}
