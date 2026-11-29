package com.invoicemate.service;

import com.invoicemate.controller.SearchController;
import com.invoicemate.model.*;
import com.invoicemate.repository.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BulkAndSearchTest {

    @Mock private PaymentRepository paymentRepository;
    @Mock private InvoiceRepository invoiceRepository;
    @Mock private CustomerRepository customerRepository;
    @Mock private ProductRepository productRepository;
    @Mock private InvoiceActivityRepository activityRepository;
    @Mock private InvoiceService invoiceService;

    @InjectMocks private PaymentService paymentService;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void bulkMarkPaidRecordsPaymentsAndSkipsEstimatesAndAlreadyPaid() {
        Invoice invPending = new Invoice();
        invPending.setId(10L);
        invPending.setUserId(1L);
        invPending.setInvoiceNumber("INV-010");
        invPending.setGrandTotal(1000.0);
        invPending.setAmountPaid(250.0);
        invPending.setCreditedAmount(0.0);
        invPending.setStatus("PARTIALLY_PAID");

        Invoice invPaid = new Invoice();
        invPaid.setId(11L);
        invPaid.setUserId(1L);
        invPaid.setGrandTotal(500.0);
        invPaid.setAmountPaid(500.0);
        invPaid.setStatus("PAID");

        Invoice est = new Invoice();
        est.setId(12L);
        est.setUserId(1L);
        est.setEstimate(true);
        est.setGrandTotal(800.0);

        when(invoiceRepository.findById(10L)).thenReturn(Optional.of(invPending));
        when(invoiceRepository.findById(11L)).thenReturn(Optional.of(invPaid));
        when(invoiceRepository.findById(12L)).thenReturn(Optional.of(est));
        when(invoiceService.computeStatus(any(Invoice.class))).thenReturn("PAID");

        Map<String, Object> result = paymentService.bulkMarkPaid(
                1L, List.of(10L, 11L, 12L), "UPI", LocalDate.now(), "Batch test");

        assertEquals(1, result.get("updatedCount"));
        assertEquals(2, result.get("skippedCount"));
        assertEquals(750.0, (Double) result.get("totalAmountRecorded"), 0.01);
        assertEquals(1000.0, invPending.getAmountPaid(), 0.01);
        verify(paymentRepository, times(1)).save(any(Payment.class));
        verify(activityRepository, times(1)).save(any(InvoiceActivity.class));
    }

    @Test
    void globalSearchReturnsGroupedMatches() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(1L, null, List.of()));

        Customer c = new Customer();
        c.setId(5L);
        c.setName("Acme Corp");
        c.setEmail("billing@acme.in");

        Invoice inv = new Invoice();
        inv.setId(20L);
        inv.setCustomerId(5L);
        inv.setInvoiceNumber("INV-2026");
        inv.setGrandTotal(5900.0);
        inv.setStatus("PENDING");

        Product p = new Product();
        p.setId(30L);
        p.setName("Acme Laptop Stand");
        p.setSku("AC-01");
        p.setPrice(1200.0);

        when(customerRepository.findByUserId(1L)).thenReturn(List.of(c));
        when(invoiceRepository.findPagedFiltered(eq(1L), eq(false), eq(""), eq("acme"), any(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(inv)));
        when(invoiceRepository.findPagedFiltered(eq(1L), eq(true), eq(""), eq("acme"), any(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));
        when(customerRepository.findPagedFiltered(eq(1L), eq("acme"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(c)));
        when(productRepository.findPagedFiltered(eq(1L), eq("acme"), eq("ALL"), eq("ALL"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(p)));

        SearchController controller = new SearchController(invoiceRepository, customerRepository, productRepository);
        Map<String, Object> res = controller.globalSearch("acme");

        assertEquals(1, ((List<?>) res.get("invoices")).size());
        assertEquals(1, ((List<?>) res.get("customers")).size());
        assertEquals(1, ((List<?>) res.get("products")).size());
    }
}
