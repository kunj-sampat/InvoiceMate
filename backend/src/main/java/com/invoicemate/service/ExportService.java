package com.invoicemate.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.invoicemate.config.CurrencyUtil;
import com.invoicemate.dto.GstInvoiceRecordDto;
import com.invoicemate.dto.GstQuarterlyResponse;
import com.invoicemate.model.*;
import com.invoicemate.repository.*;
import com.invoicemate.service.XlsxWorkbookBuilder.CellKind;
import com.invoicemate.service.XlsxWorkbookBuilder.ColumnSpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class ExportService {

    private static final DateTimeFormatter META_DATE_FMT = DateTimeFormatter.ofPattern("dd MMM yyyy");

    private final UserRepository userRepository;
    private final InvoiceRepository invoiceRepository;
    private final InvoiceItemRepository invoiceItemRepository;
    private final CustomerRepository customerRepository;
    private final ProductRepository productRepository;
    private final ExpenseRepository expenseRepository;
    private final RecurringInvoiceRepository recurringInvoiceRepository;
    private final PaymentRepository paymentRepository;
    private final ReportService reportService;
    private final ObjectMapper objectMapper;

    public ExportService(UserRepository userRepository,
                         InvoiceRepository invoiceRepository,
                         InvoiceItemRepository invoiceItemRepository,
                         CustomerRepository customerRepository,
                         ProductRepository productRepository,
                         ExpenseRepository expenseRepository,
                         RecurringInvoiceRepository recurringInvoiceRepository,
                         PaymentRepository paymentRepository) {
        this(userRepository, invoiceRepository, invoiceItemRepository, customerRepository,
                productRepository, expenseRepository, recurringInvoiceRepository, paymentRepository, null);
    }

    @Autowired
    public ExportService(UserRepository userRepository,
                         InvoiceRepository invoiceRepository,
                         InvoiceItemRepository invoiceItemRepository,
                         CustomerRepository customerRepository,
                         ProductRepository productRepository,
                         ExpenseRepository expenseRepository,
                         RecurringInvoiceRepository recurringInvoiceRepository,
                         PaymentRepository paymentRepository,
                         @Autowired(required = false) ReportService reportService) {
        this.userRepository = userRepository;
        this.invoiceRepository = invoiceRepository;
        this.invoiceItemRepository = invoiceItemRepository;
        this.customerRepository = customerRepository;
        this.productRepository = productRepository;
        this.expenseRepository = expenseRepository;
        this.recurringInvoiceRepository = recurringInvoiceRepository;
        this.paymentRepository = paymentRepository;
        this.reportService = reportService;

        this.objectMapper = new ObjectMapper();
        this.objectMapper.registerModule(new JavaTimeModule());
        this.objectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        this.objectMapper.enable(SerializationFeature.INDENT_OUTPUT);
    }

    public String exportInvoicesCsv(Long userId) {
        List<Invoice> invoices = invoiceRepository.findByUserIdOrderByCreatedAtDesc(userId);
        Map<Long, String> customerMap = new HashMap<>();
        customerRepository.findByUserId(userId).forEach(c -> customerMap.put(c.getId(), c.getName()));

        StringBuilder sb = new StringBuilder();
        sb.append("Invoice Number,Date,Due Date,Customer Name,Type,Currency,Exchange Rate,Status,Subtotal,Discount %,Discount Amount,GST %,GST Amount,Grand Total,INR Equivalent,Amount Paid,Balance Due,Notes\n");

        for (Invoice inv : invoices) {
            String custName = customerMap.getOrDefault(inv.getCustomerId(), "Unknown");
            double balance = Math.max(0, inv.getGrandTotal() - inv.getAmountPaid());
            sb.append(escapeCsv(inv.getInvoiceNumber())).append(",")
              .append(inv.getInvoiceDate() != null ? inv.getInvoiceDate().toString() : "").append(",")
              .append(inv.getDueDate() != null ? inv.getDueDate().toString() : "").append(",")
              .append(escapeCsv(custName)).append(",")
              .append(inv.isEstimate() ? "ESTIMATE" : "INVOICE").append(",")
              .append(escapeCsv(inv.getCurrency())).append(",")
              .append(String.format(Locale.US, "%.4f", inv.getExchangeRate())).append(",")
              .append(escapeCsv(inv.getStatus())).append(",")
              .append(String.format(Locale.US, "%.2f", inv.getSubtotal())).append(",")
              .append(String.format(Locale.US, "%.2f", inv.getDiscountPercent())).append(",")
              .append(String.format(Locale.US, "%.2f", inv.getDiscountAmount())).append(",")
              .append(String.format(Locale.US, "%.2f", inv.getGstPercent())).append(",")
              .append(String.format(Locale.US, "%.2f", inv.getGstAmount())).append(",")
              .append(String.format(Locale.US, "%.2f", inv.getGrandTotal())).append(",")
              .append(String.format(Locale.US, "%.2f", inv.getInrGrandTotal())).append(",")
              .append(String.format(Locale.US, "%.2f", inv.getAmountPaid())).append(",")
              .append(String.format(Locale.US, "%.2f", balance)).append(",")
              .append(escapeCsv(inv.getNotes() != null ? inv.getNotes() : "")).append("\n");
        }

        return sb.toString();
    }

    public String exportCustomersCsv(Long userId) {
        List<Customer> customers = customerRepository.findByUserId(userId);
        StringBuilder sb = new StringBuilder();
        sb.append("Name,Email,Phone,Address,Created At\n");

        for (Customer c : customers) {
            sb.append(escapeCsv(c.getName())).append(",")
              .append(escapeCsv(c.getEmail() != null ? c.getEmail() : "")).append(",")
              .append(escapeCsv(c.getPhone() != null ? c.getPhone() : "")).append(",")
              .append(escapeCsv(c.getAddress() != null ? c.getAddress() : "")).append(",")
              .append(c.getCreatedAt() != null ? c.getCreatedAt().toString() : "").append("\n");
        }

        return sb.toString();
    }

    public byte[] exportInvoicesXlsx(Long userId, String search, String status, LocalDate from, LocalDate to, Boolean isEstimate) {
        List<Invoice> invoices = new ArrayList<>(invoiceRepository.findByUserIdOrderByCreatedAtDesc(userId));
        if (isEstimate != null) {
            boolean target = isEstimate;
            invoices.removeIf(i -> i.isEstimate() != target);
        }
        if (status != null && !status.trim().isEmpty()) {
            String norm = status.trim().toUpperCase(Locale.ROOT).replace(" ", "_");
            invoices.removeIf(i -> {
                String s = i.getStatus() != null ? i.getStatus().trim().toUpperCase(Locale.ROOT).replace(" ", "_") : "";
                return !s.equals(norm);
            });
        }
        if (from != null) {
            invoices.removeIf(i -> i.getInvoiceDate() == null || i.getInvoiceDate().isBefore(from));
        }
        if (to != null) {
            invoices.removeIf(i -> i.getInvoiceDate() == null || i.getInvoiceDate().isAfter(to));
        }

        Map<Long, String> customerMap = loadCustomerNameMap(userId);
        if (search != null && !search.trim().isEmpty()) {
            String q = search.trim().toLowerCase(Locale.ROOT);
            invoices.removeIf(i -> {
                boolean matchNum = i.getInvoiceNumber() != null && i.getInvoiceNumber().toLowerCase(Locale.ROOT).contains(q);
                String custName = resolveCustomerDisplayName(i, customerMap);
                boolean matchCust = custName.toLowerCase(Locale.ROOT).contains(q);
                return !matchNum && !matchCust;
            });
        }

        return buildInvoicesWorkbook(userId, invoices, customerMap,
                Boolean.TRUE.equals(isEstimate) ? "InvoiceMate — Estimates Register" : "InvoiceMate — Invoices Register",
                Boolean.TRUE.equals(isEstimate) ? "Estimates" : "Invoices");
    }

    public byte[] exportInvoicesXlsxByIds(Long userId, List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return buildInvoicesWorkbook(userId, List.of(), loadCustomerNameMap(userId),
                    "InvoiceMate — Selected Invoices", "Selected Invoices");
        }
        List<Invoice> owned = new ArrayList<>();
        for (Long id : ids) {
            if (id == null) continue;
            invoiceRepository.findById(id)
                    .filter(inv -> Objects.equals(inv.getUserId(), userId))
                    .ifPresent(owned::add);
        }
        return buildInvoicesWorkbook(userId, owned, loadCustomerNameMap(userId),
                "InvoiceMate — Selected Invoices Export", "Selected Invoices");
    }

    private byte[] buildInvoicesWorkbook(Long userId, List<Invoice> invoices, Map<Long, String> customerMap,
                                         String title, String sheetName) {
        String bizName = resolveBusinessLabel(userId);
        List<ColumnSpec> columns = List.of(
                new ColumnSpec("Invoice #", CellKind.TEXT, 14),
                new ColumnSpec("Customer Name", CellKind.TEXT, 22),
                new ColumnSpec("Invoice Date", CellKind.TEXT, 13),
                new ColumnSpec("Due Date", CellKind.TEXT, 13),
                new ColumnSpec("Currency", CellKind.TEXT, 10),
                new ColumnSpec("FX Rate", CellKind.DECIMAL, 11),
                new ColumnSpec("Subtotal", CellKind.DECIMAL, 13),
                new ColumnSpec("GST / Tax", CellKind.DECIMAL, 13),
                new ColumnSpec("Billed Amount", CellKind.DECIMAL, 15),
                new ColumnSpec("INR Equivalent", CellKind.DECIMAL, 16),
                new ColumnSpec("Amount Paid", CellKind.DECIMAL, 14),
                new ColumnSpec("Credited", CellKind.DECIMAL, 12),
                new ColumnSpec("Balance Due", CellKind.DECIMAL, 14),
                new ColumnSpec("Status", CellKind.STATUS, 15),
                new ColumnSpec("Notes", CellKind.TEXT, 26)
        );

        List<List<Object>> rows = new ArrayList<>(invoices.size());
        double sumInrGrand = 0.0;
        double sumPaidInr = 0.0;
        double sumBalanceInr = 0.0;

        for (Invoice inv : invoices) {
            String custName = resolveCustomerDisplayName(inv, customerMap);
            String curr = CurrencyUtil.normalizeOrDefault(inv.getCurrency());
            double fx = ("INR".equals(curr) || inv.getExchangeRate() <= 0) ? 1.0 : inv.getExchangeRate();
            double inrEq = inv.getInrGrandTotal() > 0 ? inv.getInrGrandTotal() : (inv.getGrandTotal() * fx);
            double balance = Math.max(0.0, inv.getGrandTotal() - inv.getCreditedAmount() - inv.getAmountPaid());
            sumInrGrand += inrEq;
            sumPaidInr += inv.toInr(inv.getAmountPaid());
            sumBalanceInr += inv.toInr(balance);

            rows.add(Arrays.asList(
                    inv.getInvoiceNumber() != null ? inv.getInvoiceNumber() : ("INV-" + inv.getId()),
                    custName,
                    inv.getInvoiceDate() != null ? inv.getInvoiceDate().toString() : "",
                    inv.getDueDate() != null ? inv.getDueDate().toString() : "",
                    curr,
                    fx,
                    inv.getSubtotal(),
                    inv.getGstAmount(),
                    inv.getGrandTotal(),
                    inrEq,
                    inv.getAmountPaid(),
                    inv.getCreditedAmount(),
                    balance,
                    inv.getStatus() != null ? inv.getStatus() : "PENDING",
                    inv.getNotes() != null ? inv.getNotes() : ""
            ));
        }

        List<Object> totals = Arrays.asList(
                "TOTAL (" + invoices.size() + ")", "", "", "", "INR", "",
                "", "", "", sumInrGrand, sumPaidInr, "", sumBalanceInr, "", ""
        );
        String subtitle = bizName + "  •  Generated on " + LocalDate.now().format(META_DATE_FMT)
                + "  •  Records: " + invoices.size();
        return XlsxWorkbookBuilder.buildStyledSheet(sheetName, title, subtitle, columns, rows, totals);
    }

    public List<Expense> findFilteredExpenses(Long userId, String category, LocalDate from, LocalDate to, String search) {
        String cat = category != null ? category.trim() : "";
        String q = search != null ? search.trim() : "";
        LocalDate fromDate = from != null ? from : LocalDate.of(1900, 1, 1);
        LocalDate toDate = to != null ? to : LocalDate.of(2999, 12, 31);
        return expenseRepository.searchAndFilter(userId, cat, q, fromDate, toDate);
    }

    public User findUser(Long userId) {
        return userRepository.findById(userId).orElse(null);
    }

    public byte[] exportExpensesXlsx(Long userId, String category, LocalDate from, LocalDate to, String search) {
        List<Expense> list = findFilteredExpenses(userId, category, from, to, search);
        String bizName = resolveBusinessLabel(userId);

        List<ColumnSpec> columns = List.of(
                new ColumnSpec("Date", CellKind.TEXT, 13),
                new ColumnSpec("Title / Vendor", CellKind.TEXT, 24),
                new ColumnSpec("Category", CellKind.TEXT, 16),
                new ColumnSpec("Payment Method", CellKind.TEXT, 16),
                new ColumnSpec("Amount (INR)", CellKind.DECIMAL, 16),
                new ColumnSpec("Notes & ITC Reference", CellKind.TEXT, 32)
        );

        List<List<Object>> rows = new ArrayList<>(list.size());
        double totalAmt = 0.0;
        for (Expense e : list) {
            double amt = e.getAmount() != null ? e.getAmount() : 0.0;
            totalAmt += amt;
            rows.add(Arrays.asList(
                    e.getExpenseDate() != null ? e.getExpenseDate().toString() : "",
                    e.getTitle() != null ? e.getTitle() : "",
                    e.getCategory() != null ? e.getCategory() : "Other",
                    e.getPaymentMethod() != null ? e.getPaymentMethod() : "Bank Transfer",
                    amt,
                    e.getNotes() != null ? e.getNotes() : ""
            ));
        }

        List<Object> totals = Arrays.asList("TOTAL (" + list.size() + ")", "", "", "INR", totalAmt, "");
        String subtitle = bizName + "  •  Generated on " + LocalDate.now().format(META_DATE_FMT)
                + "  •  Expense Entries: " + list.size();
        return XlsxWorkbookBuilder.buildStyledSheet(
                "Expenses", "InvoiceMate — Expense Register", subtitle, columns, rows, totals);
    }

    public byte[] exportCustomersXlsx(Long userId) {
        List<Customer> customers = customerRepository.findByUserId(userId);
        List<Invoice> invoices = invoiceRepository.findByUserIdOrderByCreatedAtDesc(userId);
        Map<Long, double[]> statsByCustomer = new HashMap<>();
        for (Invoice inv : invoices) {
            if (inv.getCustomerId() == null || inv.isEstimate() || inv.isDraft()) continue;
            double[] st = statsByCustomer.computeIfAbsent(inv.getCustomerId(), k -> new double[3]);
            st[0] += 1;
            double billed = inv.toInr(Math.max(0.0, inv.getGrandTotal() - inv.getCreditedAmount()));
            double paid = inv.toInr(inv.getAmountPaid());
            st[1] += billed;
            st[2] += paid;
        }

        String bizName = resolveBusinessLabel(userId);
        List<ColumnSpec> columns = List.of(
                new ColumnSpec("Customer Name", CellKind.TEXT, 22),
                new ColumnSpec("Email", CellKind.TEXT, 24),
                new ColumnSpec("Phone", CellKind.TEXT, 16),
                new ColumnSpec("GSTIN", CellKind.TEXT, 18),
                new ColumnSpec("Address", CellKind.TEXT, 28),
                new ColumnSpec("Invoices", CellKind.INTEGER, 10),
                new ColumnSpec("Total Billed (INR)", CellKind.DECIMAL, 16),
                new ColumnSpec("Total Paid (INR)", CellKind.DECIMAL, 16),
                new ColumnSpec("Outstanding (INR)", CellKind.DECIMAL, 16)
        );

        List<List<Object>> rows = new ArrayList<>(customers.size());
        double totalBilled = 0.0, totalPaid = 0.0, totalOut = 0.0;
        for (Customer c : customers) {
            double[] st = statsByCustomer.getOrDefault(c.getId(), new double[3]);
            double out = Math.max(0.0, st[1] - st[2]);
            totalBilled += st[1];
            totalPaid += st[2];
            totalOut += out;
            rows.add(Arrays.asList(
                    c.getName() != null ? c.getName() : "",
                    c.getEmail() != null ? c.getEmail() : "",
                    c.getPhone() != null ? c.getPhone() : "",
                    c.getGstin() != null ? c.getGstin() : "",
                    c.getAddress() != null ? c.getAddress() : "",
                    Math.round(st[0]),
                    st[1],
                    st[2],
                    out
            ));
        }

        List<Object> totals = Arrays.asList(
                "TOTAL (" + customers.size() + ")", "", "", "", "", invoices.size(), totalBilled, totalPaid, totalOut
        );
        String subtitle = bizName + "  •  Generated on " + LocalDate.now().format(META_DATE_FMT)
                + "  •  Clients: " + customers.size();
        return XlsxWorkbookBuilder.buildStyledSheet(
                "Customers", "InvoiceMate — Customer Directory", subtitle, columns, rows, totals);
    }

    public byte[] exportProductsXlsx(Long userId) {
        List<Product> products = productRepository.findByUserId(userId);
        String bizName = resolveBusinessLabel(userId);
        List<ColumnSpec> columns = List.of(
                new ColumnSpec("Item Name", CellKind.TEXT, 24),
                new ColumnSpec("SKU", CellKind.TEXT, 14),
                new ColumnSpec("Category", CellKind.TEXT, 12),
                new ColumnSpec("Unit", CellKind.TEXT, 9),
                new ColumnSpec("HSN / SAC", CellKind.TEXT, 12),
                new ColumnSpec("Currency", CellKind.TEXT, 10),
                new ColumnSpec("Unit Price", CellKind.DECIMAL, 14),
                new ColumnSpec("Stock Qty", CellKind.INTEGER, 11),
                new ColumnSpec("Low Threshold", CellKind.INTEGER, 14),
                new ColumnSpec("GST %", CellKind.DECIMAL, 10),
                new ColumnSpec("Description", CellKind.TEXT, 28)
        );

        List<List<Object>> rows = new ArrayList<>(products.size());
        for (Product p : products) {
            rows.add(Arrays.asList(
                    p.getName() != null ? p.getName() : "",
                    p.getSku() != null ? p.getSku() : "",
                    p.getCategory() != null ? p.getCategory() : "PRODUCT",
                    p.getUnit() != null ? p.getUnit() : "pcs",
                    p.getHsnSacCode() != null ? p.getHsnSacCode() : "",
                    CurrencyUtil.normalizeOrDefault(p.getCurrency()),
                    p.getPrice(),
                    p.getStockQuantity(),
                    p.getLowStockThreshold(),
                    p.getDefaultGstPercent(),
                    p.getDescription() != null ? p.getDescription() : ""
            ));
        }

        String subtitle = bizName + "  •  Generated on " + LocalDate.now().format(META_DATE_FMT)
                + "  •  Catalog Items: " + products.size();
        return XlsxWorkbookBuilder.buildStyledSheet(
                "Catalog", "InvoiceMate — Product & Service Catalog", subtitle, columns, rows, null);
    }

    public byte[] exportLowStockRadarXlsx(Long userId) {
        List<Product> products = productRepository.findByUserId(userId).stream()
                .filter(p -> !"SERVICE".equalsIgnoreCase(p.getCategory()))
                .toList();
        String bizName = resolveBusinessLabel(userId);

        List<ColumnSpec> columns = List.of(
                new ColumnSpec("Item Name", CellKind.TEXT, 24),
                new ColumnSpec("SKU", CellKind.TEXT, 14),
                new ColumnSpec("Category", CellKind.TEXT, 12),
                new ColumnSpec("Unit", CellKind.TEXT, 9),
                new ColumnSpec("Current Stock", CellKind.INTEGER, 14),
                new ColumnSpec("Low Threshold", CellKind.INTEGER, 14),
                new ColumnSpec("Stock Status", CellKind.STATUS, 16),
                new ColumnSpec("Suggested Reorder", CellKind.INTEGER, 16),
                new ColumnSpec("Unit Cost (INR)", CellKind.DECIMAL, 16),
                new ColumnSpec("Est Reorder Cost (INR)", CellKind.DECIMAL, 20)
        );

        List<List<Object>> rows = new ArrayList<>(products.size());
        long sumReorderQty = 0;
        double sumReorderCost = 0.0;
        for (Product p : products) {
            int qty = p.getStockQuantity();
            int threshold = p.getLowStockThreshold();
            int suggested = Math.max(10, (threshold * 2) - Math.max(0, qty));
            String status = qty <= 0 ? "OUT_OF_STOCK" : (qty <= threshold ? "LOW_STOCK" : "HEALTHY");
            double unitCost = (p.getCostPrice() != null && p.getCostPrice() > 0) ? p.toInr(p.getCostPrice()) : 0.0;
            double estCost = suggested * unitCost;
            sumReorderQty += suggested;
            sumReorderCost += estCost;

            rows.add(Arrays.asList(
                    p.getName() != null ? p.getName() : "",
                    p.getSku() != null ? p.getSku() : "",
                    p.getCategory() != null ? p.getCategory() : "PRODUCT",
                    p.getUnit() != null ? p.getUnit() : "pcs",
                    qty,
                    threshold,
                    status,
                    suggested,
                    unitCost,
                    estCost
            ));
        }

        List<Object> totals = Arrays.asList(
                "TOTAL (" + products.size() + ")", "", "", "", "", "", "", sumReorderQty, "", sumReorderCost
        );
        String subtitle = bizName + "  •  Generated on " + LocalDate.now().format(META_DATE_FMT)
                + "  •  Tracked SKUs: " + products.size();
        return XlsxWorkbookBuilder.buildStyledSheet(
                "Low Stock Radar", "InvoiceMate — Low Stock Radar & Reorder Plan", subtitle, columns, rows, totals);
    }

    public byte[] exportGstReportXlsx(Long userId, String periodType, Integer year, String quarter, Integer month) {
        if (reportService == null) {
            throw new IllegalStateException("ReportService is unavailable for GST Excel export");
        }
        GstQuarterlyResponse data = reportService.getGstReport(userId, periodType, year, quarter, month);
        String bizName = resolveBusinessLabel(userId);
        List<GstInvoiceRecordDto> list = data.getInvoices() != null ? data.getInvoices() : List.of();

        List<ColumnSpec> columns = List.of(
                new ColumnSpec("Invoice Number", CellKind.TEXT, 16),
                new ColumnSpec("Invoice Date", CellKind.TEXT, 13),
                new ColumnSpec("Customer Name", CellKind.TEXT, 22),
                new ColumnSpec("Customer GSTIN", CellKind.TEXT, 18),
                new ColumnSpec("Taxable Value (INR)", CellKind.DECIMAL, 18),
                new ColumnSpec("GST Rate %", CellKind.DECIMAL, 12),
                new ColumnSpec("CGST (INR)", CellKind.DECIMAL, 14),
                new ColumnSpec("SGST (INR)", CellKind.DECIMAL, 14),
                new ColumnSpec("IGST (INR)", CellKind.DECIMAL, 14),
                new ColumnSpec("Total GST (INR)", CellKind.DECIMAL, 16),
                new ColumnSpec("Grand Total (INR)", CellKind.DECIMAL, 18),
                new ColumnSpec("Currency", CellKind.TEXT, 10),
                new ColumnSpec("Foreign Total", CellKind.DECIMAL, 15),
                new ColumnSpec("Filing Status", CellKind.STATUS, 15)
        );

        List<List<Object>> rows = new ArrayList<>(list.size());
        for (GstInvoiceRecordDto rec : list) {
            String gstin = (rec.getCustomerGstin() != null && !"N/A".equalsIgnoreCase(rec.getCustomerGstin()))
                    ? rec.getCustomerGstin() : "";
            rows.add(Arrays.asList(
                    rec.getInvoiceNumber() != null ? rec.getInvoiceNumber() : "",
                    rec.getInvoiceDate() != null ? rec.getInvoiceDate().toString() : "",
                    rec.getCustomerName() != null ? rec.getCustomerName() : "Customer Deleted",
                    gstin,
                    rec.getTaxableAmount(),
                    rec.getGstPercent(),
                    rec.getCgstAmount(),
                    rec.getSgstAmount(),
                    rec.getIgstAmount(),
                    rec.getTotalGst(),
                    rec.getGrandTotal(),
                    rec.getCurrency() != null ? rec.getCurrency() : "INR",
                    rec.getForeignGrandTotal() > 0 ? rec.getForeignGrandTotal() : rec.getGrandTotal(),
                    rec.getStatus() != null ? rec.getStatus() : "PENDING"
            ));
        }

        List<Object> totals = Arrays.asList(
                "TOTAL (" + list.size() + ")", "", "", "",
                data.getTotalTaxableAmount(), "",
                data.getTotalCgstAmount(), data.getTotalSgstAmount(), data.getTotalIgstAmount(),
                data.getTotalGstAmount(), data.getTotalGrandAmount(), "", "", ""
        );
        String periodLabel = data.getDateRangeLabel() != null ? data.getDateRangeLabel() : "GST Filing Period";
        String subtitle = bizName + "  •  Period: " + periodLabel + "  •  Taxable Outward Supplies: " + list.size();
        return XlsxWorkbookBuilder.buildStyledSheet(
                "GSTR-1 Summary", "InvoiceMate — GSTR-1 Chartered Accountant Report", subtitle, columns, rows, totals);
    }

    private Map<Long, String> loadCustomerNameMap(Long userId) {
        Map<Long, String> customerMap = new HashMap<>();
        customerRepository.findByUserId(userId).forEach(c -> {
            if (c.getId() != null) customerMap.put(c.getId(), c.getName());
        });
        return customerMap;
    }

    private String resolveCustomerDisplayName(Invoice inv, Map<Long, String> customerMap) {
        if (inv.getCustomerId() != null && customerMap.containsKey(inv.getCustomerId())) {
            String name = customerMap.get(inv.getCustomerId());
            if (name != null && !name.isBlank()) return name;
        }
        return (inv.getCustomerName() != null && !inv.getCustomerName().isBlank())
                ? inv.getCustomerName()
                : "Customer Deleted";
    }

    private String resolveBusinessLabel(Long userId) {
        return userRepository.findById(userId)
                .map(u -> (u.getBusinessName() != null && !u.getBusinessName().isBlank())
                        ? u.getBusinessName().trim()
                        : ((u.getFullName() != null && !u.getFullName().isBlank()) ? u.getFullName().trim() : "InvoiceMate Workspace"))
                .orElse("InvoiceMate Workspace");
    }

    public byte[] exportFullBackupJson(Long userId) throws Exception {
        User user = userRepository.findById(userId).orElse(null);
        Map<String, Object> backup = new LinkedHashMap<>();

        backup.put("app", "InvoiceMate");
        backup.put("version", "2.0.0");
        backup.put("exportedAt", LocalDateTime.now().toString());

        if (user != null) {
            Map<String, Object> userProfile = new LinkedHashMap<>();
            userProfile.put("id", user.getId());
            userProfile.put("fullName", user.getFullName());
            userProfile.put("email", user.getEmail());
            userProfile.put("businessName", user.getBusinessName());
            userProfile.put("businessAddress", user.getBusinessAddress());
            userProfile.put("businessPhone", user.getBusinessPhone());
            userProfile.put("businessEmail", user.getBusinessEmail());
            userProfile.put("upiId", user.getUpiId());
            userProfile.put("invoicePrefix", user.getInvoicePrefix());
            userProfile.put("defaultGst", user.getDefaultGst());
            backup.put("businessProfile", userProfile);
        }

        List<Customer> customers = customerRepository.findByUserId(userId);
        backup.put("customers", customers);

        List<Product> products = productRepository.findByUserId(userId);
        backup.put("products", products);

        List<Invoice> invoices = invoiceRepository.findByUserIdOrderByCreatedAtDesc(userId);
        List<Long> invoiceIds = invoices.stream()
                .map(Invoice::getId)
                .filter(Objects::nonNull)
                .toList();
        Map<Long, List<InvoiceItem>> itemsByInvoice = invoiceIds.isEmpty()
                ? Map.of()
                : invoiceItemRepository.findByInvoiceIdIn(invoiceIds).stream()
                        .collect(java.util.stream.Collectors.groupingBy(InvoiceItem::getInvoiceId));
        Map<Long, List<Payment>> paymentsByInvoice = invoiceIds.isEmpty()
                ? Map.of()
                : paymentRepository.findByInvoiceIdIn(invoiceIds).stream()
                        .collect(java.util.stream.Collectors.groupingBy(Payment::getInvoiceId));

        List<Map<String, Object>> invoicesWithItems = new ArrayList<>();
        for (Invoice inv : invoices) {
            Map<String, Object> invMap = new LinkedHashMap<>();
            invMap.put("invoice", inv);
            invMap.put("items", itemsByInvoice.getOrDefault(inv.getId(), List.of()));
            invMap.put("payments", paymentsByInvoice.getOrDefault(inv.getId(), List.of()));
            invoicesWithItems.add(invMap);
        }
        backup.put("invoices", invoicesWithItems);

        List<Expense> expenses = expenseRepository.findByUserIdOrderByExpenseDateDesc(userId);
        backup.put("expenses", expenses);

        List<RecurringInvoice> recurring = recurringInvoiceRepository.findByUserIdOrderByCreatedAtDesc(userId);
        backup.put("recurringInvoices", recurring);

        return objectMapper.writeValueAsBytes(backup);
    }

    private String escapeCsv(String field) {
        if (field == null) return "\"\"";
        String clean = field.replace("\"", "\"\"");
        if (clean.contains(",") || clean.contains("\n") || clean.contains("\r") || clean.contains("\"")) {
            return "\"" + clean + "\"";
        }
        return "\"" + clean + "\"";
    }
}
