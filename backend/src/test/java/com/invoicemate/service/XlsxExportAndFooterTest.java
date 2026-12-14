package com.invoicemate.service;

import com.invoicemate.config.JwtUtil;
import com.invoicemate.model.*;
import com.invoicemate.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:xlsx_export_test_db;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "mail.enabled=false"
})
class XlsxExportAndFooterTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private InvoiceRepository invoiceRepository;
    @Autowired private ExpenseRepository expenseRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtUtil jwtUtil;

    private Map<String, String> unzipEntries(byte[] xlsxBytes) throws Exception {
        Map<String, String> entries = new HashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(xlsxBytes))) {
            ZipEntry e;
            while ((e = zis.getNextEntry()) != null) {
                entries.put(e.getName(), new String(zis.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return entries;
    }

    private void assertBrandedGreenWhiteWorkbook(byte[] bytes, String expectedMarker) throws Exception {
        assertTrue(bytes != null && bytes.length > 500, "XLSX workbook should not be empty");
        assertEquals('P', (char) bytes[0]);
        assertEquals('K', (char) bytes[1]);

        Map<String, String> zip = unzipEntries(bytes);
        assertTrue(zip.containsKey("[Content_Types].xml"));
        assertTrue(zip.containsKey("xl/styles.xml"));
        assertTrue(zip.containsKey("xl/worksheets/sheet1.xml"));

        String styles = zip.get("xl/styles.xml");
        assertTrue(styles.contains("FF205646"), "Should use InvoiceMate forest green banner fill");
        assertTrue(styles.contains("FF059669"), "Should use InvoiceMate emerald header fill");
        assertTrue(styles.contains("FFF0FDF4"), "Should alternate rows with mint-white tint");
        assertTrue(styles.contains("FFFFFFFF"), "Should use pure white rows");

        String sheet = zip.get("xl/worksheets/sheet1.xml");
        assertTrue(sheet.contains("Powered by "), "Workbook footer should contain 'Powered by '");
        assertTrue(sheet.contains("color rgb=\"FF059669\""), "Workbook footer should render InvoiceMate in green font");
        assertTrue(sheet.contains("InvoiceMate"), "Workbook footer should contain InvoiceMate");
        assertTrue(sheet.contains(expectedMarker), "Workbook missing expected domain content: " + expectedMarker);
    }

    @Test
    void exportsAllDomainSheetsWithGreenWhiteThemeAndBrandedFooter() throws Exception {
        User owner = new User();
        owner.setFullName("Kunj Merchant");
        owner.setBusinessName("GreenLeaf Tech");
        owner.setEmail("xlsx-" + UUID.randomUUID() + "@biz.in");
        owner.setPassword(passwordEncoder.encode("StrongPass9"));
        owner = userRepository.save(owner);
        String token = jwtUtil.generateToken(owner.getEmail(), owner.getId(), "USER", false);

        Customer cust = new Customer();
        cust.setUserId(owner.getId());
        cust.setName("Horizon Solutions");
        cust.setEmail("accounts@horizon.in");
        cust.setGstin("27AABCH1234F1Z2");
        cust = customerRepository.save(cust);

        Product prod = new Product();
        prod.setUserId(owner.getId());
        prod.setName("Smart Thermostat");
        prod.setSku("THM-01");
        prod.setCategory("PRODUCT");
        prod.setPrice(2500.0);
        prod.setCostPrice(1600.0);
        prod.setStockQuantity(3);
        prod.setLowStockThreshold(10);
        prod.setTrackInventory(true);
        productRepository.save(prod);

        Invoice inv = new Invoice();
        inv.setUserId(owner.getId());
        inv.setCustomerId(cust.getId());
        inv.setInvoiceNumber("INV-9001");
        inv.setInvoiceDate(LocalDate.of(2026, 5, 10));
        inv.setDueDate(LocalDate.of(2026, 5, 25));
        inv.setSubtotal(10000.0);
        inv.setGstPercent(18.0);
        inv.setGstAmount(1800.0);
        inv.setGrandTotal(11800.0);
        inv.setInrGrandTotal(11800.0);
        inv.setAmountPaid(11800.0);
        inv.setStatus("PAID");
        inv.setDraft(false);
        inv.setEstimate(false);
        inv = invoiceRepository.save(inv);

        Expense exp = new Expense(owner.getId(), "Cloud Hosting Plan", "Software", 3499.0,
                LocalDate.of(2026, 5, 12), "UPI", "Invoice #CLOUD-88");
        expenseRepository.save(exp);

        String xlsxMime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

        byte[] invXlsx = mockMvc.perform(get("/api/export/invoices/xlsx").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().contentType(xlsxMime))
                .andReturn().getResponse().getContentAsByteArray();
        assertBrandedGreenWhiteWorkbook(invXlsx, "INV-9001");
        assertTrue(unzipEntries(invXlsx).get("xl/worksheets/sheet1.xml").contains("Invoice #"),
                "Headers with # must survive intact without URI truncation");

        byte[] bulkXlsx = mockMvc.perform(post("/api/invoices/bulk/xlsx")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\":[" + inv.getId() + "]}"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(xlsxMime))
                .andReturn().getResponse().getContentAsByteArray();
        assertBrandedGreenWhiteWorkbook(bulkXlsx, "INV-9001");

        byte[] expXlsx = mockMvc.perform(get("/api/export/expenses/xlsx").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().contentType(xlsxMime))
                .andReturn().getResponse().getContentAsByteArray();
        assertBrandedGreenWhiteWorkbook(expXlsx, "Cloud Hosting Plan");

        mockMvc.perform(get("/api/export/expenses/pdf").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF));

        byte[] custXlsx = mockMvc.perform(get("/api/export/customers/xlsx").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().contentType(xlsxMime))
                .andReturn().getResponse().getContentAsByteArray();
        assertBrandedGreenWhiteWorkbook(custXlsx, "Horizon Solutions");

        byte[] prodXlsx = mockMvc.perform(get("/api/export/products/xlsx").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().contentType(xlsxMime))
                .andReturn().getResponse().getContentAsByteArray();
        assertBrandedGreenWhiteWorkbook(prodXlsx, "Smart Thermostat");

        byte[] stockXlsx = mockMvc.perform(get("/api/export/stocks/xlsx").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().contentType(xlsxMime))
                .andReturn().getResponse().getContentAsByteArray();
        assertBrandedGreenWhiteWorkbook(stockXlsx, "LOW_STOCK");

        byte[] gstXlsx = mockMvc.perform(get("/api/export/gst/xlsx?periodType=QUARTER&year=2026&quarter=Q1")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().contentType(xlsxMime))
                .andReturn().getResponse().getContentAsByteArray();
        assertBrandedGreenWhiteWorkbook(gstXlsx, "27AABCH1234F1Z2");
    }
}
