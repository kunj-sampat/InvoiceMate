package com.invoicemate.controller;

import com.invoicemate.config.JwtUtil;
import com.invoicemate.model.Customer;
import com.invoicemate.model.User;
import com.invoicemate.repository.CustomerRepository;
import com.invoicemate.repository.UserRepository;
import com.invoicemate.service.ForexService;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:fx_integration_db;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "mail.enabled=false"
})
class MultiCurrencyWebMvcTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtUtil jwtUtil;
    @Autowired private UserRepository userRepository;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private ForexService forexService;

    @Test
    void fullMultiCurrencyFlowAcrossForexInvoiceConvertPdfPublicDashboardGstAgingAndCsv() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String query = exchange.getRequestURI().getRawQuery();
            String curr = (query != null && query.contains("EUR")) ? "EUR" : "USD";
            double rate = "EUR".equals(curr) ? 98.50 : 92.98;
            String body = "{\"amount\":1.0,\"base\":\"" + curr + "\",\"date\":\"2026-12-04\",\"rates\":{\"INR\":" + rate + "}}";
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();

        try {
            ReflectionTestUtils.setField(forexService, "apiBaseUrl", "http://127.0.0.1:" + server.getAddress().getPort());
            ReflectionTestUtils.setField(forexService, "fallbackBaseUrl", "");

            User user = new User();
            user.setFullName("Export Owner");
            user.setEmail("fxowner@invoicemate.test");
            user.setBusinessName("Export Labs Pvt Ltd");
            user.setUpiId("exportlabs@okaxis");
            user.setPassword(passwordEncoder.encode("StrongPass123!"));
            user = userRepository.save(user);

            Customer customer = new Customer();
            customer.setUserId(user.getId());
            customer.setName("Berlin Tech GmbH");
            customer.setEmail("ap@berlintech.de");
            customer = customerRepository.save(customer);

            String jwt = jwtUtil.generateToken(user.getEmail(), user.getId(), false);

            // 1. Unauthenticated /api/forex/rate must be blocked
            mockMvc.perform(get("/api/forex/rate?from=USD"))
                    .andExpect(status().is4xxClientError());

            // 2. Supported currencies & live FX quote
            mockMvc.perform(get("/api/forex/currencies")
                            .header("Authorization", "Bearer " + jwt))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("\"USD\"")))
                    .andExpect(content().string(containsString("\"EUR\"")));

            mockMvc.perform(get("/api/forex/rate?from=USD")
                            .header("Authorization", "Bearer " + jwt))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.currency").value("USD"))
                    .andExpect(jsonPath("$.rate").value(92.98));

            // 3. Invalid currency rejected cleanly
            String invalidBody = """
                    {"customerId":%d,"invoiceDate":"2026-12-04","dueDate":"2026-12-19","currency":"XYZ","isDraft":false,"items":[{"name":"Consulting","quantity":1,"price":100}]}
                    """.formatted(customer.getId());
            mockMvc.perform(post("/api/invoices")
                            .header("Authorization", "Bearer " + jwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(invalidBody))
                    .andExpect(status().isBadRequest());

            // 4. Create EUR estimate without explicit rate -> auto-locks 98.50 from ForexService
            String estBody = """
                    {"customerId":%d,"invoiceDate":"2026-12-04","dueDate":"2026-12-19","currency":"EUR","gstPercent":0,"isEstimate":true,"isDraft":false,"items":[{"name":"UI Architecture","quantity":1,"price":1000}]}
                    """.formatted(customer.getId());
            MvcResult estRes = mockMvc.perform(post("/api/invoices")
                            .header("Authorization", "Bearer " + jwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(estBody))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.currency").value("EUR"))
                    .andExpect(jsonPath("$.exchangeRate").value(98.5))
                    .andExpect(jsonPath("$.inrGrandTotal").value(98500.0))
                    .andReturn();

            long estId = new com.fasterxml.jackson.databind.ObjectMapper()
                    .readTree(estRes.getResponse().getContentAsString()).get("id").asLong();

            // 5. Convert EUR estimate to invoice -> FX lock persists
            MvcResult convRes = mockMvc.perform(post("/api/invoices/" + estId + "/convert")
                            .header("Authorization", "Bearer " + jwt))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.currency").value("EUR"))
                    .andExpect(jsonPath("$.exchangeRate").value(98.5))
                    .andExpect(jsonPath("$.inrGrandTotal").value(98500.0))
                    .andReturn();

            var convJson = new com.fasterxml.jackson.databind.ObjectMapper()
                    .readTree(convRes.getResponse().getContentAsString());
            long invId = convJson.get("id").asLong();
            String shareToken = convJson.get("shareToken").asText();

            // 6. Also create INR invoice ($1,500 INR) -> dashboard INR sum = 98500 + 1500 = 100000
            String inrBody = """
                    {"customerId":%d,"invoiceDate":"2026-12-04","dueDate":"2026-12-19","currency":"INR","gstPercent":0,"isEstimate":false,"isDraft":false,"items":[{"name":"Local Support","quantity":1,"price":1500}]}
                    """.formatted(customer.getId());
            mockMvc.perform(post("/api/invoices")
                            .header("Authorization", "Bearer " + jwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(inrBody))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.currency").value("INR"))
                    .andExpect(jsonPath("$.exchangeRate").value(1.0));

            // 7. Public portal JSON exposes locked currency & FX details
            mockMvc.perform(get("/api/public/invoices/" + shareToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.currency").value("EUR"))
                    .andExpect(jsonPath("$.exchangeRate").value(98.5))
                    .andExpect(jsonPath("$.inrGrandTotal").value(98500.0));

            // 8. Download EUR invoice PDF and verify rendered currency + INR conversion
            MvcResult pdfRes = mockMvc.perform(get("/api/invoices/" + invId + "/pdf")
                            .header("Authorization", "Bearer " + jwt))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Content-Type", containsString("application/pdf")))
                    .andReturn();
            byte[] pdfBytes = pdfRes.getResponse().getContentAsByteArray();
            assertTrue(pdfBytes.length > 2000);
            try (PdfReader reader = new PdfReader(pdfBytes)) {
                String txt = new PdfTextExtractor(reader).getTextFromPage(1);
                assertTrue(txt.contains("EUR"));
                assertTrue(txt.contains("98.50"));
                assertTrue(txt.contains("98,500.00"));
            }

            // 9. Dashboard summary, AR Aging, and Bulk CSV convert mixed INR + EUR cleanly
            mockMvc.perform(get("/api/dashboard/summary")
                            .header("Authorization", "Bearer " + jwt))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalRevenue").value(100000.0));

            mockMvc.perform(get("/api/reports/aging")
                            .header("Authorization", "Bearer " + jwt))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.current").value(100000.0));

            mockMvc.perform(post("/api/invoices/bulk/csv")
                            .header("Authorization", "Bearer " + jwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"ids\":[" + invId + "]}"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("EUR")))
                    .andExpect(content().string(containsString("98.5")));

            mockMvc.perform(get("/api/export/invoices/csv")
                            .header("Authorization", "Bearer " + jwt))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("EUR")))
                    .andExpect(content().string(containsString("98500.00")));
        } finally {
            server.stop(0);
        }
    }
}
