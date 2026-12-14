package com.invoicemate.service;

import com.invoicemate.config.CurrencyUtil;
import com.invoicemate.dto.InvoiceItemRequest;
import com.invoicemate.dto.InvoiceRequest;
import com.invoicemate.dto.InvoiceResponse;
import com.invoicemate.dto.PagedResponse;
import com.invoicemate.exception.BadRequestException;
import com.invoicemate.exception.ResourceNotFoundException;
import com.invoicemate.exception.UnauthorizedException;
import com.invoicemate.model.*;
import com.invoicemate.repository.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class InvoiceService {

    private final InvoiceRepository invoiceRepository;
    private final InvoiceItemRepository itemRepository;
    private final CustomerRepository customerRepository;
    private final UserRepository userRepository;
    private final InvoiceActivityRepository activityRepository;
    private final ProductRepository productRepository;
    private final StockMovementRepository stockMovementRepository;
    private final ForexService forexService;

    public InvoiceService(InvoiceRepository invoiceRepository, InvoiceItemRepository itemRepository,
                          CustomerRepository customerRepository, UserRepository userRepository,
                          InvoiceActivityRepository activityRepository, ProductRepository productRepository,
                          StockMovementRepository stockMovementRepository) {
        this(invoiceRepository, itemRepository, customerRepository, userRepository,
                activityRepository, productRepository, stockMovementRepository, null);
    }

    @Autowired
    public InvoiceService(InvoiceRepository invoiceRepository, InvoiceItemRepository itemRepository,
                          CustomerRepository customerRepository, UserRepository userRepository,
                          InvoiceActivityRepository activityRepository, ProductRepository productRepository,
                          StockMovementRepository stockMovementRepository,
                          @Autowired(required = false) ForexService forexService) {
        this.invoiceRepository = invoiceRepository;
        this.itemRepository = itemRepository;
        this.customerRepository = customerRepository;
        this.userRepository = userRepository;
        this.activityRepository = activityRepository;
        this.productRepository = productRepository;
        this.stockMovementRepository = stockMovementRepository;
        this.forexService = forexService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void repairLegacyEstimates() {
        try {
            int fixed = invoiceRepository.repairMisclassifiedEstimates();
            if (fixed > 0) {
                System.out.println(">> [InvoiceMate] Repaired " + fixed + " misclassified estimate record(s).");
            }
            List<Invoice> missingTokens = invoiceRepository.findByShareTokenIsNullOrShareToken("");
            if (missingTokens != null && !missingTokens.isEmpty()) {
                for (Invoice inv : missingTokens) {
                    inv.setShareToken(UUID.randomUUID().toString().replace("-", ""));
                }
                invoiceRepository.saveAll(missingTokens);
            }
        } catch (Exception ignored) {}
    }

    public List<InvoiceResponse> getInvoices(Long userId, String status, String search, LocalDate from, LocalDate to) {
        return getInvoices(userId, status, search, from, to, false);
    }

    public List<InvoiceResponse> getInvoices(Long userId, String status, String search, LocalDate from, LocalDate to, Boolean isEstimate) {
        List<Invoice> invoices = invoiceRepository.findByUserIdOrderByCreatedAtDesc(userId);

        // Filter by isEstimate (default to false if isEstimate is null or false)
        if (isEstimate != null) {
            boolean target = isEstimate;
            invoices.removeIf(i -> i.isEstimate() != target);
        }

        // Filter by status (handles PENDING, Pending, PARTIALLY_PAID, Partially Paid, etc.)
        if (status != null && !status.trim().isEmpty()) {
            String norm = status.trim().toUpperCase().replace(" ", "_");
            invoices.removeIf(i -> {
                String s = i.getStatus() != null ? i.getStatus().trim().toUpperCase().replace(" ", "_") : "";
                return !s.equals(norm);
            });
        }

        // Filter date from
        if (from != null) {
            invoices.removeIf(i -> i.getInvoiceDate() == null || i.getInvoiceDate().isBefore(from));
        }

        // Filter date to
        if (to != null) {
            invoices.removeIf(i -> i.getInvoiceDate() == null || i.getInvoiceDate().isAfter(to));
        }

        Map<Long, Customer> customerMap = customerRepository.findByUserId(userId).stream()
                .filter(c -> c.getId() != null)
                .collect(Collectors.toMap(Customer::getId, c -> c, (a, b) -> a));

        // Filter search query across invoiceNumber and customerName
        if (search != null && !search.trim().isEmpty()) {
            String q = search.trim().toLowerCase();
            invoices.removeIf(i -> {
                boolean matchNum = i.getInvoiceNumber() != null && i.getInvoiceNumber().toLowerCase().contains(q);
                Customer c = i.getCustomerId() != null ? customerMap.get(i.getCustomerId()) : null;
                boolean matchCust = c != null && c.getName() != null && c.getName().toLowerCase().contains(q);
                return !matchNum && !matchCust;
            });
        }

        batchSyncOverdueStatuses(invoices);
        return invoices.stream().map(inv -> {
            Customer c = inv.getCustomerId() != null ? customerMap.get(inv.getCustomerId()) : null;
            return InvoiceResponse.fromInvoice(inv, c, null);
        }).collect(Collectors.toList());
    }

    public List<InvoiceResponse> getInvoicesByType(Long userId, String search, String status, boolean isEstimate) {
        return getInvoices(userId, status, search, null, null, isEstimate);
    }

    public PagedResponse<InvoiceResponse> getInvoicesPaged(
            Long userId, String status, String search, LocalDate from, LocalDate to,
            Boolean isEstimate, int page, int size) {
        boolean estFlag = isEstimate != null && isEstimate;
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), 100);

        String normStatus = (status != null && !status.trim().isEmpty())
                ? status.trim().toUpperCase().replace(" ", "_") : "";
        String normSearch = search != null ? search.trim() : "";
        LocalDate fromDate = from != null ? from : LocalDate.of(1900, 1, 1);
        LocalDate toDate = to != null ? to : LocalDate.of(2999, 12, 31);

        Page<Invoice> paged = invoiceRepository.findPagedFiltered(
                userId, estFlag, normStatus, normSearch, fromDate, toDate,
                PageRequest.of(safePage, safeSize));

        Map<Long, Customer> customerMap = customerRepository.findByUserId(userId).stream()
                .filter(c -> c.getId() != null)
                .collect(Collectors.toMap(Customer::getId, c -> c, (a, b) -> a));

        batchSyncOverdueStatuses(paged.getContent());
        List<InvoiceResponse> mapped = paged.getContent().stream().map(inv -> {
            Customer c = inv.getCustomerId() != null ? customerMap.get(inv.getCustomerId()) : null;
            return InvoiceResponse.fromInvoice(inv, c, null);
        }).collect(Collectors.toList());

        Map<String, Object> summary = null;
        if (estFlag) {
            List<Invoice> allEst = invoiceRepository.findByUserIdAndIsEstimateOrderByCreatedAtDesc(userId, true);
            long accepted = allEst.stream().filter(e -> "ACCEPTED".equalsIgnoreCase(e.getStatus()) || "CONVERTED".equalsIgnoreCase(e.getStatus())).count();
            long pending = allEst.stream().filter(e -> !"ACCEPTED".equalsIgnoreCase(e.getStatus()) && !"DECLINED".equalsIgnoreCase(e.getStatus()) && !"CONVERTED".equalsIgnoreCase(e.getStatus())).count();
            double totalVal = allEst.stream().mapToDouble(e -> e.toInr(e.getGrandTotal())).sum();
            summary = new LinkedHashMap<>();
            summary.put("totalCount", allEst.size());
            summary.put("acceptedCount", accepted);
            summary.put("pendingCount", pending);
            summary.put("totalValue", totalVal);
        }

        return PagedResponse.of(paged, mapped, summary);
    }

    @Transactional
    public InvoiceResponse convertEstimateToInvoice(Long userId, Long estimateId) {
        Invoice est = getOwnedInvoice(userId, estimateId);
        if (!est.isEstimate()) {
            throw new BadRequestException("This document is already an invoice");
        }
        if (est.getConvertedInvoiceId() != null) {
            throw new BadRequestException("This estimate has already been converted to an invoice");
        }

        List<InvoiceItem> estItems = itemRepository.findByInvoiceId(est.getId());
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        Invoice inv = new Invoice();
        inv.setUserId(userId);
        inv.setCustomerId(est.getCustomerId());
        inv.setInvoiceDate(LocalDate.now());
        int terms = user.getDefaultPaymentTermsDays() > 0 ? user.getDefaultPaymentTermsDays() : 15;
        inv.setDueDate(LocalDate.now().plusDays(terms));
        inv.setDiscountPercent(est.getDiscountPercent());
        inv.setDiscountAmount(est.getDiscountAmount());
        inv.setGstPercent(est.getGstPercent());
        inv.setGstAmount(est.getGstAmount());
        inv.setSubtotal(est.getSubtotal());
        inv.setGrandTotal(est.getGrandTotal());
        inv.setCurrency(est.getCurrency());
        inv.setExchangeRate(est.getExchangeRate());
        inv.setExchangeRateDate(est.getExchangeRateDate());
        inv.setExchangeRateSource(est.getExchangeRateSource());
        inv.setInrGrandTotal(est.getInrGrandTotal());
        inv.setAmountPaid(0.0);
        inv.setCreditedAmount(0.0);
        inv.setTemplate(est.getTemplate() != null ? est.getTemplate() : "modern");
        inv.setNotes(est.getNotes());
        inv.setDraft(false);
        inv.setEstimate(false);
        inv.setConvertedFromEstimateId(est.getId());

        String prefix = (user.getInvoicePrefix() != null && !user.getInvoicePrefix().isBlank()) ? user.getInvoicePrefix() : "INV";
        String invoiceNumber = prefix + String.format("%04d", user.getNextInvoiceNumber());
        inv.setInvoiceNumber(invoiceNumber);
        user.setNextInvoiceNumber(user.getNextInvoiceNumber() + 1);
        userRepository.save(user);

        inv.setStatus("PENDING");
        inv = invoiceRepository.save(inv);

        List<InvoiceItemRequest> itemReqs = estItems.stream().map(i -> {
            InvoiceItemRequest ir = new InvoiceItemRequest();
            ir.setProductId(i.getProductId());
            ir.setName(i.getName());
            ir.setHsnSacCode(i.getHsnSacCode());
            ir.setQuantity(i.getQuantity());
            ir.setPrice(i.getPrice());
            return ir;
        }).collect(Collectors.toList());
        List<InvoiceItem> savedItems = saveItems(inv.getId(), itemReqs);

        est.setStatus("CONVERTED");
        est.setConvertedInvoiceId(inv.getId());
        invoiceRepository.save(est);

        logActivity(est.getId(), "Converted to Invoice " + inv.getInvoiceNumber());
        logActivity(inv.getId(), "Created from Estimate " + est.getInvoiceNumber());

        Customer cust = loadOwnedCustomer(userId, inv.getCustomerId());
        return InvoiceResponse.fromInvoice(inv, cust, savedItems, user);
    }

    public record InvoicePdfBundle(InvoiceResponse invoice, User user) {}

    public InvoicePdfBundle getInvoicePdfBundle(Long userId, Long invoiceId) {
        Invoice inv = getOwnedInvoice(userId, invoiceId);
        if (markOverdueIfNeeded(inv)) {
            invoiceRepository.save(inv);
        }
        Customer c = loadOwnedCustomer(userId, inv.getCustomerId());
        List<InvoiceItem> items = itemRepository.findByInvoiceId(invoiceId);
        User user = userRepository.findById(userId).orElse(null);
        return new InvoicePdfBundle(InvoiceResponse.fromInvoice(inv, c, items, user), user);
    }

    public InvoiceResponse getInvoice(Long userId, Long invoiceId) {
        return getInvoicePdfBundle(userId, invoiceId).invoice();
    }

    /**
     * Batch-hydrates detailed invoice DTOs in constant O(1) SQL queries (4 queries total
     * regardless of invoice count), eliminating per-row N+1 lookups on reports and exports.
     */
    public List<InvoiceResponse> hydrateDetailedInvoices(Long userId, List<Invoice> invoices) {
        if (invoices == null || invoices.isEmpty()) {
            return List.of();
        }
        List<Long> invoiceIds = invoices.stream()
                .map(Invoice::getId)
                .filter(Objects::nonNull)
                .toList();

        User user = userRepository.findById(userId).orElse(null);
        Map<Long, Customer> customerMap = customerRepository.findByUserId(userId).stream()
                .filter(c -> c.getId() != null)
                .collect(Collectors.toMap(Customer::getId, c -> c, (a, b) -> a));
        Map<Long, List<InvoiceItem>> itemsByInvoice = invoiceIds.isEmpty()
                ? Map.of()
                : itemRepository.findByInvoiceIdIn(invoiceIds).stream()
                        .collect(Collectors.groupingBy(InvoiceItem::getInvoiceId));

        batchSyncOverdueStatuses(invoices);

        return invoices.stream()
                .map(inv -> {
                    Customer c = inv.getCustomerId() != null ? customerMap.get(inv.getCustomerId()) : null;
                    List<InvoiceItem> items = inv.getId() != null ? itemsByInvoice.getOrDefault(inv.getId(), List.of()) : List.of();
                    return InvoiceResponse.fromInvoice(inv, c, items, user);
                })
                .collect(Collectors.toList());
    }

    /**
     * Returns raw Invoice entities for a customer, for AI risk analysis.
     * Automatically marks any overdue invoices.
     */
    public List<Invoice> getInvoicesByCustomer(Long userId, Long customerId) {
        List<Invoice> invoices = invoiceRepository.findByUserIdAndCustomerId(userId, customerId);
        batchSyncOverdueStatuses(invoices);
        return invoices;
    }

    @Transactional
    public InvoiceResponse createInvoice(Long userId, InvoiceRequest req) {
        User user = userRepository.findById(userId).orElseThrow();
        Customer cust = verifyCustomerOwnership(userId, req.getCustomerId());
        Invoice inv = new Invoice();
        inv.setUserId(userId);
        inv.setCustomerId(req.getCustomerId());
        inv.setInvoiceDate(req.getInvoiceDate() != null ? req.getInvoiceDate() : LocalDate.now());
        inv.setDueDate(req.getDueDate() != null ? req.getDueDate() : inv.getInvoiceDate().plusDays(30));

        inv.setDiscountPercent(clampPercent(req.getDiscountPercent()));
        inv.setGstPercent(clampPercent(req.getGstPercent()));
        inv.setTemplate(req.getTemplate() != null ? req.getTemplate() : "modern");
        inv.setNotes(req.getNotes());
        inv.setDraft(req.isDraft());
        inv.setEstimate(req.isEstimate());
        inv.setAmountPaid(Math.max(0.0, req.getAmountPaid()));

        // Update company name and UPI ID on user if provided in invoice request
        boolean userDirty = false;
        if (req.getBusinessName() != null && !req.getBusinessName().isBlank()) {
            user.setBusinessName(req.getBusinessName().trim());
            userDirty = true;
        }
        if (req.getUpiId() != null && !req.getUpiId().isBlank()) {
            user.setUpiId(req.getUpiId().trim());
            userDirty = true;
        }

        // Generate number based on document type or custom input
        if (req.getInvoiceNumber() != null && !req.getInvoiceNumber().trim().isEmpty()) {
            inv.setInvoiceNumber(req.getInvoiceNumber().trim());
        } else if (req.isEstimate()) {
            int nextEst = user.getNextEstimateNumber();
            inv.setInvoiceNumber("EST-" + String.format("%03d", nextEst));
            user.setNextEstimateNumber(nextEst + 1);
            userDirty = true;
        } else {
            String invoiceNumber = user.getInvoicePrefix() + String.format("%04d", user.getNextInvoiceNumber());
            inv.setInvoiceNumber(invoiceNumber);
            user.setNextInvoiceNumber(user.getNextInvoiceNumber() + 1);
            userDirty = true;
        }
        if (userDirty) {
            userRepository.save(user);
        }

        calculateTotals(inv, req.getItems());
        applyExchangeRate(inv, req);
        inv.setStatus(computeStatus(inv));

        inv = invoiceRepository.save(inv);

        List<InvoiceItem> savedItems = saveItems(inv.getId(), req.getItems());
        logActivity(inv.getId(), req.isEstimate() ? "Estimate created" : "Invoice created");

        return InvoiceResponse.fromInvoice(inv, cust, savedItems, user);
    }

    @Transactional
    public InvoiceResponse updateInvoice(Long userId, Long invoiceId, InvoiceRequest req) {
        Invoice inv = getOwnedInvoice(userId, invoiceId);
        Customer cust = verifyCustomerOwnership(userId, req.getCustomerId());
        inv.setCustomerId(req.getCustomerId());
        inv.setInvoiceDate(req.getInvoiceDate());
        inv.setDueDate(req.getDueDate());
        inv.setDiscountPercent(clampPercent(req.getDiscountPercent()));
        inv.setGstPercent(clampPercent(req.getGstPercent()));
        inv.setTemplate(req.getTemplate() != null ? req.getTemplate() : inv.getTemplate());
        inv.setNotes(req.getNotes());
        inv.setDraft(req.isDraft());
        inv.setAmountPaid(Math.max(0.0, req.getAmountPaid()));
        if (req.getInvoiceNumber() != null && !req.getInvoiceNumber().trim().isEmpty()) {
            inv.setInvoiceNumber(req.getInvoiceNumber().trim());
        }
        
        User user = userRepository.findById(userId).orElse(null);
        if (user != null && ((req.getBusinessName() != null && !req.getBusinessName().isBlank()) ||
            (req.getUpiId() != null && !req.getUpiId().isBlank()))) {
            if (req.getBusinessName() != null && !req.getBusinessName().isBlank()) {
                user.setBusinessName(req.getBusinessName().trim());
            }
            if (req.getUpiId() != null && !req.getUpiId().isBlank()) {
                user.setUpiId(req.getUpiId().trim());
            }
            userRepository.save(user);
        }

        calculateTotals(inv, req.getItems());
        applyExchangeRate(inv, req);
        inv.setStatus(computeStatus(inv));
        
        itemRepository.deleteByInvoiceId(inv.getId());
        List<InvoiceItem> savedItems = saveItems(inv.getId(), req.getItems());
        
        inv = invoiceRepository.save(inv);
        logActivity(inv.getId(), inv.isEstimate() ? "Estimate updated" : "Invoice updated");
        
        return InvoiceResponse.fromInvoice(inv, cust, savedItems, user);
    }

    @Transactional
    public void deleteInvoice(Long userId, Long invoiceId) {
        Invoice inv = getOwnedInvoice(userId, invoiceId);
        itemRepository.deleteByInvoiceId(inv.getId());
        activityRepository.deleteByInvoiceId(inv.getId());
        invoiceRepository.delete(inv);
    }

    /**
     * Atomically verifies ownership of all requested invoices and deletes them.
     */
    @Transactional
    public int bulkDeleteInvoices(Long userId, List<Long> invoiceIds) {
        if (invoiceIds == null || invoiceIds.isEmpty()) {
            throw new BadRequestException("No invoices selected");
        }
        if (invoiceIds.size() > 50) {
            throw new BadRequestException("Maximum 50 invoices per bulk delete");
        }
        List<Long> distinctIds = invoiceIds.stream().distinct().toList();
        List<Invoice> owned = new ArrayList<>();
        for (Long id : distinctIds) {
            owned.add(getOwnedInvoice(userId, id));
        }
        for (Invoice inv : owned) {
            itemRepository.deleteByInvoiceId(inv.getId());
            activityRepository.deleteByInvoiceId(inv.getId());
            invoiceRepository.delete(inv);
        }
        return owned.size();
    }

    /**
     * Fetches full InvoiceResponse objects for a verified list of owned IDs in O(1) SQL queries.
     */
    public List<InvoiceResponse> getInvoicesByIds(Long userId, List<Long> invoiceIds, int maxAllowed) {
        if (invoiceIds == null || invoiceIds.isEmpty()) {
            throw new BadRequestException("No invoices selected");
        }
        List<Long> distinctIds = invoiceIds.stream().distinct().toList();
        if (distinctIds.size() > maxAllowed) {
            throw new BadRequestException("Maximum " + maxAllowed + " invoices allowed per batch export");
        }
        Map<Long, Invoice> foundMap = invoiceRepository.findAllById(distinctIds).stream()
                .filter(inv -> inv.getId() != null)
                .collect(Collectors.toMap(Invoice::getId, inv -> inv, (a, b) -> a));
        List<Invoice> ownedOrdered = new ArrayList<>(distinctIds.size());
        for (Long id : distinctIds) {
            Invoice inv = foundMap.get(id);
            if (inv == null) throw new ResourceNotFoundException("Invoice not found");
            if (!Objects.equals(inv.getUserId(), userId)) throw new UnauthorizedException("Not your invoice");
            ownedOrdered.add(inv);
        }
        return hydrateDetailedInvoices(userId, ownedOrdered);
    }

    @Transactional
    public InvoiceResponse duplicateInvoice(Long userId, Long invoiceId) {
        Invoice original = getOwnedInvoice(userId, invoiceId);
        List<InvoiceItem> items = itemRepository.findByInvoiceId(invoiceId);
        
        InvoiceRequest req = new InvoiceRequest();
        req.setCustomerId(original.getCustomerId());
        req.setInvoiceDate(LocalDate.now());
        req.setDueDate(LocalDate.now().plusDays(30));
        req.setDiscountPercent(original.getDiscountPercent());
        req.setGstPercent(original.getGstPercent());
        req.setTemplate(original.getTemplate());
        req.setCurrency(original.getCurrency());
        req.setNotes(original.getNotes());
        req.setDraft(true);
        
        List<InvoiceItemRequest> itemReqs = items.stream().map(i -> {
            InvoiceItemRequest ir = new InvoiceItemRequest();
            ir.setProductId(i.getProductId());
            ir.setName(i.getName());
            ir.setQuantity(i.getQuantity());
            ir.setPrice(i.getPrice());
            return ir;
        }).collect(Collectors.toList());
        req.setItems(itemReqs);
        
        return createInvoice(userId, req);
    }

    private Invoice getOwnedInvoice(Long userId, Long invoiceId) {
        Invoice inv = invoiceRepository.findById(invoiceId)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice not found"));
        if (!inv.getUserId().equals(userId)) throw new UnauthorizedException("Not your invoice");
        return inv;
    }

    private Customer loadOwnedCustomer(Long userId, Long customerId) {
        if (customerId == null) return null;
        Customer c = customerRepository.findById(customerId).orElse(null);
        if (c != null && c.getUserId() != null && !c.getUserId().equals(userId)) {
            return null;
        }
        return c;
    }

    private Customer verifyCustomerOwnership(Long userId, Long customerId) {
        if (customerId == null) return null;
        Customer c = customerRepository.findById(customerId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found"));
        if (c.getUserId() != null && !c.getUserId().equals(userId)) {
            throw new UnauthorizedException("Not your customer");
        }
        return c;
    }

    private double clampPercent(double val) {
        if (Double.isNaN(val) || Double.isInfinite(val)) return 0.0;
        return Math.max(0.0, Math.min(100.0, val));
    }

    private void calculateTotals(Invoice inv, List<InvoiceItemRequest> items) {
        double subtotal = 0.0;
        if (items != null) {
            for (InvoiceItemRequest item : items) {
                if (item.getQuantity() <= 0) {
                    throw new BadRequestException("Item quantity must be at least 1");
                }
                if (item.getPrice() < 0 || Double.isNaN(item.getPrice()) || Double.isInfinite(item.getPrice())) {
                    throw new BadRequestException("Item price cannot be negative");
                }
                subtotal += item.getQuantity() * item.getPrice();
            }
        }
        subtotal = Math.max(0.0, subtotal);
        inv.setSubtotal(subtotal);
        double discPct = clampPercent(inv.getDiscountPercent());
        double gstPct = clampPercent(inv.getGstPercent());
        inv.setDiscountPercent(discPct);
        inv.setGstPercent(gstPct);
        double discountAmount = Math.max(0.0, subtotal * discPct / 100.0);
        inv.setDiscountAmount(discountAmount);
        double afterDiscount = Math.max(0.0, subtotal - discountAmount);
        double gstAmount = Math.max(0.0, afterDiscount * gstPct / 100.0);
        inv.setGstAmount(gstAmount);
        inv.setGrandTotal(Math.max(0.0, afterDiscount + gstAmount));
    }

    private void applyExchangeRate(Invoice inv, InvoiceRequest req) {
        String requestedCurr = (req != null && req.getCurrency() != null && !req.getCurrency().isBlank())
                ? req.getCurrency()
                : (inv.getCurrency() != null ? inv.getCurrency() : "INR");
        String currency = CurrencyUtil.normalizeCurrency(requestedCurr);
        inv.setCurrency(currency);

        if ("INR".equals(currency)) {
            inv.setExchangeRate(1.0);
            inv.setExchangeRateDate(inv.getInvoiceDate() != null ? inv.getInvoiceDate() : LocalDate.now());
            inv.setExchangeRateSource("Base Currency (INR)");
            inv.setInrGrandTotal(CurrencyUtil.round2(inv.getGrandTotal()));
            return;
        }

        if (req != null && req.getExchangeRate() != null && req.getExchangeRate() > 0
                && !Double.isNaN(req.getExchangeRate()) && !Double.isInfinite(req.getExchangeRate())) {
            inv.setExchangeRate(CurrencyUtil.roundRate(req.getExchangeRate()));
            inv.setExchangeRateDate(req.getExchangeRateDate() != null
                    ? req.getExchangeRateDate()
                    : (inv.getInvoiceDate() != null ? inv.getInvoiceDate() : LocalDate.now()));
            String src = (req.getExchangeRateSource() != null && !req.getExchangeRateSource().isBlank())
                    ? req.getExchangeRateSource().trim() : "Locked Rate";
            inv.setExchangeRateSource(src.length() > 60 ? src.substring(0, 60) : src);
        } else if (forexService != null) {
            ForexService.ForexQuote quote = forexService.fetchRateToInr(currency, inv.getInvoiceDate());
            inv.setExchangeRate(quote.rate());
            inv.setExchangeRateDate(quote.date());
            inv.setExchangeRateSource(quote.source());
        } else {
            throw new BadRequestException("Exchange rate is required for currency " + currency);
        }

        inv.setInrGrandTotal(inv.toInr(inv.getGrandTotal()));
    }

    // Stock additions and reductions are strictly manual; creating or editing invoices must not mutate inventory.
    private List<InvoiceItem> saveItems(Long invoiceId, List<InvoiceItemRequest> reqItems) {
        if (reqItems == null || reqItems.isEmpty()) return List.of();
        List<InvoiceItem> batch = new ArrayList<>(reqItems.size());
        for (InvoiceItemRequest reqItem : reqItems) {
            InvoiceItem item = new InvoiceItem();
            item.setInvoiceId(invoiceId);
            item.setProductId(reqItem.getProductId());
            item.setName(reqItem.getName());
            item.setHsnSacCode(reqItem.getHsnSacCode());
            item.setQuantity(reqItem.getQuantity());
            item.setPrice(reqItem.getPrice());
            item.setTotal(reqItem.getQuantity() * reqItem.getPrice());
            batch.add(item);
        }
        itemRepository.saveAll(batch);
        return batch;
    }

    public String computeStatus(Invoice inv) {
        if (inv.isEstimate()) {
            if ("CONVERTED".equalsIgnoreCase(inv.getStatus()) || "ACCEPTED".equalsIgnoreCase(inv.getStatus())
                    || "DECLINED".equalsIgnoreCase(inv.getStatus())) {
                return inv.getStatus().toUpperCase();
            }
            return inv.isDraft() ? "DRAFT" : "SENT";
        }
        if (inv.isDraft()) return "DRAFT";
        double credited = inv.getCreditedAmount();
        if (inv.getGrandTotal() > 0 && credited >= inv.getGrandTotal() - 0.01) return "CREDITED";
        double effectiveTotal = Math.max(0.0, inv.getGrandTotal() - credited);
        if (inv.getAmountPaid() >= effectiveTotal - 0.01) return "PAID";
        if (inv.getAmountPaid() > 0) return "PARTIALLY_PAID";
        if (inv.getDueDate() != null && inv.getDueDate().isBefore(LocalDate.now())) return "OVERDUE";
        return "PENDING";
    }

    private boolean markOverdueIfNeeded(Invoice inv) {
        if (inv == null || inv.isDraft() || inv.isEstimate()) {
            return false;
        }
        String st = inv.getStatus();
        if ("PAID".equalsIgnoreCase(st) || "CREDITED".equalsIgnoreCase(st) || "OVERDUE".equalsIgnoreCase(st)) {
            return false;
        }
        if (inv.getDueDate() != null && inv.getDueDate().isBefore(LocalDate.now())) {
            inv.setStatus("OVERDUE");
            return true;
        }
        return false;
    }

    private void batchSyncOverdueStatuses(List<Invoice> invoices) {
        if (invoices == null || invoices.isEmpty()) return;
        List<Invoice> dirty = new ArrayList<>();
        for (Invoice inv : invoices) {
            if (markOverdueIfNeeded(inv)) {
                dirty.add(inv);
            }
        }
        if (!dirty.isEmpty()) {
            invoiceRepository.saveAll(dirty);
        }
    }

    private void updateStatusIfOverdue(Invoice inv) {
        if (markOverdueIfNeeded(inv)) {
            invoiceRepository.save(inv);
        }
    }

    private void logActivity(Long invoiceId, String desc) {
        InvoiceActivity act = new InvoiceActivity();
        act.setInvoiceId(invoiceId);
        act.setDescription(desc);
        activityRepository.save(act);
    }

    @Transactional
    public InvoiceResponse getPublicInvoiceByToken(String token) {
        Invoice inv = findInvoiceByShareTokenOnly(token);
        updateStatusIfOverdue(inv);
        Customer c = loadOwnedCustomer(inv.getUserId(), inv.getCustomerId());
        List<InvoiceItem> items = itemRepository.findByInvoiceId(inv.getId());
        User user = userRepository.findById(inv.getUserId()).orElse(null);

        logActivity(inv.getId(), "Invoice viewed by client via public link");

        return InvoiceResponse.fromInvoice(inv, c, items, user);
    }

    public Invoice getInvoiceEntityByToken(String token) {
        return findInvoiceByShareTokenOnly(token);
    }

    private Invoice findInvoiceByShareTokenOnly(String token) {
        if (token == null || token.trim().length() < 8) {
            throw new ResourceNotFoundException("Invalid or missing invoice share token");
        }
        return invoiceRepository.findByShareToken(token.trim())
                .orElseThrow(() -> new ResourceNotFoundException("Invoice not found or public link has expired"));
    }
}
