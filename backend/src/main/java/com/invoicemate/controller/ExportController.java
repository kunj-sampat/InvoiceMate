package com.invoicemate.controller;

import com.invoicemate.model.Expense;
import com.invoicemate.model.User;
import com.invoicemate.service.ExportService;
import com.invoicemate.service.PdfService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/export")
public class ExportController {

    private static final MediaType XLSX_MEDIA_TYPE = MediaType.parseMediaType(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final ExportService exportService;
    private final PdfService pdfService;

    public ExportController(ExportService exportService) {
        this(exportService, null);
    }

    @Autowired
    public ExportController(ExportService exportService, @Autowired(required = false) PdfService pdfService) {
        this.exportService = exportService;
        this.pdfService = pdfService;
    }

    private Long getUserId() {
        return (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
    }

    private ResponseEntity<byte[]> xlsxResponse(byte[] bytes, String filename) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(XLSX_MEDIA_TYPE);
        headers.setContentDispositionFormData("filename", filename);
        return ResponseEntity.ok().headers(headers).body(bytes);
    }

    @GetMapping("/invoices/xlsx")
    public ResponseEntity<byte[]> exportInvoicesXlsx(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to,
            @RequestParam(required = false) Boolean isEstimate) {
        byte[] data = exportService.exportInvoicesXlsx(getUserId(), search, status, from, to, isEstimate);
        return xlsxResponse(data, "InvoiceMate_Invoices_" + LocalDate.now() + ".xlsx");
    }

    @GetMapping("/expenses/xlsx")
    public ResponseEntity<byte[]> exportExpensesXlsx(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to,
            @RequestParam(required = false) String search) {
        byte[] data = exportService.exportExpensesXlsx(getUserId(), category, from, to, search);
        return xlsxResponse(data, "InvoiceMate_Expenses_" + LocalDate.now() + ".xlsx");
    }

    @GetMapping("/expenses/pdf")
    public ResponseEntity<byte[]> exportExpensesPdf(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to,
            @RequestParam(required = false) String search) {
        if (pdfService == null) {
            throw new IllegalStateException("PdfService is unavailable");
        }
        Long userId = getUserId();
        List<Expense> expenses = exportService.findFilteredExpenses(userId, category, from, to, search);
        User user = exportService.findUser(userId);
        String catLabel = (category != null && !category.isBlank()) ? "Category: " + category : "All Categories";
        byte[] pdf = pdfService.generateExpensesPdf(user, expenses, catLabel);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentDispositionFormData("filename", "InvoiceMate_Expenses_" + LocalDate.now() + ".pdf");
        return ResponseEntity.ok().headers(headers).body(pdf);
    }

    @GetMapping("/customers/xlsx")
    public ResponseEntity<byte[]> exportCustomersXlsx() {
        byte[] data = exportService.exportCustomersXlsx(getUserId());
        return xlsxResponse(data, "InvoiceMate_Customers_" + LocalDate.now() + ".xlsx");
    }

    @GetMapping("/products/xlsx")
    public ResponseEntity<byte[]> exportProductsXlsx() {
        byte[] data = exportService.exportProductsXlsx(getUserId());
        return xlsxResponse(data, "InvoiceMate_ProductCatalog_" + LocalDate.now() + ".xlsx");
    }

    @GetMapping("/stocks/xlsx")
    public ResponseEntity<byte[]> exportStocksXlsx() {
        byte[] data = exportService.exportLowStockRadarXlsx(getUserId());
        return xlsxResponse(data, "InvoiceMate_LowStock_Radar_" + LocalDate.now() + ".xlsx");
    }

    @GetMapping("/gst/xlsx")
    public ResponseEntity<byte[]> exportGstXlsx(
            @RequestParam(required = false) String periodType,
            @RequestParam(required = false) Integer year,
            @RequestParam(required = false) String quarter,
            @RequestParam(required = false) Integer month) {
        byte[] data = exportService.exportGstReportXlsx(getUserId(), periodType, year, quarter, month);
        String suffix = (year != null ? year : LocalDate.now().getYear()) + "_" + (periodType != null ? periodType : "QUARTER");
        if ("QUARTER".equalsIgnoreCase(periodType != null ? periodType : "QUARTER") && quarter != null) suffix += "_" + quarter;
        if ("MONTH".equalsIgnoreCase(periodType) && month != null) suffix += "_Month" + month;
        return xlsxResponse(data, "InvoiceMate_GST_Report_" + suffix + ".xlsx");
    }

    @GetMapping("/invoices/csv")
    public ResponseEntity<byte[]> exportInvoicesCsv() {
        String csv = exportService.exportInvoicesCsv(getUserId());
        byte[] data = csv.getBytes(StandardCharsets.UTF_8);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType("text/csv; charset=UTF-8"));
        headers.setContentDispositionFormData("filename", "invoices_export_" + LocalDate.now() + ".csv");
        return ResponseEntity.ok().headers(headers).body(data);
    }

    @GetMapping("/customers/csv")
    public ResponseEntity<byte[]> exportCustomersCsv() {
        String csv = exportService.exportCustomersCsv(getUserId());
        byte[] data = csv.getBytes(StandardCharsets.UTF_8);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType("text/csv; charset=UTF-8"));
        headers.setContentDispositionFormData("filename", "customers_export_" + LocalDate.now() + ".csv");
        return ResponseEntity.ok().headers(headers).body(data);
    }

    @GetMapping("/backup/json")
    public ResponseEntity<byte[]> exportBackupJson() throws Exception {
        byte[] json = exportService.exportFullBackupJson(getUserId());

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setContentDispositionFormData("filename", "invoicemate_backup_" + LocalDate.now() + ".json");
        return ResponseEntity.ok().headers(headers).body(json);
    }
}
