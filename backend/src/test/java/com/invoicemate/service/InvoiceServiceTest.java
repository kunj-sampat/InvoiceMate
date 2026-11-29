package com.invoicemate.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.invoicemate.dto.InvoiceRequest;
import com.invoicemate.dto.InvoiceResponse;
import com.invoicemate.exception.BadRequestException;
import com.invoicemate.model.*;
import com.invoicemate.repository.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InvoiceServiceTest {

    @Mock private InvoiceRepository invoiceRepository;
    @Mock private InvoiceItemRepository itemRepository;
    @Mock private CustomerRepository customerRepository;
    @Mock private UserRepository userRepository;
    @Mock private InvoiceActivityRepository activityRepository;
    @Mock private ProductRepository productRepository;
    @Mock private StockMovementRepository stockMovementRepository;

    @InjectMocks
    private InvoiceService invoiceService;

    @Test
    void jacksonDeserializesIsEstimateAndIsDraftFlags() throws Exception {
        String json = "{\"customerId\":1,\"isEstimate\":true,\"isDraft\":true,\"items\":[]}";
        ObjectMapper mapper = new ObjectMapper();
        InvoiceRequest req = mapper.readValue(json, InvoiceRequest.class);
        assertTrue(req.isEstimate());
        assertTrue(req.isDraft());
    }

    @Test
    void convertEstimateToInvoiceCreatesInvoiceWithoutDeductingStock() {
        Invoice est = new Invoice();
        est.setId(50L);
        est.setUserId(1L);
        est.setCustomerId(2L);
        est.setInvoiceNumber("EST-001");
        est.setEstimate(true);
        est.setGrandTotal(2360.0);
        est.setSubtotal(2000.0);
        est.setGstPercent(18.0);
        est.setGstAmount(360.0);
        est.setStatus("SENT");

        InvoiceItem item = new InvoiceItem();
        item.setInvoiceId(50L);
        item.setProductId(9L);
        item.setName("Water Bottle");
        item.setQuantity(5);
        item.setPrice(400.0);
        item.setTotal(2000.0);

        User user = new User();
        user.setId(1L);
        user.setInvoicePrefix("INV");
        user.setNextInvoiceNumber(10);
        user.setDefaultPaymentTermsDays(15);

        Customer cust = new Customer();
        cust.setId(2L);
        cust.setName("Kunj");

        when(invoiceRepository.findById(50L)).thenReturn(Optional.of(est));
        when(itemRepository.findByInvoiceId(50L)).thenReturn(List.of(item));
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        when(customerRepository.findById(2L)).thenReturn(Optional.of(cust));
        final Invoice[] createdHolder = new Invoice[1];
        when(invoiceRepository.save(any(Invoice.class))).thenAnswer(inv -> {
            Invoice saved = inv.getArgument(0);
            if (saved.getId() == null) {
                saved.setId(51L);
                createdHolder[0] = saved;
            }
            return saved;
        });
        when(invoiceRepository.findById(51L)).thenAnswer(inv -> Optional.of(createdHolder[0]));

        InvoiceResponse res = invoiceService.convertEstimateToInvoice(1L, 50L);

        assertNotNull(res);
        assertFalse(res.isEstimate());
        assertEquals("INV0010", res.getInvoiceNumber());
        assertEquals(50L, res.getConvertedFromEstimateId());
        assertEquals("CONVERTED", est.getStatus());
        assertEquals(51L, est.getConvertedInvoiceId());
        verifyNoInteractions(productRepository, stockMovementRepository);
    }

    @Test
    void createInvoiceDoesNotDeductOrMutateStock() {
        User user = new User();
        user.setId(1L);
        user.setInvoicePrefix("INV");
        user.setNextInvoiceNumber(11);
        user.setDefaultPaymentTermsDays(15);

        Customer cust = new Customer();
        cust.setId(2L);
        cust.setName("Acme");

        com.invoicemate.dto.InvoiceItemRequest itemReq = new com.invoicemate.dto.InvoiceItemRequest();
        itemReq.setProductId(9L);
        itemReq.setName("Office Chair");
        itemReq.setQuantity(4);
        itemReq.setPrice(5000.0);

        InvoiceRequest req = new InvoiceRequest();
        req.setCustomerId(2L);
        req.setItems(List.of(itemReq));

        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        when(customerRepository.findById(2L)).thenReturn(Optional.of(cust));
        final Invoice[] savedHolder = new Invoice[1];
        when(invoiceRepository.save(any(Invoice.class))).thenAnswer(inv -> {
            Invoice saved = inv.getArgument(0);
            if (saved.getId() == null) saved.setId(70L);
            savedHolder[0] = saved;
            return saved;
        });
        when(invoiceRepository.findById(70L)).thenAnswer(inv -> Optional.of(savedHolder[0]));

        InvoiceResponse res = invoiceService.createInvoice(1L, req);

        assertNotNull(res);
        assertEquals("INV0011", res.getInvoiceNumber());
        verifyNoInteractions(productRepository, stockMovementRepository);
    }

    @Test
    void convertEstimateRejectsAlreadyConverted() {
        Invoice est = new Invoice();
        est.setId(50L);
        est.setUserId(1L);
        est.setEstimate(true);
        est.setConvertedInvoiceId(51L);
        when(invoiceRepository.findById(50L)).thenReturn(Optional.of(est));

        assertThrows(BadRequestException.class, () -> invoiceService.convertEstimateToInvoice(1L, 50L));
    }
}
