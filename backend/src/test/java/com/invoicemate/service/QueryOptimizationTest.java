package com.invoicemate.service;

import com.invoicemate.dto.GstQuarterlyResponse;
import com.invoicemate.dto.ReportResponse;
import com.invoicemate.model.Customer;
import com.invoicemate.model.Invoice;
import com.invoicemate.model.InvoiceItem;
import com.invoicemate.model.Payment;
import com.invoicemate.model.User;
import com.invoicemate.repository.CustomerRepository;
import com.invoicemate.repository.InvoiceItemRepository;
import com.invoicemate.repository.InvoiceRepository;
import com.invoicemate.repository.PaymentRepository;
import com.invoicemate.repository.UserRepository;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:query_opt_db;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.generate_statistics=true",
        "mail.enabled=false"
})
class QueryOptimizationTest {

    @Autowired private UserRepository userRepository;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private InvoiceRepository invoiceRepository;
    @Autowired private InvoiceItemRepository invoiceItemRepository;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private ReportService reportService;
    @Autowired private ExportService exportService;
    @Autowired private EntityManagerFactory entityManagerFactory;

    @Test
    void reportsAndBackupExportExecuteInConstantQueryCountAcrossFiftyInvoices() throws Exception {
        User owner = new User();
        owner.setFullName("Perf Owner");
        owner.setBusinessName("Scale Corp");
        owner.setEmail("perf-" + UUID.randomUUID() + "@biz.in");
        owner.setPassword("hashed-pass");
        owner = userRepository.save(owner);

        List<Customer> customers = new ArrayList<>();
        for (int c = 1; c <= 5; c++) {
            Customer cust = new Customer();
            cust.setUserId(owner.getId());
            cust.setName("Client " + c);
            cust.setEmail("client" + c + "@acme.in");
            customers.add(customerRepository.save(cust));
        }

        LocalDate today = LocalDate.now();
        int invoiceCount = 50;
        List<InvoiceItem> itemsToSave = new ArrayList<>();
        List<Payment> paymentsToSave = new ArrayList<>();

        for (int i = 1; i <= invoiceCount; i++) {
            Customer cust = customers.get(i % customers.size());
            Invoice inv = new Invoice();
            inv.setUserId(owner.getId());
            inv.setCustomerId(cust.getId());
            inv.setInvoiceNumber("INV-PERF-" + i);
            inv.setInvoiceDate(today);
            inv.setDueDate(today.plusDays(15));
            inv.setSubtotal(1000.0);
            inv.setGstPercent(18.0);
            inv.setGstAmount(180.0);
            inv.setGrandTotal(1180.0);
            inv.setAmountPaid(1180.0);
            inv.setStatus("PAID");
            inv.setDraft(false);
            inv.setEstimate(false);
            inv = invoiceRepository.save(inv);

            for (int k = 1; k <= 2; k++) {
                InvoiceItem item = new InvoiceItem();
                item.setInvoiceId(inv.getId());
                item.setName("Service Item " + k);
                item.setQuantity(1);
                item.setPrice(500.0);
                item.setTotal(500.0);
                itemsToSave.add(item);
            }

            Payment pay = new Payment();
            pay.setUserId(owner.getId());
            pay.setInvoiceId(inv.getId());
            pay.setAmount(1180.0);
            pay.setPaymentDate(today);
            pay.setPaymentMethod("UPI");
            paymentsToSave.add(pay);
        }
        invoiceItemRepository.saveAll(itemsToSave);
        paymentRepository.saveAll(paymentsToSave);

        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);

        // 1. Sales Report across 50 invoices + 100 line items + 5 customers
        stats.clear();
        ReportResponse report = reportService.getReport(owner.getId(), null, null, null, null);
        long reportQueries = stats.getPrepareStatementCount();
        assertEquals(invoiceCount, report.getInvoices().size());
        assertEquals(2, report.getInvoices().get(0).getItems().size());
        assertTrue(reportQueries <= 5, "Expected O(1) <= 5 queries for getReport, got " + reportQueries);

        // 2. GST Report across 50 invoices & 5 customers
        stats.clear();
        int fyYear = today.getMonthValue() >= 4 ? today.getYear() : today.getYear() - 1;
        GstQuarterlyResponse gst = reportService.getGstReport(owner.getId(), "FY", fyYear, null, null);
        long gstQueries = stats.getPrepareStatementCount();
        assertEquals(invoiceCount, gst.getTotalInvoiceCount());
        assertTrue(gstQueries <= 3, "Expected O(1) <= 3 queries for getGstReport, got " + gstQueries);

        // 3. Full JSON Backup across 50 invoices + 100 items + 50 payments
        stats.clear();
        byte[] jsonBytes = exportService.exportFullBackupJson(owner.getId());
        long exportQueries = stats.getPrepareStatementCount();
        assertTrue(jsonBytes.length > 0);
        assertTrue(exportQueries <= 9, "Expected O(1) <= 9 queries for exportFullBackupJson, got " + exportQueries);

        System.out.println(">> [Benchmark 50 invoices / 100 items / 50 payments] getReport=" + reportQueries
                + " SQL queries, getGstReport=" + gstQueries + " SQL queries, exportBackup=" + exportQueries + " SQL queries");
    }
}
