package com.invoicemate.service;

import com.invoicemate.dto.InvoiceItemRequest;
import com.invoicemate.dto.InvoiceRequest;
import com.invoicemate.dto.InvoiceResponse;
import com.invoicemate.dto.PagedResponse;
import com.invoicemate.exception.BadRequestException;
import com.invoicemate.exception.ResourceNotFoundException;
import com.invoicemate.exception.UnauthorizedException;
import com.invoicemate.model.*;
import com.invoicemate.repository.*;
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

    public InvoiceService(InvoiceRepository invoiceRepository, InvoiceItemRepository itemRepository,
                          CustomerRepository customerRepository, UserRepository userRepository,
                          InvoiceActivityRepository activityRepository, ProductRepository productRepository,
                          StockMovementRepository stockMovementRepository) {
        this.invoiceRepository = invoiceRepository;
        this.itemRepository = itemRepository;
        this.customerRepository = customerRepository;
        this.userRepository = userRepository;
        this.activityRepository = activityRepository;
        this.productRepository = productRepository;
        this.stockMovementRepository = stockMovementRepository;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void repairLegacyEstimates() {
        try {
            int fixed = invoiceRepository.repairMisclassifiedEstimates();
            if (fixed > 0) {
                System.out.println(">> [InvoiceMate] Repaired " + fixed + " misclassified estimate record(s).");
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

        return invoices.stream().map(inv -> {
            updateStatusIfOverdue(inv);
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

        List<InvoiceResponse> mapped = paged.getContent().stream().map(inv -> {
            updateStatusIfOverdue(inv);
            Customer c = inv.getCustomerId() != null ? customerMap.get(inv.getCustomerId()) : null;
            return InvoiceResponse.fromInvoice(inv, c, null);
        }).collect(Collectors.toList());

        Map<String, Object> summary = null;
        if (estFlag) {
            List<Invoice> allEst = invoiceRepository.findByUserIdAndIsEstimateOrderByCreatedAtDesc(userId, true);
            long accepted = allEst.stream().filter(e -> "ACCEPTED".equalsIgnoreCase(e.getStatus()) || "CONVERTED".equalsIgnoreCase(e.getStatus())).count();
            long pending = allEst.stream().filter(e -> !"ACCEPTED".equalsIgnoreCase(e.getStatus()) && !"DECLINED".equalsIgnoreCase(e.getStatus()) && !"CONVERTED".equalsIgnoreCase(e.getStatus())).count();
            double totalVal = allEst.stream().mapToDouble(Invoice::getGrandTotal).sum();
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
        saveItems(userId, inv.getId(), inv.getInvoiceNumber(), itemReqs, true);

        est.setStatus("CONVERTED");
        est.setConvertedInvoiceId(inv.getId());
        invoiceRepository.save(est);

        logActivity(est.getId(), "Converted to Invoice " + inv.getInvoiceNumber());
        logActivity(inv.getId(), "Created from Estimate " + est.getInvoiceNumber());

        return getInvoice(userId, inv.getId());
    }

    public InvoiceResponse getInvoice(Long userId, Long invoiceId) {
        Invoice inv = getOwnedInvoice(userId, invoiceId);
        updateStatusIfOverdue(inv);
        Customer c = customerRepository.findById(inv.getCustomerId()).orElse(null);
        List<InvoiceItem> items = itemRepository.findByInvoiceId(invoiceId);
        User user = userRepository.findById(userId).orElse(null);
        return InvoiceResponse.fromInvoice(inv, c, items, user);
    }

    /**
     * Returns raw Invoice entities for a customer, for AI risk analysis.
     * Automatically marks any overdue invoices.
     */
    public List<Invoice> getInvoicesByCustomer(Long userId, Long customerId) {
        List<Invoice> invoices = invoiceRepository.findByUserIdAndCustomerId(userId, customerId);
        invoices.forEach(this::updateStatusIfOverdue);
        return invoices;
    }

    @Transactional
    public InvoiceResponse createInvoice(Long userId, InvoiceRequest req) {
        User user = userRepository.findById(userId).orElseThrow();
        Invoice inv = new Invoice();
        inv.setUserId(userId);
        inv.setCustomerId(req.getCustomerId());
        inv.setInvoiceDate(req.getInvoiceDate() != null ? req.getInvoiceDate() : LocalDate.now());
        inv.setDueDate(req.getDueDate() != null ? req.getDueDate() : inv.getInvoiceDate().plusDays(30));
        
        inv.setDiscountPercent(req.getDiscountPercent());
        inv.setGstPercent(req.getGstPercent());
        inv.setTemplate(req.getTemplate() != null ? req.getTemplate() : "modern");
        inv.setNotes(req.getNotes());
        inv.setDraft(req.isDraft());
        inv.setEstimate(req.isEstimate());
        inv.setAmountPaid(req.getAmountPaid());

        // Update company name and UPI ID on user if provided in invoice request
        if (req.getBusinessName() != null && !req.getBusinessName().isBlank()) {
            user.setBusinessName(req.getBusinessName().trim());
        }
        if (req.getUpiId() != null && !req.getUpiId().isBlank()) {
            user.setUpiId(req.getUpiId().trim());
        }

        // Generate number based on document type or custom input
        if (req.getInvoiceNumber() != null && !req.getInvoiceNumber().trim().isEmpty()) {
            inv.setInvoiceNumber(req.getInvoiceNumber().trim());
        } else if (req.isEstimate()) {
            int nextEst = user.getNextEstimateNumber();
            inv.setInvoiceNumber("EST-" + String.format("%03d", nextEst));
            user.setNextEstimateNumber(nextEst + 1);
            userRepository.save(user);
        } else {
            String invoiceNumber = user.getInvoicePrefix() + String.format("%04d", user.getNextInvoiceNumber());
            inv.setInvoiceNumber(invoiceNumber);
            user.setNextInvoiceNumber(user.getNextInvoiceNumber() + 1);
            userRepository.save(user);
        }

        calculateTotals(inv, req.getItems());
        inv.setStatus(computeStatus(inv));

        inv = invoiceRepository.save(inv);

        saveItems(userId, inv.getId(), inv.getInvoiceNumber(), req.getItems(), !req.isDraft() && !req.isEstimate());
        logActivity(inv.getId(), req.isEstimate() ? "Estimate created" : "Invoice created");

        return getInvoice(userId, inv.getId());
    }

    @Transactional
    public InvoiceResponse updateInvoice(Long userId, Long invoiceId, InvoiceRequest req) {
        Invoice inv = getOwnedInvoice(userId, invoiceId);
        inv.setCustomerId(req.getCustomerId());
        inv.setInvoiceDate(req.getInvoiceDate());
        inv.setDueDate(req.getDueDate());
        inv.setDiscountPercent(req.getDiscountPercent());
        inv.setGstPercent(req.getGstPercent());
        inv.setTemplate(req.getTemplate() != null ? req.getTemplate() : inv.getTemplate());
        inv.setNotes(req.getNotes());
        inv.setDraft(req.isDraft());
        inv.setAmountPaid(req.getAmountPaid());
        if (req.getInvoiceNumber() != null && !req.getInvoiceNumber().trim().isEmpty()) {
            inv.setInvoiceNumber(req.getInvoiceNumber().trim());
        }
        
        if ((req.getBusinessName() != null && !req.getBusinessName().isBlank()) || 
            (req.getUpiId() != null && !req.getUpiId().isBlank())) {
            User user = userRepository.findById(userId).orElse(null);
            if (user != null) {
                if (req.getBusinessName() != null && !req.getBusinessName().isBlank()) {
                    user.setBusinessName(req.getBusinessName().trim());
                }
                if (req.getUpiId() != null && !req.getUpiId().isBlank()) {
                    user.setUpiId(req.getUpiId().trim());
                }
                userRepository.save(user);
            }
        }

        calculateTotals(inv, req.getItems());
        inv.setStatus(computeStatus(inv));
        
        itemRepository.deleteByInvoiceId(inv.getId());
        saveItems(userId, inv.getId(), inv.getInvoiceNumber(), req.getItems(), false);
        
        invoiceRepository.save(inv);
        logActivity(inv.getId(), "Invoice updated");
        
        return getInvoice(userId, inv.getId());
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
     * Fetches full InvoiceResponse objects for a verified list of owned IDs.
     */
    public List<InvoiceResponse> getInvoicesByIds(Long userId, List<Long> invoiceIds, int maxAllowed) {
        if (invoiceIds == null || invoiceIds.isEmpty()) {
            throw new BadRequestException("No invoices selected");
        }
        List<Long> distinctIds = invoiceIds.stream().distinct().toList();
        if (distinctIds.size() > maxAllowed) {
            throw new BadRequestException("Maximum " + maxAllowed + " invoices allowed per batch export");
        }
        List<InvoiceResponse> responses = new ArrayList<>();
        for (Long id : distinctIds) {
            responses.add(getInvoice(userId, id));
        }
        return responses;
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

    private void calculateTotals(Invoice inv, List<InvoiceItemRequest> items) {
        double subtotal = 0;
        if (items != null) {
            for (InvoiceItemRequest item : items) {
                subtotal += item.getQuantity() * item.getPrice();
            }
        }
        inv.setSubtotal(subtotal);
        double discountAmount = subtotal * inv.getDiscountPercent() / 100.0;
        inv.setDiscountAmount(discountAmount);
        double afterDiscount = subtotal - discountAmount;
        double gstAmount = afterDiscount * inv.getGstPercent() / 100.0;
        inv.setGstAmount(gstAmount);
        inv.setGrandTotal(afterDiscount + gstAmount);
    }

    private void saveItems(Long userId, Long invoiceId, String invoiceNumber, List<InvoiceItemRequest> reqItems, boolean deductStock) {
        if (reqItems == null) return;
        for (InvoiceItemRequest reqItem : reqItems) {
            InvoiceItem item = new InvoiceItem();
            item.setInvoiceId(invoiceId);
            item.setProductId(reqItem.getProductId());
            item.setName(reqItem.getName());
            item.setHsnSacCode(reqItem.getHsnSacCode());
            item.setQuantity(reqItem.getQuantity());
            item.setPrice(reqItem.getPrice());
            item.setTotal(reqItem.getQuantity() * reqItem.getPrice());
            itemRepository.save(item);

            if (deductStock && reqItem.getProductId() != null) {
                productRepository.findById(reqItem.getProductId()).ifPresent(prod -> {
                    if (prod.isTrackInventory()) {
                        int before = prod.getStockQuantity();
                        int after = Math.max(0, before - reqItem.getQuantity());
                        prod.setStockQuantity(after);
                        productRepository.save(prod);

                        if (after != before) {
                            StockMovement sm = new StockMovement();
                            sm.setProductId(prod.getId());
                            sm.setUserId(userId);
                            sm.setDelta(after - before);
                            sm.setQuantityBefore(before);
                            sm.setQuantityAfter(after);
                            sm.setReason("INVOICE_DEDUCT");
                            sm.setReference(invoiceNumber);
                            sm.setNote("Deducted via invoice " + invoiceNumber);
                            stockMovementRepository.save(sm);
                        }
                    }
                });
            }
        }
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

    private void updateStatusIfOverdue(Invoice inv) {
        if (!inv.isDraft() && !inv.isEstimate() && !"PAID".equalsIgnoreCase(inv.getStatus())
                && inv.getDueDate() != null && inv.getDueDate().isBefore(LocalDate.now())) {
            inv.setStatus("OVERDUE");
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
        if (token == null || token.trim().isEmpty()) {
            throw new ResourceNotFoundException("Invalid or missing invoice token");
        }

        Invoice inv = invoiceRepository.findByShareToken(token).orElse(null);
        if (inv == null) {
            try {
                Long id = Long.parseLong(token);
                inv = invoiceRepository.findById(id).orElse(null);
            } catch (Exception ignored) {}
        }

        if (inv == null) {
            throw new ResourceNotFoundException("Invoice not found or public link has expired");
        }

        if (inv.getShareToken() == null || inv.getShareToken().isEmpty()) {
            inv.setShareToken(java.util.UUID.randomUUID().toString().replace("-", ""));
            invoiceRepository.save(inv);
        }

        updateStatusIfOverdue(inv);
        Customer c = customerRepository.findById(inv.getCustomerId()).orElse(null);
        List<InvoiceItem> items = itemRepository.findByInvoiceId(inv.getId());
        User user = userRepository.findById(inv.getUserId()).orElse(null);

        logActivity(inv.getId(), "Invoice viewed by client via public link");

        return InvoiceResponse.fromInvoice(inv, c, items, user);
    }

    public Invoice getInvoiceEntityByToken(String token) {
        Invoice inv = invoiceRepository.findByShareToken(token).orElse(null);
        if (inv == null) {
            try {
                Long id = Long.parseLong(token);
                inv = invoiceRepository.findById(id).orElse(null);
            } catch (Exception ignored) {}
        }
        if (inv == null) throw new ResourceNotFoundException("Invoice not found");
        return inv;
    }
}
