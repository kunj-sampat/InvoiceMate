package com.invoicemate.service;

import com.invoicemate.dto.CreditNoteRequest;
import com.invoicemate.dto.CreditNoteResponse;
import com.invoicemate.dto.PagedResponse;
import com.invoicemate.exception.BadRequestException;
import com.invoicemate.exception.ResourceNotFoundException;
import com.invoicemate.exception.UnauthorizedException;
import com.invoicemate.model.*;
import com.invoicemate.repository.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class CreditNoteService {

    private final CreditNoteRepository creditNoteRepository;
    private final InvoiceRepository invoiceRepository;
    private final InvoiceItemRepository itemRepository;
    private final CustomerRepository customerRepository;
    private final ProductRepository productRepository;
    private final StockMovementRepository stockMovementRepository;
    private final InvoiceActivityRepository activityRepository;
    private final UserRepository userRepository;
    private final InvoiceService invoiceService;

    public CreditNoteService(
            CreditNoteRepository creditNoteRepository,
            InvoiceRepository invoiceRepository,
            InvoiceItemRepository itemRepository,
            CustomerRepository customerRepository,
            ProductRepository productRepository,
            StockMovementRepository stockMovementRepository,
            InvoiceActivityRepository activityRepository,
            UserRepository userRepository,
            InvoiceService invoiceService) {
        this.creditNoteRepository = creditNoteRepository;
        this.invoiceRepository = invoiceRepository;
        this.itemRepository = itemRepository;
        this.customerRepository = customerRepository;
        this.productRepository = productRepository;
        this.stockMovementRepository = stockMovementRepository;
        this.activityRepository = activityRepository;
        this.userRepository = userRepository;
        this.invoiceService = invoiceService;
    }

    public List<CreditNoteResponse> getForInvoice(Long userId, Long invoiceId) {
        Invoice inv = invoiceRepository.findById(invoiceId)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice not found"));
        if (!inv.getUserId().equals(userId)) {
            throw new UnauthorizedException("Not your invoice");
        }
        String custName = customerRepository.findById(inv.getCustomerId())
                .filter(c -> c.getUserId() == null || c.getUserId().equals(userId))
                .map(Customer::getName).orElse("Client");
        return creditNoteRepository.findByInvoiceIdOrderByCreatedAtDesc(invoiceId).stream()
                .map(cn -> CreditNoteResponse.from(cn, inv.getInvoiceNumber(), custName, inv.getCurrency(), inv.getExchangeRate()))
                .collect(Collectors.toList());
    }

    public PagedResponse<CreditNoteResponse> getPaged(Long userId, String search, LocalDate from, LocalDate to, int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        LocalDate fromDate = from != null ? from : LocalDate.of(1900, 1, 1);
        LocalDate toDate = to != null ? to : LocalDate.of(2999, 12, 31);
        String q = search != null ? search.trim() : "";

        Page<CreditNote> paged = creditNoteRepository.searchCreditNotes(
                userId, q, fromDate, toDate, PageRequest.of(safePage, safeSize));

        Map<Long, Invoice> invMap = invoiceRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .collect(Collectors.toMap(Invoice::getId, i -> i, (a, b) -> a));
        Map<Long, String> custNames = customerRepository.findByUserId(userId).stream()
                .collect(Collectors.toMap(Customer::getId, Customer::getName, (a, b) -> a));

        List<CreditNoteResponse> mapped = paged.getContent().stream()
                .map(cn -> {
                    Invoice inv = invMap.get(cn.getInvoiceId());
                    String invNum = inv != null ? inv.getInvoiceNumber() : ("#" + cn.getInvoiceId());
                    String curr = inv != null ? inv.getCurrency() : "INR";
                    double rate = inv != null ? inv.getExchangeRate() : 1.0;
                    return CreditNoteResponse.from(cn, invNum, custNames.getOrDefault(cn.getCustomerId(), "Client"), curr, rate);
                })
                .collect(Collectors.toList());

        return PagedResponse.of(paged, mapped);
    }

    @Transactional
    public CreditNoteResponse issueCreditNote(Long userId, CreditNoteRequest req) {
        Invoice inv = invoiceRepository.findById(req.getInvoiceId())
                .orElseThrow(() -> new ResourceNotFoundException("Invoice not found"));
        if (!inv.getUserId().equals(userId)) {
            throw new UnauthorizedException("Not your invoice");
        }
        if (inv.isEstimate() || inv.isDraft()) {
            throw new BadRequestException("Credit notes can only be issued on finalized invoices");
        }

        double maxCreditable = Math.max(0.0, inv.getGrandTotal() - inv.getCreditedAmount());
        if (req.getAmount() > maxCreditable + 0.01) {
            throw new BadRequestException("Credit amount exceeds remaining invoice total (" + String.format("%.2f", maxCreditable) + ")");
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        int nextSeq = user.getNextCreditNoteNumber();
        String cnNumber = "CN-" + String.format("%04d", nextSeq);
        user.setNextCreditNoteNumber(nextSeq + 1);
        userRepository.save(user);

        CreditNote cn = new CreditNote();
        cn.setUserId(userId);
        cn.setInvoiceId(inv.getId());
        cn.setCustomerId(inv.getCustomerId());
        cn.setCreditNoteNumber(cnNumber);
        cn.setIssueDate(req.getIssueDate() != null ? req.getIssueDate() : LocalDate.now());
        cn.setAmount(req.getAmount());
        cn.setReason(req.getReason().trim());
        cn.setRefundMethod(req.getRefundMethod() != null && !req.getRefundMethod().isBlank()
                ? req.getRefundMethod().trim() : "Credit Balance");
        cn.setNotes(req.getNotes());
        cn.setRestockItems(req.isRestockItems());
        cn = creditNoteRepository.save(cn);

        // Update invoice credited total & recompute status
        inv.setCreditedAmount(inv.getCreditedAmount() + req.getAmount());
        inv.setStatus(invoiceService.computeStatus(inv));
        invoiceRepository.save(inv);

        // Restock returned items if requested
        if (req.isRestockItems()) {
            List<InvoiceItem> items = itemRepository.findByInvoiceId(inv.getId());
            for (InvoiceItem item : items) {
                if (item.getProductId() != null && item.getQuantity() > 0) {
                    productRepository.findById(item.getProductId()).ifPresent(prod -> {
                        if (prod.getUserId().equals(userId) && prod.isTrackInventory()) {
                            int before = prod.getStockQuantity();
                            int after = before + item.getQuantity();
                            prod.setStockQuantity(after);
                            productRepository.save(prod);

                            StockMovement sm = new StockMovement();
                            sm.setProductId(prod.getId());
                            sm.setUserId(userId);
                            sm.setDelta(item.getQuantity());
                            sm.setQuantityBefore(before);
                            sm.setQuantityAfter(after);
                            sm.setReason("CREDIT_NOTE_RESTOCK");
                            sm.setReference(cnNumber);
                            sm.setNote("Restocked via credit note for " + inv.getInvoiceNumber());
                            stockMovementRepository.save(sm);
                        }
                    });
                }
            }
        }

        InvoiceActivity act = new InvoiceActivity();
        act.setInvoiceId(inv.getId());
        act.setDescription("Credit Note " + cnNumber + " issued for ₹" + String.format("%.2f", req.getAmount()) + " (" + cn.getReason() + ")");
        activityRepository.save(act);

        String custName = customerRepository.findById(inv.getCustomerId())
                .filter(c -> c.getUserId() == null || c.getUserId().equals(userId))
                .map(Customer::getName).orElse("Client");
        return CreditNoteResponse.from(cn, inv.getInvoiceNumber(), custName);
    }

    @Transactional
    public void deleteCreditNote(Long userId, Long id) {
        CreditNote cn = creditNoteRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Credit note not found"));

        invoiceRepository.findById(cn.getInvoiceId()).ifPresent(inv -> {
            if (inv.getUserId().equals(userId)) {
                inv.setCreditedAmount(Math.max(0.0, inv.getCreditedAmount() - cn.getAmount()));
                inv.setStatus(invoiceService.computeStatus(inv));
                invoiceRepository.save(inv);

                InvoiceActivity act = new InvoiceActivity();
                act.setInvoiceId(inv.getId());
                act.setDescription("Credit Note " + cn.getCreditNoteNumber() + " voided");
                activityRepository.save(act);
            }
        });

        creditNoteRepository.delete(cn);
    }
}
