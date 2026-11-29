package com.invoicemate.controller;

import com.invoicemate.model.Customer;
import com.invoicemate.model.Invoice;
import com.invoicemate.model.Product;
import com.invoicemate.repository.CustomerRepository;
import com.invoicemate.repository.InvoiceRepository;
import com.invoicemate.repository.ProductRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/search")
public class SearchController {

    private final InvoiceRepository invoiceRepository;
    private final CustomerRepository customerRepository;
    private final ProductRepository productRepository;

    public SearchController(InvoiceRepository invoiceRepository,
                            CustomerRepository customerRepository,
                            ProductRepository productRepository) {
        this.invoiceRepository = invoiceRepository;
        this.customerRepository = customerRepository;
        this.productRepository = productRepository;
    }

    private Long getUserId() {
        return (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
    }

    /**
     * Fast global search across invoices, estimates, customers, and products
     * for the Cmd+K / '/' Command Palette.
     */
    @GetMapping
    public Map<String, Object> globalSearch(@RequestParam(required = false, defaultValue = "") String q) {
        Long userId = getUserId();
        String query = q != null ? q.trim() : "";
        LocalDate minDate = LocalDate.of(1900, 1, 1);
        LocalDate maxDate = LocalDate.of(2999, 12, 31);

        Map<Long, Customer> customerMap = customerRepository.findByUserId(userId).stream()
                .filter(c -> c.getId() != null)
                .collect(Collectors.toMap(Customer::getId, c -> c, (a, b) -> a));

        List<Invoice> invPage = invoiceRepository.findPagedFiltered(
                userId, false, "", query, minDate, maxDate, PageRequest.of(0, 5)
        ).getContent();

        List<Invoice> estPage = invoiceRepository.findPagedFiltered(
                userId, true, "", query, minDate, maxDate, PageRequest.of(0, 4)
        ).getContent();

        List<Customer> custPage = customerRepository.findPagedFiltered(
                userId, query, PageRequest.of(0, 5)
        ).getContent();

        List<Product> prodPage = query.isEmpty()
                ? Collections.emptyList()
                : productRepository.findPagedFiltered(userId, query, "ALL", "ALL", PageRequest.of(0, 5)).getContent();

        List<Map<String, Object>> invoices = invPage.stream()
                .map(i -> mapInvoiceSummary(i, customerMap))
                .collect(Collectors.toList());

        List<Map<String, Object>> estimates = estPage.stream()
                .map(i -> mapInvoiceSummary(i, customerMap))
                .collect(Collectors.toList());

        List<Map<String, Object>> customers = custPage.stream().map(c -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", c.getId());
            m.put("name", c.getName());
            m.put("email", c.getEmail());
            m.put("phone", c.getPhone());
            return m;
        }).collect(Collectors.toList());

        List<Map<String, Object>> products = prodPage.stream().map(p -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", p.getId());
            m.put("name", p.getName());
            m.put("sku", p.getSku());
            m.put("category", p.getCategory());
            m.put("price", p.getPrice());
            m.put("stockQuantity", p.getStockQuantity());
            m.put("trackInventory", p.isTrackInventory());
            return m;
        }).collect(Collectors.toList());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("query", query);
        out.put("invoices", invoices);
        out.put("estimates", estimates);
        out.put("customers", customers);
        out.put("products", products);
        return out;
    }

    private Map<String, Object> mapInvoiceSummary(Invoice inv, Map<Long, Customer> customerMap) {
        Customer c = inv.getCustomerId() != null ? customerMap.get(inv.getCustomerId()) : null;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", inv.getId());
        m.put("invoiceNumber", inv.getInvoiceNumber());
        m.put("customerName", c != null ? c.getName() : "Client");
        m.put("grandTotal", inv.getGrandTotal());
        m.put("status", inv.getStatus());
        m.put("invoiceDate", inv.getInvoiceDate());
        m.put("isEstimate", inv.isEstimate());
        return m;
    }
}
