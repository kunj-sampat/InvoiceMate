package com.invoicemate.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

public class EmailDispatchRequest {

    @NotBlank(message = "Recipient email address is required")
    @Email(message = "Please enter a valid recipient email address")
    private String toEmail;

    private String subject;
    private String message;
    private String mode = "INVOICE"; // INVOICE, ESTIMATE, REMINDER_UPCOMING, REMINDER_DUE_TODAY, REMINDER_OVERDUE
    private boolean attachPdf = true;
    private String publicBaseUrl;

    public String getToEmail() { return toEmail; }
    public void setToEmail(String toEmail) { this.toEmail = toEmail; }

    public String getSubject() { return subject; }
    public void setSubject(String subject) { this.subject = subject; }

    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }

    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }

    public boolean isAttachPdf() { return attachPdf; }
    public void setAttachPdf(boolean attachPdf) { this.attachPdf = attachPdf; }

    public String getPublicBaseUrl() { return publicBaseUrl; }
    public void setPublicBaseUrl(String publicBaseUrl) { this.publicBaseUrl = publicBaseUrl; }
}
