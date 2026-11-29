package com.invoicemate.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public class StockAdjustRequest {

    @NotNull(message = "Stock delta is required")
    @Min(value = -100000, message = "Stock delta cannot be less than -100000")
    @Max(value = 100000, message = "Stock delta cannot exceed 100000")
    private Integer delta;

    @Size(max = 60, message = "Reason must not exceed 60 characters")
    private String reason;

    @Size(max = 100, message = "Reference must not exceed 100 characters")
    private String reference;

    @Size(max = 300, message = "Note must not exceed 300 characters")
    private String note;

    public Integer getDelta() { return delta; }
    public void setDelta(Integer delta) { this.delta = delta; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public String getReference() { return reference; }
    public void setReference(String reference) { this.reference = reference; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
}
