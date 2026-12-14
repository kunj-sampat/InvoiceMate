package com.invoicemate.controller;

import com.invoicemate.dto.BulkInvoiceRequest;
import com.invoicemate.dto.EmailDispatchRequest;
import com.invoicemate.dto.InvoiceRequest;
import com.invoicemate.dto.InvoiceResponse;
import com.invoicemate.dto.PagedResponse;
import com.invoicemate.model.InvoiceActivity;
import com.invoicemate.model.User;
import com.invoicemate.repository.InvoiceActivityRepository;
import com.invoicemate.service.EmailService;
import com.invoicemate.service.ExportService;
import com.invoicemate.service.InvoiceService;
import com.invoicemate.service.PaymentService;
import com.invoicemate.service.PdfService;
import com.invoicemate.service.UserService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@RestController
@RequestMapping("/api/invoices")
public class InvoiceController {

    private final InvoiceService invoiceService;
    private final InvoiceActivityRepository activityRepository;
    private final PdfService pdfService;
    private final UserService userService;
    private final PaymentService paymentService;
    private final EmailService emailService;
    private final ExportService exportService;

    public InvoiceController(InvoiceService invoiceService, InvoiceActivityRepository activityRepository,
                             PdfService pdfService, UserService userService, PaymentService paymentService,
                             EmailService emailService) {
        this(invoiceService, activityRepository, pdfService, userService, paymentService, emailService, null);
    }

    @Autowired
    public InvoiceController(InvoiceService invoiceService, InvoiceActivityRepository activityRepository,
                             PdfService pdfService, UserService userService, PaymentService paymentService,
                             EmailService emailService,
                             @Autowired(required = false) ExportService exportService) {
        this.invoiceService = invoiceService;
        this.activityRepository = activityRepository;
        this.pdfService = pdfService;
        this.userService = userService;
        this.paymentService = paymentService;
        this.emailService = emailService;
        this.exportService = exportService;
    }

