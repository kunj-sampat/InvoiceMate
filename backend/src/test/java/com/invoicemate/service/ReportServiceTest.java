package com.invoicemate.service;

import com.invoicemate.dto.ArAgingResponse;
import com.invoicemate.model.Customer;
import com.invoicemate.model.Invoice;
import com.invoicemate.repository.CustomerRepository;
import com.invoicemate.repository.InvoiceRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReportServiceTest {

    @Mock
    private InvoiceRepository invoiceRepository;

    @Mock
    private InvoiceService invoiceService;

    @Mock
    private CustomerRepository customerRepository;

    @InjectMocks
    private ReportService reportService;

    private Invoice makeInvoice(Long id, String num, Long custId, double total, double paid, LocalDate dueDate, boolean draft, boolean estimate) {
        Invoice inv = new Invoice();
        inv.setId(id);
        inv.setUserId(1L);
        inv.setCustomerId(custId);
        inv.setInvoiceNumber(num);
        inv.setGrandTotal(total);
        inv.setAmountPaid(paid);
        inv.setDueDate(dueDate);
        inv.setDraft(draft);
        inv.setEstimate(estimate);
        return inv;
    }

    @Test
    void getArAgingBucketsAndExcludesPaidDraftsEstimates() {
        LocalDate today = LocalDate.now();
        Customer c = new Customer();
        c.setId(10L);
        c.setName("Acme Corp");

        List<Invoice> invoices = List.of(
            makeInvoice(1L, "INV-1", 10L, 1000, 0, today.plusDays(5), false, false),     // CURRENT
            makeInvoice(2L, "INV-2", 10L, 2000, 500, today.minusDays(10), false, false), // 0-30 (1500)
            makeInvoice(3L, "INV-3", 10L, 3000, 0, today.minusDays(45), false, false),   // 31-60
            makeInvoice(4L, "INV-4", 10L, 4000, 0, today.minusDays(75), false, false),   // 61-90
            makeInvoice(5L, "INV-5", 10L, 5000, 0, today.minusDays(120), false, false),  // 90+
            makeInvoice(6L, "INV-6", 10L, 9999, 9999, today.minusDays(20), false, false),// fully paid -> skip
            makeInvoice(7L, "INV-7", 10L, 8888, 0, today.minusDays(20), true, false),    // draft -> skip
            makeInvoice(8L, "EST-1", 10L, 7777, 0, today.minusDays(20), false, true)     // estimate -> skip
        );

        when(invoiceRepository.findByUserIdOrderByCreatedAtDesc(1L)).thenReturn(invoices);
        when(customerRepository.findByUserId(1L)).thenReturn(List.of(c));

        ArAgingResponse res = reportService.getArAging(1L);

        assertEquals(1000.0, res.getCurrent(), 0.01);
        assertEquals(1500.0, res.getBucket0to30(), 0.01);
        assertEquals(3000.0, res.getBucket31to60(), 0.01);
        assertEquals(4000.0, res.getBucket61to90(), 0.01);
        assertEquals(5000.0, res.getBucket90plus(), 0.01);

        assertEquals(1, res.getCountCurrent());
        assertEquals(1, res.getCount0to30());
        assertEquals(1, res.getCount31to60());
        assertEquals(1, res.getCount61to90());
        assertEquals(1, res.getCount90plus());

        assertEquals(5, res.getInvoices().size());
        assertEquals("INV-5", res.getInvoices().get(0).getInvoiceNumber());
        assertEquals("90+", res.getInvoices().get(0).getBucket());
        assertEquals("Acme Corp", res.getInvoices().get(0).getCustomerName());
    }
}
