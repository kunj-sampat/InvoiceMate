package com.invoicemate.controller;

import com.invoicemate.dto.CustomerResponse;
import com.invoicemate.dto.DashboardResponse;
import com.invoicemate.dto.InvoiceResponse;
import com.invoicemate.model.Customer;
import com.invoicemate.model.Expense;
import com.invoicemate.model.Invoice;
import com.invoicemate.model.Product;
import com.invoicemate.repository.CustomerRepository;
import com.invoicemate.repository.ExpenseRepository;
import com.invoicemate.repository.InvoiceItemRepository;
import com.invoicemate.repository.InvoiceRepository;
import com.invoicemate.repository.ProductRepository;
import com.invoicemate.service.CustomerService;
import com.invoicemate.service.DashboardService;
import com.invoicemate.service.GrokAiService;
import com.invoicemate.service.InvoiceService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/ai")
public class AiController {

    private final GrokAiService grokAiService;
    private final InvoiceService invoiceService;
    private final DashboardService dashboardService;
    private final ExpenseRepository expenseRepository;
    private final CustomerService customerService;
    private final CustomerRepository customerRepository;
    private final InvoiceRepository invoiceRepository;
    private final InvoiceItemRepository invoiceItemRepository;
    private final ProductRepository productRepository;

    public AiController(GrokAiService grokAiService,
                        InvoiceService invoiceService,
                        DashboardService dashboardService,
                        ExpenseRepository expenseRepository,
                        CustomerService customerService,
                        InvoiceRepository invoiceRepository,
                        InvoiceItemRepository invoiceItemRepository,
                        ProductRepository productRepository) {
        this(grokAiService, invoiceService, dashboardService, expenseRepository, customerService,
                null, invoiceRepository, invoiceItemRepository, productRepository);
    }

    @Autowired
    public AiController(GrokAiService grokAiService,
                        InvoiceService invoiceService,
                        DashboardService dashboardService,
                        ExpenseRepository expenseRepository,
                        CustomerService customerService,
                        @Autowired(required = false) CustomerRepository customerRepository,
                        InvoiceRepository invoiceRepository,
                        InvoiceItemRepository invoiceItemRepository,
                        ProductRepository productRepository) {
        this.grokAiService = grokAiService;
        this.invoiceService = invoiceService;
        this.dashboardService = dashboardService;
        this.expenseRepository = expenseRepository;
        this.customerService = customerService;
        this.customerRepository = customerRepository;
        this.invoiceRepository = invoiceRepository;
        this.invoiceItemRepository = invoiceItemRepository;
        this.productRepository = productRepository;
    }

    private Long getUserId() {
        return (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
    }

    @GetMapping("/status")
    public Map<String, Object> getAiStatus() {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("configured", grokAiService.isGrokConfigured());
        status.put("keyPrefix", grokAiService.getKeyPrefix());
        status.put("model", grokAiService.getEffectiveModel());
        status.put("provider", grokAiService.getProviderName());
        status.put("lastError", grokAiService.getLastError());
        status.putAll(grokAiService.getRateLimitStatus());
        return status;
    }

    @ExceptionHandler(GrokAiService.AiRateLimitException.class)
    public ResponseEntity<Map<String, Object>> handleAiRateLimit(GrokAiService.AiRateLimitException ex) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("aiLocked", true);
        body.put("error", ex.getMessage());
        body.put("message", ex.getMessage());
        body.put("resetAtIso", ex.getResetAt().toString());
        body.put("resetAtDisplay", ex.getResetAtDisplay());
        body.put("retryAfterSeconds", ex.getRetryAfterSeconds());
        body.put("reason", ex.getReason());
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(body);
    }

    @PostMapping("/test")
    public Map<String, Object> testAiConnection() {
        return grokAiService.testConnection();
    }