    private Long getUserId() {
        return (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
    }

    @GetMapping
    public List<InvoiceResponse> getInvoices(
            @RequestParam(required = false) Boolean isEstimate,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to) {
        return invoiceService.getInvoices(getUserId(), status, search, from, to, isEstimate != null ? isEstimate : false);
    }

    @GetMapping("/paged")
    public PagedResponse<InvoiceResponse> getInvoicesPaged(
            @RequestParam(required = false) Boolean isEstimate,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return invoiceService.getInvoicesPaged(
                getUserId(), status, search, from, to,
                isEstimate != null ? isEstimate : false, page, size);
    }

    @PostMapping
    public InvoiceResponse createInvoice(@Valid @RequestBody InvoiceRequest req) {
        return invoiceService.createInvoice(getUserId(), req);
    }

    @GetMapping("/{id}")
    public InvoiceResponse getInvoice(@PathVariable Long id) {
        return invoiceService.getInvoice(getUserId(), id);
    }

    @PutMapping("/{id}")
    public InvoiceResponse updateInvoice(@PathVariable Long id, @Valid @RequestBody InvoiceRequest req) {
        return invoiceService.updateInvoice(getUserId(), id, req);
    }

    @DeleteMapping("/{id}")
    public void deleteInvoice(@PathVariable Long id) {
        invoiceService.deleteInvoice(getUserId(), id);
    }

    @PostMapping("/{id}/duplicate")
    public InvoiceResponse duplicateInvoice(@PathVariable Long id) {
        return invoiceService.duplicateInvoice(getUserId(), id);
    }

    @PostMapping("/{id}/convert")
    public InvoiceResponse convertEstimateToInvoice(@PathVariable Long id) {
        return invoiceService.convertEstimateToInvoice(getUserId(), id);
    }

    @GetMapping("/{id}/activities")
    public List<InvoiceActivity> getActivities(@PathVariable Long id) {
        // Verify ownership before returning activity timeline
        invoiceService.getInvoice(getUserId(), id);
        return activityRepository.findByInvoiceIdOrderByCreatedAtDesc(id);
    }

    @GetMapping("/{id}/pdf")
    public ResponseEntity<byte[]> getPdf(@PathVariable Long id) {
        Long userId = getUserId();
        InvoiceService.InvoicePdfBundle bundle = invoiceService.getInvoicePdfBundle(userId, id);
        InvoiceResponse inv = bundle.invoice();
        byte[] pdf = pdfService.generatePdf(inv, bundle.user());
        
        String prefix = inv.isEstimate() ? "Estimate_" : "Invoice_";
        String safeNum = (inv.getInvoiceNumber() != null ? inv.getInvoiceNumber() : String.valueOf(id))
                .replaceAll("[^a-zA-Z0-9._-]", "_");
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentDispositionFormData("filename", prefix + safeNum + ".pdf");
        return ResponseEntity.ok().headers(headers).body(pdf);
    }

    @PostMapping("/bulk/mark-paid")
    public Map<String, Object> bulkMarkPaid(@Valid @RequestBody BulkInvoiceRequest req) {
        return paymentService.bulkMarkPaid(
                getUserId(), req.getIds(), req.getPaymentMethod(), req.getPaymentDate(), req.getNotes());
    }

    @PostMapping("/bulk/delete")
    public Map<String, Object> bulkDelete(@Valid @RequestBody BulkInvoiceRequest req) {
        int deleted = invoiceService.bulkDeleteInvoices(getUserId(), req.getIds());
        return Map.of("deletedCount", deleted);
    }

    @PostMapping("/bulk/pdf-zip")
    public ResponseEntity<byte[]> bulkPdfZip(@Valid @RequestBody BulkInvoiceRequest req) throws Exception {
        Long userId = getUserId();
        List<InvoiceResponse> invoices = invoiceService.getInvoicesByIds(userId, req.getIds(), 25);
        User user = userService.getUserById(userId);

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        Set<String> usedNames = new HashSet<>();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            for (InvoiceResponse inv : invoices) {
                byte[] pdf = pdfService.generatePdf(inv, user);
                String safeNum = (inv.getInvoiceNumber() != null ? inv.getInvoiceNumber() : String.valueOf(inv.getId()))
                        .replaceAll("[^a-zA-Z0-9._-]", "_");
                String prefix = inv.isEstimate() ? "Estimate_" : "Invoice_";
                String entryName = prefix + safeNum + ".pdf";
                if (!usedNames.add(entryName)) {
                    entryName = "invoice_" + safeNum + "_" + inv.getId() + ".pdf";
                    usedNames.add(entryName);
                }
                zos.putNextEntry(new ZipEntry(entryName));
                zos.write(pdf);
                zos.closeEntry();
            }
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType("application/zip"));
        headers.setContentDispositionFormData("filename", "invoices_batch_" + LocalDate.now() + ".zip");
        return ResponseEntity.ok().headers(headers).body(baos.toByteArray());
    }

