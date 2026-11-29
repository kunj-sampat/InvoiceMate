package com.invoicemate.service;

import com.invoicemate.dto.EmailDispatchRequest;
import com.invoicemate.dto.InvoiceResponse;
import com.invoicemate.exception.BadRequestException;
import com.invoicemate.model.User;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EmailServiceTest {

    @Test
    void sendInvoiceEmailDispatchesMimeMessageWithAttachment() throws Exception {
        JavaMailSender sender = mock(JavaMailSender.class);
        MimeMessage mime = new MimeMessage(Session.getInstance(new Properties()));
        when(sender.createMimeMessage()).thenReturn(mime);

        EmailService service = new EmailService(sender);
        ReflectionTestUtils.setField(service, "mailEnabled", true);
        ReflectionTestUtils.setField(service, "mailUsername", "billing@example.com");
        ReflectionTestUtils.setField(service, "mailFrom", "billing@example.com");

        InvoiceResponse inv = new InvoiceResponse();
        inv.setId(42L);
        inv.setInvoiceNumber("INV-042");
        inv.setCustomerName("Acme Client");
        inv.setInvoiceDate(LocalDate.now());
        inv.setDueDate(LocalDate.now().plusDays(7));
        inv.setGrandTotal(5900.0);
        inv.setShareToken("tok_42");

        User user = new User();
        user.setBusinessName("KD Caterers");
        user.setBusinessEmail("owner@kdcaterers.in");

        EmailDispatchRequest req = new EmailDispatchRequest();
        req.setToEmail("client@acme.in");
        req.setMode("REMINDER_OVERDUE");
        req.setAttachPdf(true);
        req.setPublicBaseUrl("http://localhost:8080");

        service.sendInvoiceEmail(inv, user, "%PDF-1.4 dummy".getBytes(), req);

        verify(sender, times(1)).send(any(MimeMessage.class));
        assertTrue(mime.getSubject().contains("Overdue Notice"));
        assertTrue(mime.getSubject().contains("INV-042"));
        assertNotNull(mime.getReplyTo());
        assertEquals("owner@kdcaterers.in", mime.getReplyTo()[0].toString());
    }

    @Test
    void sendInvoiceEmailThrowsWhenSmtpUnconfigured() {
        EmailService service = new EmailService(null);
        ReflectionTestUtils.setField(service, "mailEnabled", true);
        ReflectionTestUtils.setField(service, "mailUsername", "");

        InvoiceResponse inv = new InvoiceResponse();
        inv.setId(1L);
        EmailDispatchRequest req = new EmailDispatchRequest();
        req.setToEmail("a@b.com");

        assertThrows(BadRequestException.class,
                () -> service.sendInvoiceEmail(inv, new User(), null, req));
    }
}
