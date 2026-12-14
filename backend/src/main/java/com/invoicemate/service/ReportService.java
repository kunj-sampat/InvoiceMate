package com.invoicemate.service;

import com.invoicemate.dto.ArAgingResponse;
import com.invoicemate.dto.GstInvoiceRecordDto;
import com.invoicemate.dto.GstQuarterlyResponse;
import com.invoicemate.dto.GstSlabDto;
import com.invoicemate.dto.ReportResponse;
import com.invoicemate.model.Customer;
import com.invoicemate.model.Invoice;
import com.invoicemate.repository.CustomerRepository;
import com.invoicemate.repository.InvoiceRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class ReportService {

    private final InvoiceRepository invoiceRepository;
    private final InvoiceService invoiceService;
    private final CustomerRepository customerRepository;

    public ReportService(InvoiceRepository invoiceRepository, InvoiceService invoiceService, CustomerRepository customerRepository) {
        this.invoiceRepository = invoiceRepository;
        this.invoiceService = invoiceService;
        this.customerRepository = customerRepository;
    }

    public ReportResponse getReport(Long userId, LocalDate from, LocalDate to, Long customerId, String status) {
        List<Invoice> invoices;
        if (from != null && to != null) {
            invoices = invoiceRepository.findByUserIdAndInvoiceDateBetween(userId, from, to);
        } else {
            invoices = invoiceRepository.findByUserIdOrderByCreatedAtDesc(userId);
        }
        
        invoices.removeIf(Invoice::isEstimate);

        if (customerId != null) {
            invoices.removeIf(i -> !Objects.equals(i.getCustomerId(), customerId));
        }
        if (status != null && !status.isEmpty()) {
            invoices.removeIf(i -> i.getStatus() == null || !status.equalsIgnoreCase(i.getStatus()));
        }

        ReportResponse res = new ReportResponse();
        res.setTotalInvoices(invoices.size());
        res.setTotalRevenue(invoices.stream().mapToDouble(i -> i.toInr(Math.max(0.0, i.getGrandTotal() - i.getCreditedAmount()))).sum());
        res.setTotalPaid(invoices.stream().mapToDouble(i -> i.toInr(i.getAmountPaid())).sum());
        res.setOutstanding(Math.max(0.0, res.getTotalRevenue() - res.getTotalPaid()));
        res.setOverdueCount(invoices.stream().filter(i -> "OVERDUE".equals(i.getStatus())).count());
        
        res.setInvoices(invoiceService.hydrateDetailedInvoices(userId, invoices));
        return res;
    }

    public GstQuarterlyResponse getGstQuarterlyReport(Long userId, Integer yearParam, String quarterParam) {
        return getGstReport(userId, "QUARTER", yearParam, quarterParam, null);
    }

    public GstQuarterlyResponse getGstReport(Long userId, String periodTypeParam, Integer yearParam, String quarterParam, Integer monthParam) {
        int year = (yearParam != null && yearParam > 2000) ? yearParam : LocalDate.now().getYear();
        String periodType = (periodTypeParam != null && !periodTypeParam.isEmpty()) ? periodTypeParam.toUpperCase() : "QUARTER";
        String q = (quarterParam != null && !quarterParam.isEmpty()) ? quarterParam.toUpperCase() : "Q1";

        LocalDate startDate;
        LocalDate endDate;
        String dateLabel;

        if ("MONTH".equals(periodType) && monthParam != null && monthParam >= 1 && monthParam <= 12) {
            startDate = LocalDate.of(year, monthParam, 1);
            endDate = startDate.plusMonths(1).minusDays(1);
            dateLabel = String.format("01 %s to %02d %s %d",
                    startDate.getMonth().getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH),
                    endDate.getDayOfMonth(),
                    endDate.getMonth().getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH),
                    year);
        } else if ("FY".equals(periodType) || "ALL".equalsIgnoreCase(q)) {
            // Whole Financial Year (Apr to Mar)
            startDate = LocalDate.of(year, 4, 1);
            endDate = LocalDate.of(year + 1, 3, 31);
            dateLabel = "01 Apr " + year + " to 31 Mar " + (year + 1) + " (FY " + year + "-" + ((year + 1) % 100) + ")";
            periodType = "FY";
        } else {
            // Indian Financial Quarters:
            // Q1: Apr 1 - Jun 30
            // Q2: Jul 1 - Sep 30
            // Q3: Oct 1 - Dec 31
            // Q4: Jan 1 - Mar 31 of year + 1
            periodType = "QUARTER";
            switch (q) {
                case "Q2" -> {
                    startDate = LocalDate.of(year, 7, 1);
                    endDate = LocalDate.of(year, 9, 30);
                    dateLabel = "01 Jul " + year + " to 30 Sep " + year + " (Q2)";
                }
                case "Q3" -> {
                    startDate = LocalDate.of(year, 10, 1);
                    endDate = LocalDate.of(year, 12, 31);
                    dateLabel = "01 Oct " + year + " to 31 Dec " + year + " (Q3)";
                }
                case "Q4" -> {
                    startDate = LocalDate.of(year + 1, 1, 1);
                    endDate = LocalDate.of(year + 1, 3, 31);
                    dateLabel = "01 Jan " + (year + 1) + " to 31 Mar " + (year + 1) + " (Q4)";
                }
                default -> { // Q1
                    q = "Q1";
                    startDate = LocalDate.of(year, 4, 1);
                    endDate = LocalDate.of(year, 6, 30);
                    dateLabel = "01 Apr " + year + " to 30 Jun " + year + " (Q1)";
                }
            }
        }

        List<Invoice> rawInvoices = invoiceRepository.findByUserIdAndInvoiceDateBetween(userId, startDate, endDate);
        // Exclude estimates and drafts from official tax filings
        List<Invoice> taxInvoices = rawInvoices.stream()
                .filter(i -> !i.isEstimate() && !i.isDraft())
                .sorted(Comparator.comparing(Invoice::getInvoiceDate).reversed())
                .toList();

        // Batch-load customer directory once to eliminate per-invoice N+1 lookups
        Map<Long, Customer> customerCache = new HashMap<>();
        for (Customer c : customerRepository.findByUserId(userId)) {
            if (c.getId() != null) customerCache.put(c.getId(), c);
        }

        double totalTaxable = 0.0;
        double totalGst = 0.0;
        double totalGrand = 0.0;

        // Slabs map: rate -> stats (0%, 5%, 12%, 18%, 28%)
        Map<Double, GstSlabDto> slabs = new LinkedHashMap<>();
        for (double r : new double[]{0.0, 5.0, 12.0, 18.0, 28.0}) {
            slabs.put(r, new GstSlabDto(r, 0.0, 0.0, 0.0, 0.0, 0.0, 0));
        }

        List<GstInvoiceRecordDto> records = new ArrayList<>();

        for (Invoice inv : taxInvoices) {
            double sub = inv.toInr(inv.getSubtotal() - inv.getDiscountAmount());
            double gst = inv.toInr(inv.getGstAmount());
            double grand = inv.toInr(inv.getGrandTotal());
            double rate = inv.getGstPercent();

            totalTaxable += sub;
            totalGst += gst;
            totalGrand += grand;

            // Update slab
            GstSlabDto slab = slabs.computeIfAbsent(rate, k -> new GstSlabDto(rate, 0, 0, 0, 0, 0, 0));
            slab.setTaxableAmount(slab.getTaxableAmount() + sub);
            slab.setCgstAmount(slab.getCgstAmount() + (gst / 2.0));
            slab.setSgstAmount(slab.getSgstAmount() + (gst / 2.0));
            slab.setIgstAmount(0.0);
            slab.setTotalTaxAmount(slab.getTotalTaxAmount() + gst);
            slab.setInvoiceCount(slab.getInvoiceCount() + 1);

            // Record item
            GstInvoiceRecordDto rec = new GstInvoiceRecordDto();
            rec.setId(inv.getId());
            rec.setInvoiceNumber(inv.getInvoiceNumber());
            rec.setInvoiceDate(inv.getInvoiceDate());
            rec.setTaxableAmount(sub);
            rec.setGstPercent(rate);
            rec.setCgstAmount(gst / 2.0);
            rec.setSgstAmount(gst / 2.0);
            rec.setIgstAmount(0.0);
            rec.setTotalGst(gst);
            rec.setGrandTotal(grand);
            rec.setCurrency(inv.getCurrency());
            rec.setExchangeRate(inv.getExchangeRate());
            rec.setForeignGrandTotal(inv.getGrandTotal());
            rec.setStatus(inv.getStatus());

            Customer c = inv.getCustomerId() != null ? customerCache.get(inv.getCustomerId()) : null;
            rec.setCustomerName(c != null ? c.getName()
                    : (inv.getCustomerName() != null && !inv.getCustomerName().isBlank() ? inv.getCustomerName() : "Customer Deleted"));
            rec.setCustomerGstin(c != null && c.getGstin() != null && !c.getGstin().trim().isEmpty() ? c.getGstin().trim() : "N/A");
            records.add(rec);
        }

        GstQuarterlyResponse resp = new GstQuarterlyResponse();
        resp.setPeriodType(periodType);
        resp.setQuarter(q);
        resp.setYear(year);
        resp.setMonth(monthParam);
        resp.setDateRangeLabel(dateLabel);
        resp.setTotalTaxableAmount(totalTaxable);
        resp.setTotalGstAmount(totalGst);
        resp.setTotalCgstAmount(totalGst / 2.0);
        resp.setTotalSgstAmount(totalGst / 2.0);
        resp.setTotalIgstAmount(0.0);
        resp.setTotalGrandAmount(totalGrand);
        resp.setTotalInvoiceCount(taxInvoices.size());
        resp.setSlabBreakdowns(new ArrayList<>(slabs.values()));
        resp.setInvoices(records);

        return resp;
    }

    public List<Map<String, Object>> getTopCustomers(Long userId, LocalDate from, LocalDate to) {
        return new ArrayList<>();
    }

    /**
     * Accounts Receivable Aging Buckets.
     *
     * Groups all unpaid/partially-paid invoices by days-overdue:
     *   CURRENT | 0-30 | 31-60 | 61-90 | 90+
     *
     * Resume bullet:
     *   "Engineered AR Aging API in O(n) time, bucketing outstanding receivables
     *    across 4 aging periods, surfacing at-risk revenue previously invisible
     *    to the business owner."
     */
    public com.invoicemate.dto.ArAgingResponse getArAging(Long userId) {
        List<Invoice> all = invoiceRepository.findByUserIdOrderByCreatedAtDesc(userId);
        java.time.LocalDate today = java.time.LocalDate.now();

        com.invoicemate.dto.ArAgingResponse res = new com.invoicemate.dto.ArAgingResponse();
        List<com.invoicemate.dto.ArAgingResponse.ArInvoiceEntry> entries = new ArrayList<>();

        // Pre-load customer names in a single batch (avoids N+1 on customer lookup)
        Map<Long, Customer> customerCache = new HashMap<>();
        List<Customer> customers = customerRepository.findByUserId(userId);
        for (Customer c : customers) customerCache.put(c.getId(), c);

        for (Invoice inv : all) {
            if (inv.isEstimate() || inv.isDraft()) continue;
            double foreignOutstanding = Math.max(0.0, inv.getGrandTotal() - inv.getCreditedAmount()) - inv.getAmountPaid();
            if (foreignOutstanding <= 0.01) continue; // fully paid or credited
            double outstanding = inv.toInr(foreignOutstanding);

            com.invoicemate.dto.ArAgingResponse.ArInvoiceEntry entry =
                new com.invoicemate.dto.ArAgingResponse.ArInvoiceEntry();
            entry.setId(inv.getId());
            entry.setInvoiceNumber(inv.getInvoiceNumber());
            entry.setOutstanding(outstanding);
            entry.setCurrency(inv.getCurrency());
            entry.setExchangeRate(inv.getExchangeRate());
            entry.setForeignOutstanding(foreignOutstanding);
            entry.setDueDate(inv.getDueDate().toString());

            Customer c = customerCache.get(inv.getCustomerId());
            entry.setCustomerName(c != null ? c.getName() : "Customer #" + inv.getCustomerId());

            long daysOverdue = java.time.temporal.ChronoUnit.DAYS.between(inv.getDueDate(), today);
            entry.setDaysOverdue((int) Math.max(0, daysOverdue));

            if (daysOverdue <= 0) {
                entry.setBucket("CURRENT");
                res.setCurrent(res.getCurrent() + outstanding);
                res.setCountCurrent(res.getCountCurrent() + 1);
            } else if (daysOverdue <= 30) {
                entry.setBucket("0-30");
                res.setBucket0to30(res.getBucket0to30() + outstanding);
                res.setCount0to30(res.getCount0to30() + 1);
            } else if (daysOverdue <= 60) {
                entry.setBucket("31-60");
                res.setBucket31to60(res.getBucket31to60() + outstanding);
                res.setCount31to60(res.getCount31to60() + 1);
            } else if (daysOverdue <= 90) {
                entry.setBucket("61-90");
                res.setBucket61to90(res.getBucket61to90() + outstanding);
                res.setCount61to90(res.getCount61to90() + 1);
            } else {
                entry.setBucket("90+");
                res.setBucket90plus(res.getBucket90plus() + outstanding);
                res.setCount90plus(res.getCount90plus() + 1);
            }
            entries.add(entry);
        }

        entries.sort(java.util.Comparator.comparingInt(
            com.invoicemate.dto.ArAgingResponse.ArInvoiceEntry::getDaysOverdue).reversed());
        res.setInvoices(entries);
        return res;
    }
}
