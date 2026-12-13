package com.invoicemate.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.invoicemate.dto.EmailDispatchRequest;
import com.invoicemate.dto.InvoiceResponse;
import com.invoicemate.exception.BadRequestException;
import com.invoicemate.model.User;
import com.sun.net.httpserver.HttpServer;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Base64;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EmailServiceTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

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
    void sendInvoiceEmailThrowsWhenSmtpAndRelayUnconfigured() {
        EmailService service = new EmailService(null);
        ReflectionTestUtils.setField(service, "mailEnabled", true);
        ReflectionTestUtils.setField(service, "mailUsername", "");
        ReflectionTestUtils.setField(service, "mailRelayUrl", "");

        InvoiceResponse inv = new InvoiceResponse();
        inv.setId(1L);
        EmailDispatchRequest req = new EmailDispatchRequest();
        req.setToEmail("a@b.com");

        assertThrows(BadRequestException.class,
                () -> service.sendInvoiceEmail(inv, new User(), null, req));
    }

    @Test
    void sendOtpEmailFollows302RedirectViaHttpsRelayLikeGoogleAppsScript() throws Exception {
        AtomicReference<String> capturedBody = new AtomicReference<>();
        AtomicInteger echoCalls = new AtomicInteger();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();

        server.createContext("/exec", exchange -> {
            byte[] reqBytes = exchange.getRequestBody().readAllBytes();
            capturedBody.set(new String(reqBytes, StandardCharsets.UTF_8));
            exchange.getResponseHeaders().add("Location", "http://127.0.0.1:" + port + "/echo?token=ok");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.createContext("/echo", exchange -> {
            echoCalls.incrementAndGet();
            byte[] json = "{\"ok\":true,\"message\":\"sent\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, json.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(json);
            }
        });
        server.start();

        try {
            EmailService service = new EmailService(null);
            ReflectionTestUtils.setField(service, "mailEnabled", true);
            ReflectionTestUtils.setField(service, "mailRelayUrl", "http://127.0.0.1:" + port + "/exec");
            ReflectionTestUtils.setField(service, "mailRelaySecret", "top-secret-key");

            service.sendOtpEmail("founder@startup.in", "482910", "REGISTER");

            assertEquals(1, echoCalls.get());
            JsonNode sent = MAPPER.readTree(capturedBody.get());
            assertEquals("top-secret-key", sent.get("secret").asText());
            assertEquals("founder@startup.in", sent.get("to").asText());
            assertTrue(sent.get("subject").asText().contains("482910"));
            assertTrue(sent.get("htmlBody").asText().contains("482910"));
            assertEquals("InvoiceMate Security", sent.get("fromName").asText());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void sendInvoiceEmailWithPdfSendsBase64AttachmentViaRelayWithoutSmtp() throws Exception {
        AtomicReference<String> capturedBody = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();

        server.createContext("/exec", exchange -> {
            capturedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] json = "{\"status\":\"success\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, json.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(json);
            }
        });
        server.start();

        try {
            EmailService service = new EmailService(null);
            ReflectionTestUtils.setField(service, "mailEnabled", true);
            ReflectionTestUtils.setField(service, "mailRelayUrl", "http://127.0.0.1:" + port + "/exec");

            InvoiceResponse inv = new InvoiceResponse();
            inv.setId(99L);
            inv.setInvoiceNumber("INV-099");
            inv.setCustomerName("Beta Studio");
            inv.setGrandTotal(11800.0);
            inv.setShareToken("tok_99");

            User user = new User();
            user.setBusinessName("Pixel Co");
            user.setBusinessEmail("accounts@pixelco.in");

            EmailDispatchRequest req = new EmailDispatchRequest();
            req.setToEmail("pay@betastudio.in");
            req.setAttachPdf(true);
            req.setPublicBaseUrl("https://invoicemate.onrender.com");

            byte[] pdf = "%PDF-1.4 invoice-content".getBytes(StandardCharsets.UTF_8);
            service.sendInvoiceEmail(inv, user, pdf, req);

            JsonNode payload = MAPPER.readTree(capturedBody.get());
            assertEquals("pay@betastudio.in", payload.get("to").asText());
            assertEquals("Pixel Co", payload.get("fromName").asText());
            assertEquals("accounts@pixelco.in", payload.get("replyTo").asText());
            assertEquals("Invoice_INV-099.pdf", payload.get("attachmentName").asText());
            assertEquals("application/pdf", payload.get("attachmentMimeType").asText());
            assertArrayEquals(pdf, Base64.getDecoder().decode(payload.get("attachmentBase64").asText()));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void sendOtpEmailRejectsHtmlLoginPageReturnedByMisconfiguredAppsScript() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();

        server.createContext("/exec", exchange -> {
            byte[] html = "<!DOCTYPE html><html><body>Sign in - Google Accounts</body></html>".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/html");
            exchange.sendResponseHeaders(200, html.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(html);
            }
        });
        server.start();

        try {
            EmailService service = new EmailService(null);
            ReflectionTestUtils.setField(service, "mailEnabled", true);
            ReflectionTestUtils.setField(service, "mailRelayUrl", "http://127.0.0.1:" + port + "/exec");

            BadRequestException ex = assertThrows(BadRequestException.class,
                    () -> service.sendOtpEmail("user@test.in", "123456", "LOGIN"));
            assertTrue(ex.getMessage().contains("Anyone"));
        } finally {
            server.stop(0);
        }
    }
}
