package com.invoicemate.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.invoicemate.config.CurrencyUtil;
import com.invoicemate.dto.EmailDispatchRequest;
import com.invoicemate.dto.InvoiceResponse;
import com.invoicemate.exception.BadRequestException;
import com.invoicemate.model.User;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);

    private final JavaMailSender mailSender;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(12))
            .build();

    @Value("${spring.mail.username:}")
    private String mailUsername;

    @Value("${mail.from:noreply@invoicemate.com}")
    private String mailFrom;

    @Value("${mail.enabled:true}")
    private boolean mailEnabled;

    @Value("${mail.relay.url:${MAIL_RELAY_URL:}}")
    private String mailRelayUrl = "";

    @Value("${mail.relay.secret:${MAIL_RELAY_SECRET:}}")
    private String mailRelaySecret = "";

    @Value("${app.base-url:http://localhost:8080}")
    private String appBaseUrl;

    public EmailService(@Autowired(required = false) JavaMailSender mailSender) {
        this.mailSender = mailSender;
    }

    private boolean isRelayConfigured() {
        if (mailRelayUrl == null) return false;
        String lower = mailRelayUrl.trim().toLowerCase(Locale.ROOT);
        return lower.startsWith("https://") || lower.startsWith("http://");
    }

    private boolean isSmtpConfigured() {
        return mailSender != null && mailUsername != null && !mailUsername.trim().isEmpty();
    }

    private void dispatchEmailMessage(String toEmail, String fromName, String replyTo,
                                      String subject, String textBody, String htmlBody,
                                      String attachmentName, byte[] attachmentBytes) throws Exception {
        if (isRelayConfigured()) {
            dispatchViaRelay(toEmail, fromName, replyTo, subject, textBody, htmlBody, attachmentName, attachmentBytes);
            return;
        }
        dispatchViaSmtp(toEmail, fromName, replyTo, subject, textBody, htmlBody, attachmentName, attachmentBytes);
    }

    private void dispatchViaSmtp(String toEmail, String fromName, String replyTo,
                                 String subject, String textBody, String htmlBody,
                                 String attachmentName, byte[] attachmentBytes) throws Exception {
        MimeMessage message = mailSender.createMimeMessage();
        boolean hasAttachment = attachmentBytes != null && attachmentBytes.length > 0
                && attachmentName != null && !attachmentName.isBlank();
        MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());

        String senderAddress = (mailUsername != null && mailUsername.contains("@")) ? mailUsername : mailFrom;
        helper.setFrom(senderAddress, (fromName != null && !fromName.isBlank()) ? fromName : "InvoiceMate");
        helper.setTo(toEmail);
        if (replyTo != null && !replyTo.isBlank()) {
            helper.setReplyTo(replyTo);
        }
        helper.setSubject(subject);
        String safeText = (textBody != null && !textBody.isBlank()) ? textBody : subject;
        helper.setText(safeText, htmlBody);

        if (hasAttachment) {
            helper.addAttachment(attachmentName, new ByteArrayResource(attachmentBytes), "application/pdf");
        }
        mailSender.send(message);
    }

    private void dispatchViaRelay(String toEmail, String fromName, String replyTo,
                                  String subject, String textBody, String htmlBody,
                                  String attachmentName, byte[] attachmentBytes) throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        if (mailRelaySecret != null && !mailRelaySecret.isBlank()) {
            payload.put("secret", mailRelaySecret.trim());
        }
        payload.put("to", toEmail);
        payload.put("subject", subject);
        if (textBody != null && !textBody.isBlank()) {
            payload.put("textBody", textBody);
        }
        payload.put("htmlBody", htmlBody);
        payload.put("fromName", (fromName != null && !fromName.isBlank()) ? fromName : "InvoiceMate");
        if (replyTo != null && !replyTo.isBlank()) {
            payload.put("replyTo", replyTo);
        }
        if (attachmentBytes != null && attachmentBytes.length > 0 && attachmentName != null && !attachmentName.isBlank()) {
            payload.put("attachmentBase64", Base64.getEncoder().encodeToString(attachmentBytes));
            payload.put("attachmentName", attachmentName);
            payload.put("attachmentMimeType", "application/pdf");
        }

        String jsonBody = objectMapper.writeValueAsString(payload);
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(mailRelayUrl.trim()))
                .timeout(Duration.ofSeconds(25))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("HTTPS email relay returned HTTP " + response.statusCode());
        }

        String raw = response.body() != null ? response.body().trim() : "";
        if (raw.isEmpty()) {
            throw new IllegalStateException("HTTPS email relay returned an empty response");
        }
        if (raw.startsWith("<")) {
            throw new IllegalStateException("HTTPS email relay returned HTML instead of JSON. Ensure Google Apps Script Web App access is set to 'Anyone'.");
        }

        JsonNode root = objectMapper.readTree(raw);
        boolean ok = root.path("ok").asBoolean(false)
                || "success".equalsIgnoreCase(root.path("status").asText(""));
        if (!ok) {
            String err = root.path("error").asText(root.path("message").asText("Unknown relay failure"));
            throw new IllegalStateException("HTTPS email relay error: " + err);
        }
    }

    private String getNormalizedBaseUrl() {
        String raw = (appBaseUrl != null && !appBaseUrl.isBlank()) ? appBaseUrl.trim() : "http://localhost:8080";
        return raw.replaceAll("/+$", "");
    }

    @Async
    public void sendWelcomeEmail(String toEmail, String fullName) {
        sendWelcomeEmail(toEmail, fullName, null);
    }

    @Async
    public void sendWelcomeEmail(String toEmail, String fullName, String businessName) {
        if (toEmail == null || toEmail.isBlank()) {
            return;
        }
        if (!mailEnabled) {
            log.info("Email service is disabled (mail.enabled=false). Skipping welcome email for {}", toEmail);
            return;
        }

        if (!isRelayConfigured() && !isSmtpConfigured()) {
            log.info("Neither MAIL_RELAY_URL nor SMTP MAIL_USERNAME is configured. Welcome email for {} skipped safely.", toEmail);
            return;
        }

        try {
            String displayName = (fullName != null && !fullName.trim().isEmpty()) ? fullName.trim() : "there";
            String biz = (businessName != null && !businessName.trim().isEmpty()) ? businessName.trim() : null;
            String subject = "Welcome to InvoiceMate, " + displayName + " — Your Workspace is Ready";
            String textBody = "Welcome to InvoiceMate, " + displayName + "!\n\n"
                    + (biz != null ? "Workspace: " + biz + "\n\n" : "")
                    + "Quickstart Checklist:\n"
                    + "1. Configure Brand & UPI ID in Settings.\n"
                    + "2. Add Clients, Products & HSN/SAC codes.\n"
                    + "3. Create GST-ready invoices or estimates and download styled PDFs.\n\n"
                    + "Thank you for choosing InvoiceMate.";
            String htmlBody = buildWelcomeEmailHtml(displayName, biz);

            dispatchEmailMessage(toEmail.trim(), "InvoiceMate", null, subject, textBody, htmlBody, null, null);
            log.info("One-time welcome email sent successfully to {} via {}", toEmail, isRelayConfigured() ? "HTTPS relay" : "SMTP");
        } catch (Exception e) {
            log.error("Failed to send welcome email to {}: {}. Continuing without blocking registration.", toEmail, e.getMessage());
        }
    }

    /**
     * Dispatches a 6-digit OTP verification email synchronously for passwordless login or password reset.
     */
    public void sendOtpEmail(String toEmail, String code, String purpose) {
        if (toEmail == null || toEmail.isBlank()) {
            throw new BadRequestException("Recipient email is required.");
        }
        if (!mailEnabled) {
            throw new BadRequestException("Email service is disabled (mail.enabled=false).");
        }
        if (!isRelayConfigured() && !isSmtpConfigured()) {
            throw new BadRequestException("Email service is not configured on the server (configure SMTP or MAIL_RELAY_URL).");
        }

        String normPurpose = purpose != null ? purpose.trim().toUpperCase(Locale.ROOT) : "LOGIN";
        String subject = switch (normPurpose) {
            case "RESET_PASSWORD" -> code + " is your InvoiceMate password reset code";
            case "REGISTER" -> code + " is your InvoiceMate email verification code";
            default -> code + " is your InvoiceMate sign-in code";
        };
        String textBody = "Your InvoiceMate verification code is: " + code + " (valid for 5 minutes). If you did not request this, you can safely ignore this email.";

        try {
            dispatchEmailMessage(toEmail.trim(), "InvoiceMate Security", null, subject, textBody, buildOtpEmailHtml(code, normPurpose), null, null);
            log.info("Dispatched {} OTP email to {} via {}", purpose, toEmail, isRelayConfigured() ? "HTTPS relay" : "SMTP");
        } catch (BadRequestException bre) {
            throw bre;
        } catch (Exception e) {
            log.error("Failed to send OTP email to {}: {}", toEmail, e.getMessage());
            throw new BadRequestException("Could not send verification email: " + e.getMessage());
        }
    }

    private String buildOtpEmailHtml(String code, String normPurpose) {
        String badge;
        String title;
        String desc;
        if ("RESET_PASSWORD".equals(normPurpose)) {
            badge = "PASSWORD RESET";
            title = "Reset your workspace password";
            desc = "Use the 6-digit security code below to set a new password for your InvoiceMate account. This code expires in 5 minutes.";
        } else if ("REGISTER".equals(normPurpose)) {
            badge = "EMAIL VERIFICATION";
            title = "Verify your email address";
            desc = "Enter this 6-digit verification code on the sign-up screen to confirm your email and create your InvoiceMate workspace. This code expires in 5 minutes.";
        } else {
            badge = "ONE-TIME SIGN-IN CODE";
            title = "Your InvoiceMate sign-in code";
            desc = "Enter this 6-digit verification code on the sign-in screen to access your InvoiceMate workspace securely. This code expires in 5 minutes.";
        }

        return "<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"UTF-8\"></head>"
                + "<body style=\"margin:0;padding:0;background-color:#f1f5f9;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;color:#0f172a;\">"
                + "<table width=\"100%\" border=\"0\" cellspacing=\"0\" cellpadding=\"0\" style=\"background-color:#f1f5f9;padding:36px 16px;\"><tr><td align=\"center\">"
                + "<table width=\"100%\" border=\"0\" cellspacing=\"0\" cellpadding=\"0\" style=\"max-width:540px;background:#ffffff;border-radius:20px;overflow:hidden;border:1px solid #e2e8f0;box-shadow:0 16px 36px rgba(15,23,42,0.08);\">"
                + "<tr><td style=\"background:linear-gradient(135deg,#205646 0%,#163e32 100%);padding:30px 32px;text-align:left;\">"
                + "<div style=\"font-size:24px;font-weight:900;letter-spacing:-0.5px;color:#ffffff;\">Invoice<span style=\"color:#34d399;\">Mate</span><span style=\"color:#34d399;\">.</span></div>"
                + "<div style=\"display:inline-block;margin-top:10px;background:rgba(52,211,153,0.16);border:1px solid rgba(52,211,153,0.35);color:#a7f3d0;font-size:10.5px;font-weight:700;letter-spacing:0.09em;padding:4px 10px;border-radius:999px;\">" + badge + "</div>"
                + "</td></tr>"
                + "<tr><td style=\"padding:32px;\">"
                + "<h1 style=\"font-size:21px;font-weight:800;color:#0f172a;margin:0 0 10px 0;\">" + title + "</h1>"
                + "<p style=\"font-size:14.5px;line-height:1.65;color:#475569;margin:0 0 24px 0;\">" + desc + "</p>"
                + "<table width=\"100%\" border=\"0\" cellspacing=\"0\" cellpadding=\"0\" style=\"background:#f0fdf4;border:1.5px dashed #10b981;border-radius:14px;margin-bottom:24px;\">"
                + "<tr><td align=\"center\" style=\"padding:22px 16px;\">"
                + "<div style=\"font-size:36px;font-weight:900;letter-spacing:10px;color:#205646;font-family:'SFMono-Regular',Consolas,'Liberation Mono',Menlo,monospace;\">" + escapeHtml(code) + "</div>"
                + "<div style=\"font-size:12px;color:#059669;font-weight:600;margin-top:6px;\">Valid for 5 minutes &bull; Single use only</div>"
                + "</td></tr></table>"
                + "<p style=\"font-size:12.5px;line-height:1.6;color:#64748b;margin:0;\">If you did not request this code, you can safely ignore this email. Never share your verification code with anyone.</p>"
                + "</td></tr>"
                + "<tr><td style=\"background:#0f172a;padding:18px 32px;text-align:center;color:#94a3b8;font-size:12px;\">&copy; 2026 InvoiceMate &bull; Simple Invoicing. Smarter Business.</td></tr>"
                + "</table></td></tr></table></body></html>";
    }

    private String buildWelcomeEmailHtml(String displayName, String businessName) {
        String safeName = escapeHtml(displayName);
        String bizPill = (businessName != null)
                ? "<div style=\"display:inline-block;margin-top:12px;background:rgba(255,255,255,0.12);border:1px solid rgba(255,255,255,0.22);color:#ecfdf5;font-size:12.5px;font-weight:600;padding:5px 12px;border-radius:999px;\">Workspace: " + escapeHtml(businessName) + "</div>"
                : "";

        return "<!DOCTYPE html>"
                + "<html lang=\"en\">"
                + "<head>"
                + "  <meta charset=\"UTF-8\">"
                + "  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">"
                + "  <title>Welcome to InvoiceMate</title>"
                + "</head>"
                + "<body style=\"margin:0;padding:0;background-color:#f1f5f9;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;color:#0f172a;-webkit-font-smoothing:antialiased;\">"
                + "  <table width=\"100%\" border=\"0\" cellspacing=\"0\" cellpadding=\"0\" style=\"background-color:#f1f5f9;padding:40px 16px;\">"
                + "    <tr>"
                + "      <td align=\"center\">"
                + "        <table width=\"100%\" border=\"0\" cellspacing=\"0\" cellpadding=\"0\" style=\"max-width:600px;background:#ffffff;border-radius:22px;overflow:hidden;box-shadow:0 20px 45px rgba(15,23,42,0.09);border:1px solid #e2e8f0;\">"
                + "          <!-- Invoza Emerald Header Banner -->"
                + "          <tr>"
                + "            <td style=\"background:linear-gradient(135deg,#205646 0%,#163e32 100%);padding:40px 36px 34px;text-align:left;\">"
                + "              <div style=\"font-size:27px;font-weight:900;letter-spacing:-0.6px;color:#ffffff;\">"
                + "                Invoice<span style=\"color:#34d399;\">Mate</span><span style=\"color:#34d399;\">.</span>"
                + "              </div>"
                + "              <div style=\"margin-top:16px;font-size:11px;font-weight:700;letter-spacing:0.1em;text-transform:uppercase;color:#a7f3d0;\">WORKSPACE READY &bull; GST COMPLIANT</div>"
                + "              <h1 style=\"font-size:25px;font-weight:800;color:#ffffff;margin:6px 0 0 0;letter-spacing:-0.4px;line-height:1.25;\">Welcome aboard, " + safeName + "!</h1>"
                +                bizPill
                + "            </td>"
                + "          </tr>"
                + "          <!-- Body Content -->"
                + "          <tr>"
                + "            <td style=\"padding:34px 36px;\">"
                + "              <p style=\"font-size:15px;line-height:1.68;color:#334155;margin:0 0 24px 0;\">"
                + "                Thank you for joining <strong>InvoiceMate</strong>. Your billing workspace is active &mdash; built to help Indian freelancers, agencies, and businesses draft GST-compliant invoices, accept instant UPI QR payments, track inventory, and reconcile accounts effortlessly."
                + "              </p>"
                + "              <!-- 3-Step Invoza Quickstart Card -->"
                + "              <table width=\"100%\" border=\"0\" cellspacing=\"0\" cellpadding=\"0\" style=\"background:#f0fdf4;border:1px solid #bbf7d0;border-radius:16px;margin-bottom:26px;\">"
                + "                <tr>"
                + "                  <td style=\"padding:22px 24px;\">"
                + "                    <div style=\"font-size:11.5px;font-weight:800;text-transform:uppercase;letter-spacing:0.09em;color:#205646;margin-bottom:14px;\">"
                + "                      Quickstart Checklist"
                + "                    </div>"
                + "                    <table width=\"100%\" border=\"0\" cellspacing=\"0\" cellpadding=\"0\" style=\"font-size:13.8px;color:#1e293b;line-height:1.6;\">"
                + "                      <tr>"
                + "                        <td valign=\"top\" style=\"width:28px;padding-bottom:12px;\"><div style=\"width:22px;height:22px;border-radius:50%;background:#205646;color:#ffffff;font-size:11.5px;font-weight:800;text-align:center;line-height:22px;\">1</div></td>"
                + "                        <td style=\"padding-bottom:12px;\"><strong style=\"color:#0f172a;\">Configure Brand &amp; UPI QR</strong><br><span style=\"color:#475569;font-size:13px;\">Upload your company logo and UPI VPA in Settings for instant scan-to-pay.</span></td>"
                + "                      </tr>"
                + "                      <tr>"
                + "                        <td valign=\"top\" style=\"width:28px;padding-bottom:12px;\"><div style=\"width:22px;height:22px;border-radius:50%;background:#205646;color:#ffffff;font-size:11.5px;font-weight:800;text-align:center;line-height:22px;\">2</div></td>"
                + "                        <td style=\"padding-bottom:12px;\"><strong style=\"color:#0f172a;\">Add Clients &amp; Products</strong><br><span style=\"color:#475569;font-size:13px;\">Save client details, HSN/SAC codes, and inventory stock levels once.</span></td>"
                + "                      </tr>"
                + "                      <tr>"
                + "                        <td valign=\"top\" style=\"width:28px;\"><div style=\"width:22px;height:22px;border-radius:50%;background:#205646;color:#ffffff;font-size:11.5px;font-weight:800;text-align:center;line-height:22px;\">3</div></td>"
                + "                        <td><strong style=\"color:#0f172a;\">Create &amp; Dispatch in 1 Click</strong><br><span style=\"color:#475569;font-size:13px;\">Send estimates, convert to invoices, and deliver PDFs over Email or WhatsApp.</span></td>"
                + "                      </tr>"
                + "                    </table>"
                + "                  </td>"
                + "                </tr>"
                + "              </table>"
                + "              <div style=\"background:#f8fafc;border:1px solid #e2e8f0;border-radius:12px;padding:14px 18px;font-size:13px;line-height:1.6;color:#475569;text-align:center;\">"
                + "                Pro Tip: Press <strong style=\"color:#205646;\">Ctrl + K</strong> anywhere inside InvoiceMate to jump between invoices, clients, and quick actions."
                + "              </div>"
                + "            </td>"
                + "          </tr>"
                + "          <!-- Matching Dark Footer -->"
                + "          <tr>"
                + "            <td style=\"background:#0f172a;padding:24px 36px;text-align:center;\">"
                + "              <div style=\"font-size:15px;font-weight:800;color:#ffffff;margin-bottom:6px;\">Invoice<span style=\"color:#34d399;\">Mate</span><span style=\"color:#34d399;\">.</span></div>"
                + "              <div style=\"font-size:12px;color:#94a3b8;line-height:1.6;\">"
                + "                Simple Invoicing. Smarter Business. GST Compliant.<br>"
                + "                &copy; 2026 InvoiceMate &bull; Built in India"
                + "              </div>"
                + "            </td>"
                + "          </tr>"
                + "        </table>"
                + "      </td>"
                + "    </tr>"
                + "  </table>"
                + "</body>"
                + "</html>";
    }

    /**
     * Dispatches an invoice, estimate, or escalation payment reminder via SMTP
     * with optional PDF attachment and public pay-portal link.
     */
    public void sendInvoiceEmail(InvoiceResponse inv, User user, byte[] pdfBytes, EmailDispatchRequest req) {
        if (req == null || req.getToEmail() == null || req.getToEmail().isBlank()) {
            throw new BadRequestException("Recipient email is required.");
        }
        if (!mailEnabled) {
            throw new BadRequestException("Email service is disabled (mail.enabled=false).");
        }
        if (!isRelayConfigured() && !isSmtpConfigured()) {
            throw new BadRequestException("Email credentials are not configured on the server (configure SMTP or MAIL_RELAY_URL).");
        }

        String bizName = (user != null && user.getBusinessName() != null && !user.getBusinessName().trim().isEmpty())
                ? user.getBusinessName().trim() : "InvoiceMate Business";
        String docNum = inv.getInvoiceNumber() != null ? inv.getInvoiceNumber() : ("INV-" + inv.getId());
        String mode = req.getMode() != null ? req.getMode().trim().toUpperCase() : (inv.isEstimate() ? "ESTIMATE" : "INVOICE");

        String subject = (req.getSubject() != null && !req.getSubject().trim().isEmpty())
                ? req.getSubject().trim()
                : buildDefaultSubject(mode, docNum, bizName, inv.isEstimate());
        subject = subject.replace("\r", " ").replace("\n", " ");

        try {
            String ownerReplyEmail = null;
            if (user != null) {
                String candidate = (user.getBusinessEmail() != null && !user.getBusinessEmail().isBlank())
                        ? user.getBusinessEmail().trim() : user.getEmail();
                if (candidate != null && candidate.contains("@")) {
                    ownerReplyEmail = candidate;
                }
            }

            boolean hasPdf = req.isAttachPdf() && pdfBytes != null && pdfBytes.length > 0;
            String html = buildInvoiceEmailHtml(inv, bizName, mode, req.getMessage(), hasPdf, ownerReplyEmail);
            String textBody = buildInvoiceEmailText(inv, bizName, mode, req.getMessage(), hasPdf, ownerReplyEmail);

            String attachmentName = null;
            if (hasPdf) {
                String safeNum = docNum.replaceAll("[^a-zA-Z0-9._-]", "_");
                String prefix = inv.isEstimate() ? "Estimate_" : "Invoice_";
                attachmentName = prefix + safeNum + ".pdf";
            }

            dispatchEmailMessage(req.getToEmail().trim(), bizName, ownerReplyEmail, subject, textBody, html, attachmentName, hasPdf ? pdfBytes : null);
            log.info("Dispatched {} email for {} to {} via {} (pdfAttached={})",
                    mode, docNum, req.getToEmail(), isRelayConfigured() ? "HTTPS relay" : "SMTP", hasPdf);
        } catch (BadRequestException bre) {
            throw bre;
        } catch (Exception e) {
            log.error("Failed to send invoice email for {} to {}: {}", docNum, req.getToEmail(), e.getMessage());
            throw new BadRequestException("Could not send email: " + e.getMessage());
        }
    }

    public String buildDefaultSubject(String mode, String docNum, String bizName, boolean isEstimate) {
        return switch (mode) {
            case "REMINDER_UPCOMING" -> "Friendly Reminder: Invoice #" + docNum + " from " + bizName;
            case "REMINDER_DUE_TODAY" -> "Payment Due Today: Invoice #" + docNum + " from " + bizName;
            case "REMINDER_OVERDUE" -> "Overdue Notice: Invoice #" + docNum + " (" + bizName + ")";
            case "ESTIMATE" -> "Quotation / Estimate #" + docNum + " from " + bizName;
            default -> (isEstimate ? "Estimate #" : "Tax Invoice #") + docNum + " from " + bizName;
        };
    }

    private String buildInvoiceEmailText(InvoiceResponse inv, String bizName, String mode, String customMsg,
                                         boolean hasPdf, String ownerReplyEmail) {
        DateTimeFormatter df = DateTimeFormatter.ofPattern("dd MMM yyyy");
        String docDate = inv.getInvoiceDate() != null ? inv.getInvoiceDate().format(df) : "-";
        String dueDate = inv.getDueDate() != null ? inv.getDueDate().format(df) : "-";
        String docNum = inv.getInvoiceNumber() != null ? inv.getInvoiceNumber() : ("INV-" + inv.getId());
        String custName = (inv.getCustomerName() != null && !inv.getCustomerName().isBlank()) ? inv.getCustomerName() : "Valued Client";
        double balanceDue = Math.max(0.0, inv.getGrandTotal() - inv.getCreditedAmount() - inv.getAmountPaid());
        String currency = CurrencyUtil.normalizeOrDefault(inv.getCurrency());
        double payableNative = balanceDue > 0 ? balanceDue : inv.getGrandTotal();
        String totalFormatted = CurrencyUtil.formatAmount(inv.isEstimate() ? inv.getGrandTotal() : payableNative, currency, true);
        String msg = (customMsg != null && !customMsg.trim().isEmpty())
                ? customMsg.trim()
                : buildDefaultParagraph(inv, bizName, mode, dueDate, totalFormatted, docNum);

        StringBuilder sb = new StringBuilder();
        sb.append("Dear ").append(custName).append(",\n\n");
        sb.append(msg).append("\n\n");
        sb.append("Document #: ").append(docNum).append("\n");
        sb.append("Issue Date: ").append(docDate).append("\n");
        sb.append(inv.isEstimate() ? "Valid Until: " : "Due Date: ").append(dueDate).append("\n");
        sb.append(inv.isEstimate() ? "Estimated Total: " : "Amount Due: ").append(totalFormatted).append("\n");
        if (hasPdf) {
            sb.append("\nThe official PDF document is attached for your records.\n");
        }
        if (ownerReplyEmail != null && !ownerReplyEmail.isBlank()) {
            sb.append("Questions? Reply directly to this email or contact ").append(ownerReplyEmail).append(".\n");
        }
        return sb.toString();
    }

    private String buildDefaultParagraph(InvoiceResponse inv, String bizName, String mode,
                                         String dueDate, String balanceFormatted, String docNum) {
        return switch (mode) {
            case "REMINDER_UPCOMING" -> "This is a friendly reminder that Invoice #" + docNum + " is coming due on " + dueDate + ". The invoice summary and PDF are included below for your convenience.";
            case "REMINDER_DUE_TODAY" -> "This is a reminder that Invoice #" + docNum + " for " + balanceFormatted + " is due today (" + dueDate + "). Payment details and UPI QR are available in the attached PDF.";
            case "REMINDER_OVERDUE" -> "Our records indicate that Invoice #" + docNum + " (due " + dueDate + ") has an outstanding balance of " + balanceFormatted + ". Kindly review the attached invoice PDF at your convenience.";
            default -> (inv.isEstimate()
                    ? "Please find attached Quotation / Estimate #" + docNum + " from " + bizName + "."
                    : "Thank you for your business. Please find attached Tax Invoice #" + docNum + " from " + bizName + ".");
        };
    }

    private String buildInvoiceEmailHtml(InvoiceResponse inv, String bizName, String mode, String customMsg, boolean hasPdf, String ownerReplyEmail) {
        String accent = switch (mode) {
            case "REMINDER_DUE_TODAY" -> "#d97706";
            case "REMINDER_OVERDUE" -> "#dc2626";
            case "REMINDER_UPCOMING" -> "#0284c7";
            default -> "#205646";
        };
        String pillLabel = switch (mode) {
            case "REMINDER_UPCOMING" -> "UPCOMING PAYMENT REMINDER";
            case "REMINDER_DUE_TODAY" -> "PAYMENT DUE TODAY";
            case "REMINDER_OVERDUE" -> "OVERDUE PAYMENT NOTICE";
            case "ESTIMATE" -> "QUOTATION / ESTIMATE";
            default -> inv.isEstimate() ? "QUOTATION / ESTIMATE" : "TAX INVOICE";
        };

        DateTimeFormatter df = DateTimeFormatter.ofPattern("dd MMM yyyy");
        String docDate = inv.getInvoiceDate() != null ? inv.getInvoiceDate().format(df) : "-";
        String dueDate = inv.getDueDate() != null ? inv.getDueDate().format(df) : "-";
        String docNum = inv.getInvoiceNumber() != null ? inv.getInvoiceNumber() : ("INV-" + inv.getId());
        String custName = (inv.getCustomerName() != null && !inv.getCustomerName().isBlank()) ? inv.getCustomerName() : "Valued Client";

        double balanceDue = Math.max(0.0, inv.getGrandTotal() - inv.getCreditedAmount() - inv.getAmountPaid());
        String currency = CurrencyUtil.normalizeOrDefault(inv.getCurrency());
        boolean foreignCurrency = !"INR".equalsIgnoreCase(currency);
        double fxRate = inv.getExchangeRate() > 0 ? inv.getExchangeRate() : 1.0;
        double payableNative = balanceDue > 0 ? balanceDue : inv.getGrandTotal();
        String grandFormatted = CurrencyUtil.formatAmount(inv.getGrandTotal(), currency, true);
        String balanceFormatted = CurrencyUtil.formatAmount(payableNative, currency, true);

        String fxRateRowHtml = "";
        String inrEquivRowHtml = "";
        if (foreignCurrency) {
            String rateFormatted = formatRateInr(fxRate);
            String dateSuffix = inv.getExchangeRateDate() != null
                    ? " (" + escapeHtml(inv.getExchangeRateDate().format(df)) + ")" : "";
            fxRateRowHtml = "<tr><td style=\"color:#64748b;\">Billing Currency &amp; Locked FX</td><td align=\"right\" style=\"color:#334155;font-weight:600;\">"
                    + escapeHtml(currency) + " &bull; 1 " + escapeHtml(currency) + " = " + escapeHtml(rateFormatted) + dateSuffix + "</td></tr>";
            double inrEquiv = CurrencyUtil.round2((inv.isEstimate() ? inv.getGrandTotal() : payableNative) * fxRate);
            String inrEquivFormatted = CurrencyUtil.formatAmount(inrEquiv, "INR", true);
            inrEquivRowHtml = "<tr><td style=\"color:#64748b;font-size:12px;\">INR Equivalent (Locked Rate)</td>"
                    + "<td align=\"right\" style=\"color:#475569;font-size:12.5px;font-weight:700;\">&approx; " + escapeHtml(inrEquivFormatted) + "</td></tr>";
        }

        String defaultParagraph = buildDefaultParagraph(inv, bizName, mode, dueDate, balanceFormatted, docNum);

        String bodyText = (customMsg != null && !customMsg.trim().isEmpty()) ? customMsg.trim() : defaultParagraph;
        String bodyHtml = escapeHtml(bodyText).replace("\r\n", "\n").replace("\n", "<br>");

        String attachmentNoteHtml = hasPdf
                ? "<div style=\"background:#f0fdf4;border:1px solid #bbf7d0;border-radius:10px;padding:12px 16px;font-size:13px;color:#166534;margin-bottom:18px;\">The styled PDF copy (with full line items and payment details) is attached to this email.</div>"
                : "";

        String replyInfoHtml = (ownerReplyEmail != null && !ownerReplyEmail.isBlank())
                ? "<div style=\"font-size:12.5px;color:#64748b;line-height:1.55;\">For billing queries or payment confirmation, simply reply to this email (<strong style=\"color:#334155;\">" + escapeHtml(ownerReplyEmail) + "</strong>).</div>"
                : "<div style=\"font-size:12.5px;color:#64748b;line-height:1.55;\">Thank you for your business with <strong>" + escapeHtml(bizName) + "</strong>.</div>";

        return "<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"UTF-8\"></head>"
                + "<body style=\"margin:0;padding:0;background:#f1f5f9;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;color:#1e293b;\">"
                + "<table width=\"100%\" border=\"0\" cellspacing=\"0\" cellpadding=\"0\" style=\"padding:32px 16px;background:#f1f5f9;\"><tr><td align=\"center\">"
                + "<table width=\"100%\" border=\"0\" cellspacing=\"0\" cellpadding=\"0\" style=\"max-width:600px;background:#ffffff;border-radius:16px;overflow:hidden;border:1px solid #e2e8f0;box-shadow:0 8px 24px rgba(15,23,42,0.06);\">"
                + "<tr><td style=\"background:" + accent + ";padding:28px 32px;color:#ffffff;\">"
                + "<div style=\"font-size:11px;font-weight:700;letter-spacing:0.1em;opacity:0.88;text-transform:uppercase;margin-bottom:6px;\">" + pillLabel + "</div>"
                + "<div style=\"font-size:22px;font-weight:800;letter-spacing:-0.3px;\">" + escapeHtml(bizName) + "</div>"
                + "</td></tr>"
                + "<tr><td style=\"padding:30px 32px;\">"
                + "<p style=\"font-size:15px;font-weight:600;color:#0f172a;margin:0 0 12px 0;\">Dear " + escapeHtml(custName) + ",</p>"
                + "<div style=\"font-size:14.5px;line-height:1.68;color:#334155;margin:0 0 24px 0;\">" + bodyHtml + "</div>"
                + "<table width=\"100%\" border=\"0\" cellspacing=\"0\" cellpadding=\"0\" style=\"background:#f8fafc;border:1px solid #e2e8f0;border-radius:12px;margin-bottom:20px;\">"
                + "<tr><td style=\"padding:18px 20px;\">"
                + "<table width=\"100%\" border=\"0\" cellspacing=\"0\" cellpadding=\"4\" style=\"font-size:13.5px;\">"
                + "<tr><td style=\"color:#64748b;\">Document Number</td><td align=\"right\" style=\"font-weight:700;color:#0f172a;\">#" + escapeHtml(docNum) + "</td></tr>"
                + "<tr><td style=\"color:#64748b;\">Issue Date</td><td align=\"right\" style=\"color:#334155;\">" + escapeHtml(docDate) + "</td></tr>"
                + "<tr><td style=\"color:#64748b;\">" + (inv.isEstimate() ? "Valid Until" : "Due Date") + "</td><td align=\"right\" style=\"color:#334155;\">" + escapeHtml(dueDate) + "</td></tr>"
                + fxRateRowHtml
                + "<tr><td style=\"color:#64748b;padding-top:10px;border-top:1px solid #e2e8f0;\"><strong>" + (inv.isEstimate() ? "Estimated Total" : "Amount Due") + "</strong></td>"
                + "<td align=\"right\" style=\"padding-top:10px;border-top:1px solid #e2e8f0;font-size:16px;font-weight:800;color:" + accent + ";\">" + escapeHtml(inv.isEstimate() ? grandFormatted : balanceFormatted) + "</td></tr>"
                + inrEquivRowHtml
                + "</table></td></tr></table>"
                + attachmentNoteHtml
                + replyInfoHtml
                + "</td></tr>"
                + "<tr><td style=\"background:#0f172a;padding:18px 32px;text-align:center;font-size:12px;color:#94a3b8;\">"
                + "Sent via InvoiceMate &bull; GST-Ready Billing</td></tr>"
                + "</table></td></tr></table></body></html>";
    }

    private String formatRateInr(double rate) {
        String raw = String.format(Locale.US, "%.4f", Math.max(0.0, rate))
                .replaceAll("0+$", "")
                .replaceAll("\\.$", "");
        if (!raw.contains(".")) {
            raw += ".00";
        } else if (raw.length() - raw.indexOf('.') == 2) {
            raw += "0";
        }
        return "\u20B9" + raw;
    }

    private String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
