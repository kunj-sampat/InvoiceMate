package com.invoicemate.service;

import com.invoicemate.config.CurrencyUtil;
import com.invoicemate.dto.CustomerRequest;
import com.invoicemate.dto.CustomerResponse;
import com.invoicemate.dto.PagedResponse;
import com.invoicemate.exception.ResourceNotFoundException;
import com.invoicemate.exception.UnauthorizedException;
import com.invoicemate.model.Customer;
import com.invoicemate.model.Invoice;
import com.invoicemate.model.Payment;
import com.invoicemate.repository.CustomerRepository;
import com.invoicemate.repository.InvoiceRepository;
import com.invoicemate.repository.PaymentRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class CustomerService {
    
    private final CustomerRepository customerRepository;
    private final InvoiceRepository invoiceRepository;
    private final PaymentRepository paymentRepository;

    public CustomerService(CustomerRepository customerRepository,
                           InvoiceRepository invoiceRepository,
                           PaymentRepository paymentRepository) {
        this.customerRepository = customerRepository;
        this.invoiceRepository = invoiceRepository;
        this.paymentRepository = paymentRepository;
    }

    public List<CustomerResponse> getCustomers(Long userId) {
        List<Customer> customers = customerRepository.findByUserId(userId);
        return mapToResponses(userId, customers);
    }

    public List<CustomerResponse> searchCustomers(Long userId, String query) {
        List<Customer> customers = customerRepository.findByUserIdAndNameContainingIgnoreCase(userId, query);
        return mapToResponses(userId, customers);
    }

    public PagedResponse<CustomerResponse> getCustomersPaged(Long userId, String search, int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        String q = search != null ? search.trim() : "";
        Page<Customer> paged = customerRepository.findPagedFiltered(userId, q, PageRequest.of(safePage, safeSize));
        List<CustomerResponse> mapped = mapToResponses(userId, paged.getContent());
        return PagedResponse.of(paged, mapped);
    }

    private List<CustomerResponse> mapToResponses(Long userId, List<Customer> customers) {
        List<Invoice> allUserInvoices = invoiceRepository.findByUserIdOrderByCreatedAtDesc(userId);
        Map<Long, List<Invoice>> invsByCust = allUserInvoices.stream()
            .filter(i -> i.getCustomerId() != null)
            .collect(Collectors.groupingBy(Invoice::getCustomerId));

        return customers.stream().map(c -> {
            CustomerResponse res = new CustomerResponse(c);
            List<Invoice> invoices = invsByCust.getOrDefault(c.getId(), Collections.emptyList());
            int count = 0;
            double billed = 0, paid = 0;
            for (Invoice i : invoices) {
                if (!i.isEstimate() && !i.isDraft()) {
                    count++;
                    billed += i.toInr(Math.max(0.0, i.getGrandTotal() - i.getCreditedAmount()));
                    paid += i.toInr(i.getAmountPaid());
                }
            }
            res.setInvoiceCount(count);
            res.setTotalBilled(billed);
            res.setTotalPaid(paid);
            res.setOutstanding(Math.max(0.0, billed - paid));
            return res;
        }).collect(Collectors.toList());
    }

    public CustomerResponse getCustomerDetail(Long userId, Long customerId) {
        Customer c = customerRepository.findById(customerId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found"));
        if (!c.getUserId().equals(userId)) throw new UnauthorizedException("Not your customer");
        
        CustomerResponse res = new CustomerResponse(c);
        List<Invoice> invoices = invoiceRepository.findByUserIdAndCustomerId(userId, customerId);
        res.setInvoiceCount(invoices.size());
        
        double billed = 0, paid = 0;
        for (Invoice i : invoices) {
            if (!i.isDraft()) {
                billed += i.toInr(i.getGrandTotal());
                paid += i.toInr(i.getAmountPaid());
            }
        }
        res.setTotalBilled(billed);
        res.setTotalPaid(paid);
        res.setOutstanding(billed - paid);
        return res;
    }

    @Transactional
    public Customer createCustomer(Long userId, CustomerRequest req) {
        Customer c = new Customer();
        c.setUserId(userId);
        c.setName(req.getName());
        c.setEmail(req.getEmail());
        c.setPhone(req.getPhone());
        c.setAddress(req.getAddress());
        c.setGstin(req.getGstin());
        return customerRepository.save(c);
    }

    @Transactional
    public Customer updateCustomer(Long userId, Long customerId, CustomerRequest req) {
        Customer c = customerRepository.findById(customerId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found"));
        if (!c.getUserId().equals(userId)) throw new UnauthorizedException("Not your customer");
        
        c.setName(req.getName());
        c.setEmail(req.getEmail());
        c.setPhone(req.getPhone());
        c.setAddress(req.getAddress());
        if (req.getGstin() != null) c.setGstin(req.getGstin());
        return customerRepository.save(c);
    }

    @Transactional
    public void deleteCustomer(Long userId, Long customerId) {
        Customer c = customerRepository.findById(customerId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found"));
        if (!c.getUserId().equals(userId)) throw new UnauthorizedException("Not your customer");
        customerRepository.delete(c);
    }

    public com.invoicemate.dto.CustomerStatementDto getStatement(Long customerId, Long userId, java.time.LocalDate from, java.time.LocalDate to) {
        com.invoicemate.model.Customer customer = customerRepository.findByIdAndUserId(customerId, userId)
            .orElseThrow(() -> new com.invoicemate.exception.ResourceNotFoundException("Customer not found"));
        
        // Get all non-estimate invoices for this customer in the date range
        List<com.invoicemate.model.Invoice> invoices = invoiceRepository.findByCustomerIdAndUserIdAndIsEstimateFalseAndInvoiceDateBetween(
            customerId, userId, from, to
        );
        
        // Batch-load all payments for these invoices in 1 query (avoids LAZY/N+1 issues)
        List<Long> invoiceIds = invoices.stream().map(Invoice::getId).collect(Collectors.toList());
        Map<Long, List<Payment>> paymentsByInvoice = invoiceIds.isEmpty()
            ? Collections.emptyMap()
            : paymentRepository.findByInvoiceIdIn(invoiceIds).stream()
                .collect(Collectors.groupingBy(Payment::getInvoiceId));

        // Build entries list
        List<com.invoicemate.dto.StatementEntryDto> entries = new java.util.ArrayList<>();
        double runningBalance = 0.0;
        double totalInvoiced = 0.0;
        double totalPaid = 0.0;
        
        for (com.invoicemate.model.Invoice inv : invoices) {
            double invTotal = inv.toInr(inv.getGrandTotal());
            boolean isForeign = !"INR".equalsIgnoreCase(inv.getCurrency());
            String invDesc = isForeign
                    ? ("Invoice to " + customer.getName() + " (" + CurrencyUtil.formatAmount(inv.getGrandTotal(), inv.getCurrency(), true)
                        + " @ ₹" + inv.getExchangeRate() + ")")
                    : ("Invoice to " + customer.getName());
            runningBalance += invTotal;
            totalInvoiced += invTotal;
            entries.add(new com.invoicemate.dto.StatementEntryDto(
                inv.getInvoiceDate(),
                "INVOICE",
                inv.getInvoiceNumber(),
                invDesc,
                invTotal,
                null,
                runningBalance
            ));
            
            // Add payments for this invoice
            List<Payment> invPayments = paymentsByInvoice.getOrDefault(inv.getId(), Collections.emptyList());
            for (Payment payment : invPayments) {
                if (payment.getPaymentDate() != null &&
                    !payment.getPaymentDate().isBefore(from) &&
                    !payment.getPaymentDate().isAfter(to)) {
                    double paidAmt = inv.toInr(payment.getAmount());
                    String payDesc = isForeign
                            ? ("Payment for " + inv.getInvoiceNumber() + " (" + CurrencyUtil.formatAmount(payment.getAmount(), inv.getCurrency(), true) + ")")
                            : ("Payment for " + inv.getInvoiceNumber());
                    runningBalance -= paidAmt;
                    totalPaid += paidAmt;
                    entries.add(new com.invoicemate.dto.StatementEntryDto(
                        payment.getPaymentDate(),
                        "PAYMENT",
                        payment.getPaymentMethod() != null ? payment.getPaymentMethod() : "Payment",
                        payDesc,
                        null,
                        paidAmt,
                        runningBalance
                    ));
                }
            }
        }
        
        // Sort entries by date
        entries.sort(java.util.Comparator.comparing(com.invoicemate.dto.StatementEntryDto::getDate));
        
        com.invoicemate.dto.CustomerStatementDto stmt = new com.invoicemate.dto.CustomerStatementDto();
        stmt.setCustomerId(customerId);
        stmt.setCustomerName(customer.getName());
        stmt.setCustomerEmail(customer.getEmail());
        stmt.setCustomerPhone(customer.getPhone());
        stmt.setCustomerAddress(customer.getAddress());
        stmt.setFromDate(from.toString());
        stmt.setToDate(to.toString());
        stmt.setTotalInvoiced(totalInvoiced);
        stmt.setTotalPaid(totalPaid);
        stmt.setBalanceDue(totalInvoiced - totalPaid);
        stmt.setEntries(entries);
        return stmt;
    }
}