    @PostMapping("/bulk/csv")
    public ResponseEntity<byte[]> bulkCsv(@Valid @RequestBody BulkInvoiceRequest req) {
        Long userId = getUserId();
        List<InvoiceResponse> invoices = invoiceService.getInvoicesByIds(userId, req.getIds(), 100);
        StringBuilder sb = new StringBuilder();
        sb.append("Invoice Number,Customer,Date,Due Date,Currency,Exchange Rate,Subtotal,Discount,GST,Grand Total,INR Equivalent,Amount Paid,Credited,Balance Due,Status\n");
        for (InvoiceResponse inv : invoices) {
            double balance = Math.max(0.0, inv.getGrandTotal() - inv.getCreditedAmount() - inv.getAmountPaid());
            sb.append(csvCell(inv.getInvoiceNumber())).append(',')
              .append(csvCell(inv.getCustomerName())).append(',')
              .append(inv.getInvoiceDate() != null ? inv.getInvoiceDate() : "").append(',')
              .append(inv.getDueDate() != null ? inv.getDueDate() : "").append(',')
              .append(csvCell(inv.getCurrency())).append(',')
              .append(String.format(Locale.US, "%.4f", inv.getExchangeRate())).append(',')
              .append(String.format(Locale.US, "%.2f", inv.getSubtotal())).append(',')
              .append(String.format(Locale.US, "%.2f", inv.getDiscountAmount())).append(',')
              .append(String.format(Locale.US, "%.2f", inv.getGstAmount())).append(',')
              .append(String.format(Locale.US, "%.2f", inv.getGrandTotal())).append(',')
              .append(String.format(Locale.US, "%.2f", inv.getInrGrandTotal())).append(',')
              .append(String.format(Locale.US, "%.2f", inv.getAmountPaid())).append(',')
              .append(String.format(Locale.US, "%.2f", inv.getCreditedAmount())).append(',')
              .append(String.format(Locale.US, "%.2f", balance)).append(',')
              .append(csvCell(inv.getStatus())).append('\n');
        }
        byte[] data = sb.toString().getBytes(StandardCharsets.UTF_8);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType("text/csv; charset=UTF-8"));
        headers.setContentDispositionFormData("filename", "selected_invoices_" + LocalDate.now() + ".csv");
        return ResponseEntity.ok().headers(headers).body(data);
    }

    @PostMapping("/bulk/xlsx")
    public ResponseEntity<byte[]> bulkXlsx(@Valid @RequestBody BulkInvoiceRequest req) {
        if (exportService == null) {
            throw new IllegalStateException("ExportService unavailable");
        }
        byte[] data = exportService.exportInvoicesXlsxByIds(getUserId(), req.getIds());
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
        headers.setContentDispositionFormData("filename", "InvoiceMate_Selected_Invoices_" + LocalDate.now() + ".xlsx");
        return ResponseEntity.ok().headers(headers).body(data);
    }

    private String csvCell(String val) {
        if (val == null) return "";
        String cleaned = val.replace("\"", "\"\"");
        return "\"" + cleaned + "\"";
    }

    @PostMapping("/{id}/email")
    public Map<String, Object> sendInvoiceEmail(
            @PathVariable Long id,
            @Valid @RequestBody EmailDispatchRequest req) {
        Long userId = getUserId();
        InvoiceService.InvoicePdfBundle bundle = invoiceService.getInvoicePdfBundle(userId, id);
        InvoiceResponse inv = bundle.invoice();
        User user = bundle.user() != null ? bundle.user() : userService.getUserById(userId);
        byte[] pdfBytes = req.isAttachPdf() ? pdfService.generatePdf(inv, user) : null;

        emailService.sendInvoiceEmail(inv, user, pdfBytes, req);

        String mode = req.getMode() != null ? req.getMode().trim().toUpperCase() : "INVOICE";
        String modeLabel = switch (mode) {
            case "REMINDER_UPCOMING" -> "Stage 1 Polite Reminder emailed to ";
            case "REMINDER_DUE_TODAY" -> "Stage 2 Due Today Reminder emailed to ";
            case "REMINDER_OVERDUE" -> "Stage 3 Overdue Escalation emailed to ";
            case "ESTIMATE" -> "Estimate emailed to ";
            default -> (inv.isEstimate() ? "Estimate emailed to " : "Invoice emailed to ");
        };

        InvoiceActivity act = new InvoiceActivity();
        act.setInvoiceId(inv.getId());
        act.setDescription(modeLabel + req.getToEmail().trim() + (req.isAttachPdf() ? " (PDF attached)" : ""));
        act = activityRepository.save(act);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "sent");
        out.put("to", req.getToEmail().trim());
        out.put("mode", mode);
        out.put("attachedPdf", req.isAttachPdf());
        out.put("activity", act);
        return out;
    }
}