    private Long parsePositiveId(Object rawId, String fieldName) {
        if (rawId == null) {
            throw new com.invoicemate.exception.BadRequestException(fieldName + " is required");
        }
        try {
            long val = Long.parseLong(rawId.toString().trim());
            if (val <= 0) throw new NumberFormatException();
            return val;
        } catch (NumberFormatException e) {
            throw new com.invoicemate.exception.BadRequestException("Invalid " + fieldName);
        }
    }

    private String boundText(String raw, int maxLen) {
        if (raw == null) return "";
        String clean = raw.replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]", "").trim();
        return clean.length() > maxLen ? clean.substring(0, maxLen) : clean;
    }

    @PostMapping("/parse-invoice")
    public Map<String, Object> parseInvoice(@RequestBody Map<String, String> payload) {
        String prompt = boundText(payload.get("prompt"), 2000);
        if (prompt.isEmpty()) {
            return Map.of("error", "Prompt cannot be empty");
        }
        return grokAiService.parseInvoicePrompt(prompt);
    }

    @PostMapping("/payment-reminders")
    public Map<String, Object> generatePaymentReminders(@RequestBody Map<String, Object> payload, HttpServletRequest request) {
        Long invoiceId = parsePositiveId(payload.get("invoiceId"), "invoiceId");
        InvoiceResponse invoice = invoiceService.getInvoice(getUserId(), invoiceId);

        String baseUrl = getBaseUrl(request);
        String publicUrl = (invoice.getShareToken() != null && !invoice.getShareToken().isBlank())
                ? baseUrl + "/pay.html?token=" + invoice.getShareToken()
                : baseUrl + "/invoices.html";

        return grokAiService.generatePaymentReminders(invoice, publicUrl);
    }

    @GetMapping("/business-insights")
    public Map<String, Object> getBusinessInsights() {
        Long userId = getUserId();
        DashboardResponse stats = dashboardService.getSummary(userId);
        Double totalExpenses = expenseRepository.sumAmountByUserId(userId);

        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("totalRevenue", stats.getTotalRevenue());
        metrics.put("totalCollected", stats.getTotalPaid());
        metrics.put("overdueAmount", stats.getTotalOutstanding());
        metrics.put("totalInvoices", stats.getTotalInvoices());
        metrics.put("paidInvoices", stats.getPaidCount());
        metrics.put("pendingInvoices", stats.getPendingCount());
        metrics.put("overdueInvoices", stats.getOverdueCount());
        metrics.put("totalExpenses", totalExpenses != null ? totalExpenses : 0.0);

        return grokAiService.generateBusinessInsights(metrics);
    }

    /**
     * POST /api/ai/payment-risk
     * Body: { "customerId": 5, "customerName": "Acme Corp" }
     * Fetches all invoice history for that owned customer and runs AI risk analysis.
     */
    @PostMapping("/payment-risk")
    public Map<String, Object> analyzePaymentRisk(@RequestBody Map<String, Object> payload) {
        Long userId = getUserId();
        Long customerId = parsePositiveId(payload.get("customerId"), "customerId");
        CustomerResponse ownedCustomer = customerService.getCustomerDetail(userId, customerId);
        String customerName = boundText(
                ownedCustomer != null && ownedCustomer.getName() != null
                        ? ownedCustomer.getName()
                        : String.valueOf(payload.getOrDefault("customerName", "Client")),
                150);

        java.util.List<com.invoicemate.model.Invoice> rawInvoices =
            invoiceService.getInvoicesByCustomer(userId, customerId);

        java.util.List<Map<String, Object>> historyList = new java.util.ArrayList<>();
        java.time.LocalDate today = java.time.LocalDate.now();

        for (com.invoicemate.model.Invoice inv : rawInvoices) {
            if (inv.isDraft() || inv.isEstimate()) continue;
            Map<String, Object> entry = new java.util.LinkedHashMap<>();
            entry.put("invoiceNumber", inv.getInvoiceNumber());
            entry.put("status", inv.getStatus());
            entry.put("grandTotal", inv.getGrandTotal());
            entry.put("amountPaid", inv.getAmountPaid());
            entry.put("dueDate", inv.getDueDate() != null ? inv.getDueDate().toString() : null);
            entry.put("invoiceDate", inv.getInvoiceDate() != null ? inv.getInvoiceDate().toString() : null);
            if (inv.getDueDate() != null && "OVERDUE".equals(inv.getStatus())) {
                long daysLate = java.time.temporal.ChronoUnit.DAYS.between(inv.getDueDate(), today);
                entry.put("daysLate", Math.max(0, daysLate));
            } else {
                entry.put("daysLate", 0);
            }
            historyList.add(entry);
        }

        return grokAiService.analyzePaymentRisk(customerName, historyList);
    }

    /**
     * POST /api/ai/terms-generator
     * Body: { "businessName": "Acme", "clientType": "Corporate", "serviceType": "Software Development",
     *         "paymentTermsDays": "30", "includeLateFee": true }
     */
    @PostMapping("/terms-generator")
    public Map<String, Object> generateTermsAndNotes(@RequestBody Map<String, Object> payload) {
        String businessName = boundText(String.valueOf(payload.getOrDefault("businessName", "Your Business")), 150);
        String clientType = boundText(String.valueOf(payload.getOrDefault("clientType", "Individual")), 60);
        String serviceType = boundText(String.valueOf(payload.getOrDefault("serviceType", "Professional Services")), 150);
        String paymentTermsDays = boundText(String.valueOf(payload.getOrDefault("paymentTermsDays", "30")), 12);
        boolean includeLateFee = Boolean.parseBoolean(String.valueOf(payload.getOrDefault("includeLateFee", "true")));

        return grokAiService.generateTermsAndNotes(businessName, clientType, serviceType, paymentTermsDays, includeLateFee);
    }

    /**
     * AI Feature #1: Extracts expense fields + ITC GST from OCR receipt text or UPI/bill text.
     */
    @PostMapping("/scan-receipt")
    public Map<String, Object> scanReceipt(@RequestBody Map<String, String> payload) {
        String rawText = boundText(payload.get("rawText"), 8000);
        if (rawText.isEmpty()) {
            return Map.of("error", "Receipt text cannot be empty");
        }
        return grokAiService.scanReceiptText(rawText);
    }

    /**
     * AI Feature #2: Natural-Language Financial Copilot grounded in live DB stats.
     */
    @PostMapping("/copilot")
    @SuppressWarnings("unchecked")
    public Map<String, Object> askCopilot(@RequestBody Map<String, Object> payload) {
        Long userId = getUserId();
        String question = boundText(payload.get("question") != null ? payload.get("question").toString() : "", 1500);
        if (question.isEmpty()) {
            return Map.of("error", "Please enter a question for the AI Copilot");
        }
        List<Map<String, String>> history = payload.get("history") instanceof List<?> rawHist
                ? (List<Map<String, String>>) rawHist
                : Collections.emptyList();

        // Single-pass load of invoices, customers, expenses, and products (4 SQL queries total instead of 9+)
        List<Invoice> allInvoices = invoiceRepository.findByUserIdOrderByCreatedAtDesc(userId);
        List<Expense> allExpenses = expenseRepository.findByUserIdOrderByExpenseDateDesc(userId);
        Map<Long, String> customerNames = new HashMap<>();
        if (customerRepository != null) {
            for (Customer c : customerRepository.findByUserId(userId)) {
                if (c.getId() != null) customerNames.put(c.getId(), c.getName());
            }
        }

        double totalRevenue = 0.0, totalPaid = 0.0;
        long totalInvoices = 0L, paidCount = 0L, pendingCount = 0L, overdueCount = 0L;
        LocalDate today = LocalDate.now();
        List<Map<String, Object>> invContext = new ArrayList<>();
        Map<Long, double[]> custTotals = new HashMap<>();

        for (Invoice i : allInvoices) {
            if (i.isEstimate() || i.isDraft()) continue;
            double billedInr = i.toInr(Math.max(0.0, i.getGrandTotal() - i.getCreditedAmount()));
            double paidInr = i.toInr(i.getAmountPaid());
            totalRevenue += billedInr;
            totalPaid += paidInr;
            totalInvoices++;

            String st = i.getStatus() != null ? i.getStatus().toUpperCase(Locale.ROOT) : "PENDING";
            if (!"PAID".equals(st) && !"CREDITED".equals(st) && i.getDueDate() != null && i.getDueDate().isBefore(today)) {
                st = "OVERDUE";
            }
            if ("PAID".equals(st)) paidCount++;
            else if ("OVERDUE".equals(st)) overdueCount++;
            else if ("PENDING".equals(st) || "PARTIALLY_PAID".equals(st)) pendingCount++;

            if (i.getCustomerId() != null) {
                double[] ct = custTotals.computeIfAbsent(i.getCustomerId(), k -> new double[2]);
                ct[0] += billedInr;
                ct[1] += paidInr;
            }

            if (!"PAID".equals(st) && !"CREDITED".equals(st) && invContext.size() < 8) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", i.getId());
                m.put("invoiceNumber", i.getInvoiceNumber());
                String cName = i.getCustomerId() != null
                        ? customerNames.getOrDefault(i.getCustomerId(), i.getCustomerName() != null ? i.getCustomerName() : "Customer Deleted")
                        : (i.getCustomerName() != null ? i.getCustomerName() : "Customer Deleted");
                m.put("customerName", cName);
                m.put("grandTotal", i.getGrandTotal());
                m.put("amountPaid", i.getAmountPaid());
                m.put("dueDate", i.getDueDate() != null ? i.getDueDate().toString() : null);
                m.put("status", st);
                invContext.add(m);
            }
        }

        double totalExpenses = allExpenses.stream().mapToDouble(e -> e.getAmount() != null ? e.getAmount() : 0.0).sum();

        Map<String, Object> summaryMap = new LinkedHashMap<>();
        summaryMap.put("totalRevenue", totalRevenue);
        summaryMap.put("totalPaid", totalPaid);
        summaryMap.put("totalOutstanding", Math.max(0.0, totalRevenue - totalPaid));
        summaryMap.put("netProfit", totalPaid - totalExpenses);
        summaryMap.put("totalExpenses", totalExpenses);
        summaryMap.put("totalInvoices", totalInvoices);
        summaryMap.put("paidCount", paidCount);
        summaryMap.put("pendingCount", pendingCount);
        summaryMap.put("overdueCount", overdueCount);

        List<Map<String, Object>> customerBalances = custTotals.entrySet().stream()
                .map(entry -> {
                    double billed = entry.getValue()[0];
                    double out = Math.max(0.0, billed - entry.getValue()[1]);
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", entry.getKey());
                    m.put("name", customerNames.getOrDefault(entry.getKey(), "Client #" + entry.getKey()));
                    m.put("totalBilled", billed);
                    m.put("outstanding", out);
                    return m;
                })
                .sorted((a, b) -> Double.compare(((Number) b.get("outstanding")).doubleValue(), ((Number) a.get("outstanding")).doubleValue()))
                .limit(6)
                .collect(Collectors.toList());

        List<Map<String, Object>> recentExpenses = allExpenses.stream()
                .limit(5)
                .map(e -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("title", e.getTitle());
                    m.put("category", e.getCategory());
                    m.put("amount", e.getAmount());
                    m.put("date", e.getExpenseDate() != null ? e.getExpenseDate().toString() : null);
                    return m;
                }).collect(Collectors.toList());

        List<Map<String, Object>> lowStock = productRepository.findByUserId(userId).stream()
                .filter(p -> p.isTrackInventory() && !"SERVICE".equalsIgnoreCase(p.getCategory())
                        && p.getStockQuantity() <= p.getLowStockThreshold())
                .limit(5)
                .map(p -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("name", p.getName());
                    m.put("stockQuantity", p.getStockQuantity());
                    m.put("threshold", p.getLowStockThreshold());
                    return m;
                }).collect(Collectors.toList());

        Map<String, Object> workspaceCtx = new LinkedHashMap<>();
        workspaceCtx.put("summary", summaryMap);
        workspaceCtx.put("openInvoices", invContext);
        workspaceCtx.put("topClientsByOutstanding", customerBalances);
        workspaceCtx.put("recentExpenses", recentExpenses);
        workspaceCtx.put("lowStockProducts", lowStock);

        return grokAiService.answerFinancialCopilot(question, history, workspaceCtx);
    }

    /**
     * AI Feature #5: Portfolio Client Payment-Risk Radar across all customers.
     */
    @GetMapping("/risk-radar")
    public Map<String, Object> getPortfolioRiskRadar() {
        Long userId = getUserId();
        List<CustomerResponse> customers = customerService.getCustomers(userId);
        List<Invoice> allInvoices = invoiceRepository.findByUserIdAndIsEstimateOrderByCreatedAtDesc(userId, false);
        LocalDate today = LocalDate.now();

        Map<Long, List<Invoice>> byCustomer = allInvoices.stream()
                .filter(i -> !i.isDraft() && i.getCustomerId() != null)
                .collect(Collectors.groupingBy(Invoice::getCustomerId));

        List<Map<String, Object>> scored = new ArrayList<>();
        int highCount = 0, medCount = 0, lowCount = 0;

        for (CustomerResponse c : customers) {
            List<Invoice> custInvs = byCustomer.getOrDefault(c.getId(), Collections.emptyList());
            List<Map<String, Object>> hist = new ArrayList<>();
            int overdueCount = 0;

            for (Invoice inv : custInvs) {
                Map<String, Object> h = new LinkedHashMap<>();
                String status = inv.getStatus() != null ? inv.getStatus().toUpperCase() : "PENDING";
                boolean isPastDue = !"PAID".equals(status) && !"CREDITED".equals(status)
                        && inv.getDueDate() != null && inv.getDueDate().isBefore(today);
                if ("OVERDUE".equals(status) || isPastDue) {
                    status = "OVERDUE";
                    overdueCount++;
                }
                long daysLate = isPastDue ? Math.max(0, ChronoUnit.DAYS.between(inv.getDueDate(), today)) : 0;
                h.put("invoiceNumber", inv.getInvoiceNumber());
                h.put("status", status);
                h.put("grandTotal", inv.getGrandTotal());
                h.put("amountPaid", inv.getAmountPaid());
                h.put("daysLate", daysLate);
                hist.add(h);
            }

            Map<String, Object> risk = grokAiService.computeQuickRiskScore(c.getName(), hist);
            String level = String.valueOf(risk.getOrDefault("riskLevel", "MEDIUM"));
            if ("HIGH".equalsIgnoreCase(level)) highCount++;
            else if ("LOW".equalsIgnoreCase(level)) lowCount++;
            else medCount++;

            Map<String, Object> entry = new LinkedHashMap<>(risk);
            entry.put("customerId", c.getId());
            entry.put("totalBilled", c.getTotalBilled());
            entry.put("outstanding", c.getTotalOutstanding());
            entry.put("invoiceCount", custInvs.size());
            entry.put("overdueCount", overdueCount);
            scored.add(entry);
        }

        scored.sort((a, b) -> Integer.compare(
                ((Number) b.getOrDefault("riskScore", 0)).intValue(),
                ((Number) a.getOrDefault("riskScore", 0)).intValue()
        ));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("totalClients", scored.size());
        out.put("highRiskCount", highCount);
        out.put("mediumRiskCount", medCount);
        out.put("lowRiskCount", lowCount);
        out.put("customers", scored);
        return out;
    }

    /**
     * AI Inventory Intelligence (#2 Restock Priority & Budget Planner + #4 Slow-Mover & Margin Audit).
     * Runs in a single live Groq API call on demand to stay light on free-tier limits.
     */
    @PostMapping("/stock-intelligence")
    public ResponseEntity<Map<String, Object>> getStockIntelligence(@RequestBody(required = false) Map<String, Object> payload) {
        Long userId = getUserId();
        Double maxBudget = null;
        if (payload != null && payload.get("maxBudget") != null && !payload.get("maxBudget").toString().isBlank()) {
            try {
                double parsed = Double.parseDouble(payload.get("maxBudget").toString());
                if (parsed > 0) maxBudget = parsed;
            } catch (NumberFormatException ignored) {}
        }

        List<Product> tracked = productRepository.findByUserId(userId).stream()
                .filter(p -> !"SERVICE".equalsIgnoreCase(p.getCategory()) && p.isTrackInventory())
                .collect(Collectors.toList());

        Map<Long, Long> sold60dMap = new HashMap<>();
        LocalDate sixtyDaysAgo = LocalDate.now().minusDays(60);
        for (Object[] row : invoiceItemRepository.sumSoldQuantitiesSince(userId, sixtyDaysAgo)) {
            if (row[0] != null && row[1] != null) {
                sold60dMap.put(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
            }
        }

        // Prioritize urgent low-stock items + highest tied-up capital items while capping at 30 items for token efficiency
        List<Map<String, Object>> snapshot = tracked.stream()
                .sorted((a, b) -> {
                    int aDeficit = Math.max(0, a.getLowStockThreshold() - a.getStockQuantity());
                    int bDeficit = Math.max(0, b.getLowStockThreshold() - b.getStockQuantity());
                    if (aDeficit != bDeficit) return Integer.compare(bDeficit, aDeficit);
                    return Double.compare(b.getStockQuantity() * b.getPrice(), a.getStockQuantity() * a.getPrice());
                })
                .limit(30)
                .map(p -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    double sell = p.toInr(p.getPrice());
                    Double rawCost = p.getCostPrice();
                    boolean hasCost = rawCost != null && rawCost > 0;
                    Double costInr = hasCost ? p.toInr(rawCost) : null;
                    double unitVal = hasCost ? costInr : sell;
                    m.put("id", p.getId());
                    m.put("name", p.getName());
                    m.put("sku", p.getSku());
                    m.put("unit", p.getUnit());
                    m.put("nativeCurrency", p.getCurrency());
                    m.put("stockQuantity", p.getStockQuantity());
                    m.put("lowStockThreshold", p.getLowStockThreshold());
                    m.put("sellingPrice", sell);
                    m.put("costPrice", costInr);
                    if (hasCost && sell > 0) {
                        double marginPct = ((sell - costInr) / sell) * 100.0;
                        m.put("marginPct", Math.round(marginPct * 10.0) / 10.0);
                    } else {
                        m.put("marginPct", null);
                    }
                    m.put("capitalTiedUp", Math.round((p.getStockQuantity() * unitVal) * 100.0) / 100.0);
                    m.put("soldLast60Days", sold60dMap.getOrDefault(p.getId(), 0L));
                    return m;
                }).collect(Collectors.toList());

        try {
            return ResponseEntity.ok(grokAiService.analyzeStockIntelligence(snapshot, maxBudget));
        } catch (GrokAiService.AiRateLimitException e) {
            throw e;
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", e.getMessage()));
        }
    }

    private String getBaseUrl(HttpServletRequest req) {
        String scheme = req.getScheme();
        String serverName = req.getServerName();
        int serverPort = req.getServerPort();
        if ((scheme.equals("http") && serverPort == 80) || (scheme.equals("https") && serverPort == 443)) {
            return scheme + "://" + serverName;
        }
        return scheme + "://" + serverName + ":" + serverPort;
    }
}
