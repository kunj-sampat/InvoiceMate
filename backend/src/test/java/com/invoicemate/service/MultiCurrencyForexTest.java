package com.invoicemate.service;

import com.invoicemate.config.CurrencyUtil;
import com.invoicemate.dto.ArAgingResponse;
import com.invoicemate.dto.GstQuarterlyResponse;
import com.invoicemate.dto.InvoiceItemRequest;
import com.invoicemate.dto.InvoiceRequest;
import com.invoicemate.dto.InvoiceResponse;
import com.invoicemate.dto.PagedResponse;
import com.invoicemate.dto.ProductRequest;
import com.invoicemate.dto.ProfitSummaryDto;
import com.invoicemate.exception.BadRequestException;
import com.invoicemate.model.Customer;
import com.invoicemate.model.Expense;
import com.invoicemate.model.Invoice;
import com.invoicemate.model.InvoiceItem;
import com.invoicemate.model.Payment;
import com.invoicemate.model.Product;
import com.invoicemate.model.User;
import com.invoicemate.repository.CustomerRepository;
import com.invoicemate.repository.ExpenseRepository;
import com.invoicemate.repository.InvoiceActivityRepository;
import com.invoicemate.repository.InvoiceItemRepository;
import com.invoicemate.repository.InvoiceRepository;
import com.invoicemate.repository.PaymentRepository;
import com.invoicemate.repository.ProductRepository;
import com.invoicemate.repository.StockMovementRepository;
import com.invoicemate.repository.UserRepository;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MultiCurrencyForexTest {

    @Mock private InvoiceRepository invoiceRepository;
    @Mock private InvoiceItemRepository itemRepository;
    @Mock private CustomerRepository customerRepository;
    @Mock private UserRepository userRepository;
    @Mock private InvoiceActivityRepository activityRepository;
    @Mock private ProductRepository productRepository;
    @Mock private StockMovementRepository stockMovementRepository;
    @Mock private ExpenseRepository expenseRepository;
    @Mock private PaymentRepository paymentRepository;
    @Mock private PdfService mockPdfService;

    @Test
    void forexServiceFollowsRedirectParsesEcbJsonAndCachesResult() throws Exception {
        AtomicInteger hits = new AtomicInteger(0);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            if (path.startsWith("/redirect/")) {
                String suffix = path.substring("/redirect".length());
                String query = exchange.getRequestURI().getRawQuery();
                String loc = "http://127.0.0.1:" + server.getAddress().getPort() + "/target" + suffix + (query != null ? "?" + query : "");
                exchange.getResponseHeaders().add("Location", loc);
                exchange.sendResponseHeaders(301, -1);
                exchange.close();
                return;
            }
            hits.incrementAndGet();
            byte[] json = "{\"amount\":1.0,\"base\":\"USD\",\"date\":\"2026-12-04\",\"rates\":{\"INR\":92.98}}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, json.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(json);
            }
        });
        server.start();

        try {
            ForexService forexService = new ForexService();
            int port = server.getAddress().getPort();
            ReflectionTestUtils.setField(forexService, "apiBaseUrl", "http://127.0.0.1:" + port + "/redirect");
            ReflectionTestUtils.setField(forexService, "fallbackBaseUrl", "");

            ForexService.ForexQuote q1 = forexService.fetchRateToInr("usd", LocalDate.now());
            ForexService.ForexQuote q2 = forexService.fetchRateToInr("USD", LocalDate.now());

            assertEquals("USD", q1.currency());
            assertEquals("INR", q1.targetCurrency());
            assertEquals(92.98, q1.rate(), 0.0001);
            assertEquals(LocalDate.of(2026, 12, 4), q1.date());
            assertEquals(92.98, q2.rate(), 0.0001);
            assertEquals(1, hits.get(), "Second lookup should hit 30-min in-memory FX cache");

            ForexService.ForexQuote inrQuote = forexService.fetchRateToInr("INR", LocalDate.now());
            assertEquals(1.0, inrQuote.rate(), 0.0001);
            assertEquals(1, hits.get(), "INR base lookup must not call Frankfurter API");

            assertThrows(BadRequestException.class, () -> forexService.fetchRateToInr("INVALID", LocalDate.now()));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void invoiceServiceLocksLiveFxRateAndPreservesOnEstimateConversion() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            byte[] json = "{\"amount\":1.0,\"base\":\"USD\",\"date\":\"2026-12-04\",\"rates\":{\"INR\":92.98}}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, json.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(json);
            }
        });
        server.start();

        try {
            ForexService forexService = new ForexService();
            int port = server.getAddress().getPort();
            ReflectionTestUtils.setField(forexService, "apiBaseUrl", "http://127.0.0.1:" + port);
            ReflectionTestUtils.setField(forexService, "fallbackBaseUrl", "");

            InvoiceService svc = new InvoiceService(
                    invoiceRepository, itemRepository, customerRepository,
                    userRepository, activityRepository, productRepository,
                    stockMovementRepository, forexService
            );

            User user = new User();
            user.setId(1L);
            user.setBusinessName("Export Studio");
            user.setNextEstimateNumber(5);
            user.setInvoicePrefix("INV");
            user.setNextInvoiceNumber(12);
            user.setDefaultPaymentTermsDays(15);

            Customer cust = new Customer();
            cust.setId(20L);
            cust.setUserId(1L);
            cust.setName("Acme Global Inc");

            List<Invoice> savedStore = new ArrayList<>();
            List<InvoiceItem> savedItems = new ArrayList<>();
            AtomicLong idSeq = new AtomicLong(100L);

            when(customerRepository.findById(20L)).thenReturn(Optional.of(cust));
            when(userRepository.findById(1L)).thenReturn(Optional.of(user));
            when(invoiceRepository.save(any(Invoice.class))).thenAnswer(inv -> {
                Invoice entity = inv.getArgument(0);
                if (entity.getId() == null) {
                    entity.setId(idSeq.incrementAndGet());
                    savedStore.add(entity);
                }
                return entity;
            });
            when(invoiceRepository.findById(any(Long.class))).thenAnswer(inv -> {
                Long id = inv.getArgument(0);
                return savedStore.stream().filter(i -> i.getId().equals(id)).findFirst();
            });
            when(itemRepository.saveAll(anyList())).thenAnswer(inv -> {
                @SuppressWarnings("unchecked")
                List<InvoiceItem> batch = inv.getArgument(0);
                for (InvoiceItem it : batch) {
                    if (it.getId() == null) it.setId(idSeq.incrementAndGet());
                    savedItems.add(it);
                }
                return batch;
            });
            when(itemRepository.findByInvoiceId(any(Long.class))).thenAnswer(inv -> {
                Long invId = inv.getArgument(0);
                return savedItems.stream().filter(it -> invId.equals(it.getInvoiceId())).toList();
            });

            InvoiceItemRequest itemReq = new InvoiceItemRequest();
            itemReq.setName("SaaS Consulting");
            itemReq.setQuantity(1);
            itemReq.setPrice(1000.0);

            InvoiceRequest estReq = new InvoiceRequest();
            estReq.setCustomerId(20L);
            estReq.setInvoiceDate(LocalDate.of(2026, 12, 4));
            estReq.setDueDate(LocalDate.of(2026, 12, 19));
            estReq.setCurrency("USD"); // Leave exchangeRate null so ForexService locks live 92.98
            estReq.setGstPercent(18.0);
            estReq.setEstimate(true);
            estReq.setItems(List.of(itemReq));

            InvoiceResponse estResp = svc.createInvoice(1L, estReq);
            assertEquals("USD", estResp.getCurrency());
            assertEquals(92.98, estResp.getExchangeRate(), 0.0001);
            assertEquals(1180.0, estResp.getGrandTotal(), 0.01);
            assertEquals(109716.40, estResp.getInrGrandTotal(), 0.05);

            InvoiceResponse converted = svc.convertEstimateToInvoice(1L, estResp.getId());
            assertFalse(converted.isEstimate());
            assertEquals("USD", converted.getCurrency());
            assertEquals(92.98, converted.getExchangeRate(), 0.0001);
            assertEquals(109716.40, converted.getInrGrandTotal(), 0.05);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void dashboardAndReportsConvertMixedCurrencyInvoicesToInr() {
        User u = new User();
        u.setId(1L);
        u.setBusinessName("MultiCurrency Tech");

        Invoice inrInv = new Invoice();
        inrInv.setId(1L);
        inrInv.setUserId(1L);
        inrInv.setCustomerId(10L);
        inrInv.setInvoiceNumber("INV-INR-1");
        inrInv.setInvoiceDate(LocalDate.now());
        inrInv.setDueDate(LocalDate.now().plusDays(10));
        inrInv.setSubtotal(10000.0);
        inrInv.setGrandTotal(10000.0);
        inrInv.setAmountPaid(2000.0);
        inrInv.setCurrency("INR");
        inrInv.setExchangeRate(1.0);
        inrInv.setInrGrandTotal(10000.0);
        inrInv.setDraft(false);
        inrInv.setStatus("PARTIALLY_PAID");

        Invoice usdInv = new Invoice();
        usdInv.setId(2L);
        usdInv.setUserId(1L);
        usdInv.setCustomerId(10L);
        usdInv.setInvoiceNumber("INV-USD-1");
        usdInv.setInvoiceDate(LocalDate.now());
        usdInv.setDueDate(LocalDate.now().plusDays(10));
        usdInv.setSubtotal(100.0);
        usdInv.setGstPercent(0.0);
        usdInv.setGstAmount(0.0);
        usdInv.setGrandTotal(100.0);
        usdInv.setAmountPaid(0.0);
        usdInv.setCurrency("USD");
        usdInv.setExchangeRate(92.98);
        usdInv.setInrGrandTotal(9298.0);
        usdInv.setDraft(false);
        usdInv.setStatus("PENDING");

        Customer c = new Customer();
        c.setId(10L);
        c.setName("Export Client");

        when(invoiceRepository.findByUserIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(inrInv, usdInv));
        when(customerRepository.findByUserId(1L)).thenReturn(List.of(c));
        DashboardService dashSvc = new DashboardService(invoiceRepository, customerRepository);
        var summary = dashSvc.getSummary(1L);
        assertEquals(19298.0, summary.getTotalRevenue(), 0.01);
        assertEquals(2000.0, summary.getTotalPaid(), 0.01);
        assertEquals(17298.0, summary.getTotalOutstanding(), 0.01);

        InvoiceService invSvc = new InvoiceService(
                invoiceRepository, itemRepository, customerRepository,
                userRepository, activityRepository, productRepository, stockMovementRepository
        );
        ReportService repSvc = new ReportService(invoiceRepository, invSvc, customerRepository);

        ArAgingResponse aging = repSvc.getArAging(1L);
        assertEquals(17298.0, aging.getCurrent(), 0.01);
        var usdEntry = aging.getInvoices().stream().filter(i -> "INV-USD-1".equals(i.getInvoiceNumber())).findFirst().orElseThrow();
        assertEquals("USD", usdEntry.getCurrency());
        assertEquals(100.0, usdEntry.getForeignOutstanding(), 0.01);
        assertEquals(9298.0, usdEntry.getOutstanding(), 0.01);

        when(invoiceRepository.findByUserIdAndInvoiceDateBetween(any(), any(), any())).thenReturn(List.of(inrInv, usdInv));
        int fyYear = LocalDate.now().getMonthValue() >= 4 ? LocalDate.now().getYear() : LocalDate.now().getYear() - 1;
        GstQuarterlyResponse gst = repSvc.getGstReport(1L, "FY", fyYear, null, null);
        assertEquals(19298.0, gst.getTotalTaxableAmount(), 0.01);
        var gstUsd = gst.getInvoices().stream().filter(i -> "INV-USD-1".equals(i.getInvoiceNumber())).findFirst().orElseThrow();
        assertEquals("USD", gstUsd.getCurrency());
        assertEquals(100.0, gstUsd.getForeignGrandTotal(), 0.01);
        assertEquals(9298.0, gstUsd.getGrandTotal(), 0.01);
    }

    @Test
    void pdfServiceRendersForeignCurrencyInvoicesAcrossAllFourTemplates() throws Exception {
        PdfService pdfService = new PdfService();
        User u = new User();
        u.setBusinessName("Global Dev Studio");
        u.setBusinessEmail("billing@globaldev.io");
        u.setUpiId("globaldev@okaxis");

        InvoiceItem item = new InvoiceItem();
        item.setName("Cloud Architecture Audit");
        item.setHsnSacCode("998314");
        item.setQuantity(2);
        item.setPrice(500.0);
        item.setTotal(1000.0);

        InvoiceResponse inv = new InvoiceResponse();
        inv.setInvoiceNumber("INV-USD-042");
        inv.setInvoiceDate(LocalDate.of(2026, 12, 4));
        inv.setDueDate(LocalDate.of(2026, 12, 19));
        inv.setCustomerName("Northwind Traders LLC");
        inv.setCurrency("USD");
        inv.setExchangeRate(92.98);
        inv.setExchangeRateDate(LocalDate.of(2026, 12, 4));
        inv.setExchangeRateSource("Frankfurter (ECB)");
        inv.setSubtotal(1000.0);
        inv.setGstPercent(0.0);
        inv.setGstAmount(0.0);
        inv.setGrandTotal(1000.0);
        inv.setInrGrandTotal(92980.0);
        inv.setItems(List.of(item));

        for (String tpl : List.of("modern", "business", "minimal", "classic")) {
            inv.setTemplate(tpl);
            inv.setEstimate(false);
            byte[] pdfBytes = pdfService.generatePdf(inv, u);
            assertNotNull(pdfBytes);
            assertTrue(pdfBytes.length > 2000, "Generated PDF for " + tpl + " unexpectedly small");

            try (PdfReader reader = new PdfReader(pdfBytes)) {
                String text = new PdfTextExtractor(reader).getTextFromPage(1);
                assertTrue(text.contains("$1,000.00"), "Expected USD amount in " + tpl + " PDF");
                assertTrue(text.contains("92.98"), "Expected locked FX rate in " + tpl + " PDF");
                assertTrue(text.contains("92,980.00"), "Expected INR equivalent in " + tpl + " PDF");
                assertTrue(text.contains("Scan & Pay via UPI"), "Expected UPI card on " + tpl + " invoice PDF");
            }
        }

        // Estimates must never include UPI QR
        inv.setTemplate("modern");
        inv.setEstimate(true);
        byte[] estPdf = pdfService.generatePdf(inv, u);
        try (PdfReader reader = new PdfReader(estPdf)) {
            String text = new PdfTextExtractor(reader).getTextFromPage(1);
            assertTrue(text.contains("$1,000.00"));
            assertFalse(text.contains("Scan & Pay via UPI"));
        }

        assertEquals("$1,000.00", CurrencyUtil.formatAmount(1000.0, "USD", true));
        assertEquals("€1,000.00", CurrencyUtil.formatAmount(1000.0, "EUR", true));
    }

    @Test
    void expenseServiceNormalizesForeignInvoicesAndPaymentsToInr() {
        ExpenseService expenseService = new ExpenseService(expenseRepository, invoiceRepository, paymentRepository);

        Invoice usdInv = new Invoice();
        usdInv.setId(55L);
        usdInv.setUserId(1L);
        usdInv.setCurrency("USD");
        usdInv.setExchangeRate(85.0);
        usdInv.setGrandTotal(100.0);
        usdInv.setAmountPaid(100.0);
        usdInv.setDraft(false);
        usdInv.setInvoiceDate(LocalDate.now());

        Payment usdPayment = new Payment();
        usdPayment.setId(77L);
        usdPayment.setUserId(1L);
        usdPayment.setInvoiceId(55L);
        usdPayment.setAmount(100.0);
        usdPayment.setPaymentDate(LocalDate.now());

        Expense inrExpense = new Expense();
        inrExpense.setAmount(1500.0);
        inrExpense.setCategory("Software");
        inrExpense.setExpenseDate(LocalDate.now());

        when(invoiceRepository.findByUserIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(usdInv));
        when(paymentRepository.findByUserId(1L)).thenReturn(List.of(usdPayment));
        when(expenseRepository.findByUserIdOrderByExpenseDateDesc(1L)).thenReturn(List.of(inrExpense));

        ProfitSummaryDto dto = expenseService.getProfitSummary(1L, null, null);
        assertEquals(8500.0, dto.getTotalInvoiced(), 0.01);
        assertEquals(8500.0, dto.getTotalCollected(), 0.01);
        assertEquals(1500.0, dto.getTotalExpenses(), 0.01);
        assertEquals(7000.0, dto.getNetProfit(), 0.01);
        assertFalse(dto.getMonthlyBreakdown().isEmpty());
        assertEquals(8500.0, dto.getMonthlyBreakdown().get(dto.getMonthlyBreakdown().size() - 1).getCollected(), 0.01);
    }

    @Test
    void productServicePersistsCurrencyAndNormalizesTotalStockValueToInr() {
        ProductService productService = new ProductService(productRepository, stockMovementRepository, null);

        ProductRequest req = new ProductRequest();
        req.setName("Cloud API Seat");
        req.setSku("API-USD-1");
        req.setCategory("PRODUCT");
        req.setCurrency("usd");
        req.setExchangeRate(86.5);
        req.setPrice(100.0);
        req.setCostPrice(40.0);
        req.setStockQuantity(3);

        when(productRepository.save(any(Product.class))).thenAnswer(inv -> {
            Product p = inv.getArgument(0);
            p.setId(901L);
            return p;
        });

        Product saved = productService.createProduct(1L, req);
        assertEquals("USD", saved.getCurrency());
        assertEquals(86.5, saved.getExchangeRate(), 0.0001);
        assertEquals(8650.0, saved.toInr(saved.getPrice()), 0.01);

        Product inrProd = new Product();
        inrProd.setId(902L);
        inrProd.setUserId(1L);
        inrProd.setName("Cable");
        inrProd.setCategory("PRODUCT");
        inrProd.setPrice(500.0);
        inrProd.setCostPrice(200.0);
        inrProd.setStockQuantity(5);

        when(productRepository.findPagedFiltered(1L, "", "ALL", "ALL", PageRequest.of(0, 12)))
                .thenReturn(new PageImpl<>(List.of(saved, inrProd)));
        when(productRepository.findByUserId(1L)).thenReturn(List.of(saved, inrProd));

        PagedResponse<Product> paged = productService.getProductsPaged(1L, "", "ALL", "ALL", 0, 12);
        // USD stock value = 3 * 40 * 86.5 = 10,380; INR stock value = 5 * 200 = 1,000; Total = 11,380 INR
        assertEquals(11380.0, ((Number) paged.getSummary().get("totalStockValue")).doubleValue(), 0.01);
    }
}
