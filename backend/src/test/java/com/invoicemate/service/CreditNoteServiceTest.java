package com.invoicemate.service;

import com.invoicemate.dto.CreditNoteRequest;
import com.invoicemate.dto.CreditNoteResponse;
import com.invoicemate.exception.BadRequestException;
import com.invoicemate.model.*;
import com.invoicemate.repository.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CreditNoteServiceTest {

    @Mock private CreditNoteRepository creditNoteRepository;
    @Mock private InvoiceRepository invoiceRepository;
    @Mock private InvoiceItemRepository itemRepository;
    @Mock private CustomerRepository customerRepository;
    @Mock private ProductRepository productRepository;
    @Mock private StockMovementRepository stockMovementRepository;
    @Mock private InvoiceActivityRepository activityRepository;
    @Mock private UserRepository userRepository;
    @Mock private InvoiceService invoiceService;

    @InjectMocks
    private CreditNoteService creditNoteService;

    @Test
    void issueCreditNoteUpdatesInvoiceAndRestocksItems() {
        Invoice inv = new Invoice();
        inv.setId(10L);
        inv.setUserId(1L);
        inv.setCustomerId(2L);
        inv.setInvoiceNumber("INV-0010");
        inv.setGrandTotal(1000.0);
        inv.setCreditedAmount(0.0);
        inv.setDraft(false);
        inv.setEstimate(false);

        User user = new User();
        user.setId(1L);
        user.setNextCreditNoteNumber(1);

        InvoiceItem item = new InvoiceItem();
        item.setInvoiceId(10L);
        item.setProductId(9L);
        item.setQuantity(3);

        Product prod = new Product();
        prod.setId(9L);
        prod.setUserId(1L);
        prod.setTrackInventory(true);
        prod.setStockQuantity(10);

        Customer cust = new Customer();
        cust.setId(2L);
        cust.setName("Kunj");

        CreditNoteRequest req = new CreditNoteRequest();
        req.setInvoiceId(10L);
        req.setAmount(1000.0);
        req.setReason("Goods Returned");
        req.setRestockItems(true);

        when(invoiceRepository.findById(10L)).thenReturn(Optional.of(inv));
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        when(creditNoteRepository.save(any(CreditNote.class))).thenAnswer(a -> {
            CreditNote cn = a.getArgument(0);
            cn.setId(100L);
            return cn;
        });
        when(invoiceService.computeStatus(inv)).thenReturn("CREDITED");
        when(itemRepository.findByInvoiceId(10L)).thenReturn(List.of(item));
        when(productRepository.findById(9L)).thenReturn(Optional.of(prod));
        when(customerRepository.findById(2L)).thenReturn(Optional.of(cust));

        CreditNoteResponse res = creditNoteService.issueCreditNote(1L, req);

        assertEquals("CN-0001", res.getCreditNoteNumber());
        assertEquals(1000.0, inv.getCreditedAmount(), 0.01);
        assertEquals("CREDITED", inv.getStatus());
        assertEquals(13, prod.getStockQuantity());
        verify(stockMovementRepository, times(1)).save(any(StockMovement.class));
    }

    @Test
    void rejectsOverCreditAmount() {
        Invoice inv = new Invoice();
        inv.setId(10L);
        inv.setUserId(1L);
        inv.setGrandTotal(500.0);
        inv.setCreditedAmount(200.0);
        inv.setDraft(false);
        inv.setEstimate(false);

        CreditNoteRequest req = new CreditNoteRequest();
        req.setInvoiceId(10L);
        req.setAmount(400.0);
        req.setReason("Billing Correction");

        when(invoiceRepository.findById(10L)).thenReturn(Optional.of(inv));

        assertThrows(BadRequestException.class, () -> creditNoteService.issueCreditNote(1L, req));
    }
}
