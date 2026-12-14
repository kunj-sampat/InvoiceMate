package com.invoicemate.service;

import com.invoicemate.config.JwtUtil;
import com.invoicemate.dto.InvoiceResponse;
import com.invoicemate.model.Expense;
import com.invoicemate.model.InvoiceItem;
import com.invoicemate.model.User;
import com.invoicemate.repository.UserRepository;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:pdf_sig_test_db;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "mail.enabled=false"
})
class PdfAndSignatureTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PdfService pdfService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtUtil jwtUtil;

    private static byte[] createSamplePng(Color color, int w, int h) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, w, h);
        g.setColor(Color.DARK_GRAY);
        g.drawRect(2, 2, w - 5, h - 5);
        g.dispose();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        return baos.toByteArray();
    }

    @Test
    void persistsAndServesUploadedSignatureAndDeletesCleanly() throws Exception {
        User owner = new User();
        owner.setFullName("Signature Tester");
        owner.setBusinessName("NexaCloud Solutions Pvt Ltd");
        owner.setEmail("sig-" + UUID.randomUUID() + "@biz.in");
        owner.setPassword(passwordEncoder.encode("StrongPass9"));
        owner = userRepository.save(owner);
        String token = jwtUtil.generateToken(owner.getEmail(), owner.getId(), "USER", false);

        byte[] pngBytes = createSamplePng(new Color(32, 86, 70), 140, 48);
        MockMultipartFile sigFile = new MockMultipartFile("file", "signature.png", "image/png", pngBytes);

        String sigWebPath = mockMvc.perform(multipart("/api/settings/signature")
                        .file(sigFile)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertTrue(sigWebPath.matches("^/uploads/signatures/[0-9a-f-]{36}\\.png$"));
        String filename = sigWebPath.substring("/uploads/signatures/".length());
        Path diskSig = Paths.get("uploads", "signatures", filename).toAbsolutePath().normalize();

        try {
            // Simulate ephemeral container redeploy wiping local uploads directory
            Files.deleteIfExists(diskSig);
            assertFalse(Files.exists(diskSig));

            mockMvc.perform(get(sigWebPath))
                    .andExpect(status().isOk())
                    .andExpect(content().contentType(MediaType.IMAGE_PNG))
                    .andExpect(content().bytes(pngBytes));

            mockMvc.perform(get("/api/settings")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.signaturePath").value(sigWebPath));

            mockMvc.perform(get("/uploads/signatures/evil.html"))
                    .andExpect(status().isNotFound());

            mockMvc.perform(delete("/api/settings/signature")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk());

            mockMvc.perform(get("/api/settings")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.signaturePath").doesNotExist());
        } finally {
            Files.deleteIfExists(diskSig);
        }
    }

    @Test
    void generatesStyledPdfsForAllFourTemplatesAndHandlesEstimateVsInvoice() throws Exception {
        byte[] logoPng = createSamplePng(new Color(37, 99, 235), 120, 48);
        byte[] sigPng = createSamplePng(Color.WHITE, 160, 50);

        User user = new User();
        user.setId(99L);
        user.setBusinessName("NexaCloud Solutions Pvt Ltd");
        user.setBusinessEmail("billing@nexacloud.in");
        user.setBusinessPhone("+91 98201 44510");
        user.setBusinessAddress("Suite 402, BKC, Mumbai");
        user.setUpiId("nexacloud@okhdfcbank");
        user.setLogoPath("/uploads/logos/test.png");
        user.setLogoDataBase64(Base64.getEncoder().encodeToString(logoPng));
        user.setSignaturePath("/uploads/signatures/test.png");
        user.setSignatureDataBase64(Base64.getEncoder().encodeToString(sigPng));

        InvoiceItem item = new InvoiceItem();
        item.setName("Annual Cloud Retainer");
        item.setHsnSacCode("998314");
        item.setQuantity(1);
        item.setPrice(47500.0);
        item.setTotal(47500.0);

        for (String tpl : List.of("modern", "business", "minimal", "classic")) {
            InvoiceResponse inv = new InvoiceResponse();
            inv.setInvoiceNumber("INV-2026-01");
            inv.setTemplate(tpl);
            inv.setEstimate(false);
            inv.setInvoiceDate(LocalDate.of(2026, 12, 4));
            inv.setDueDate(LocalDate.of(2026, 12, 19));
            inv.setCustomerName("Vanguard Tech Pvt Ltd");
            inv.setCustomerEmail("ap@vanguard.in");
            inv.setSubtotal(47500.0);
            inv.setGstPercent(18.0);
            inv.setGstAmount(8550.0);
            inv.setGrandTotal(56050.0);
            inv.setItems(List.of(item));

            byte[] invPdf = pdfService.generatePdf(inv, user);
            assertTrue(invPdf.length > 1500, "PDF should be substantial for " + tpl);
            assertEquals("%PDF-", new String(invPdf, 0, 5));

            try (PdfReader reader = new PdfReader(invPdf)) {
                String text = new PdfTextExtractor(reader).getTextFromPage(1);
                assertTrue(text.contains("For NexaCloud Solutions Pvt Ltd"), "Signature company line missing for " + tpl);
                assertTrue(text.contains("Scan & Pay via UPI"), "UPI widget missing on Invoice PDF for " + tpl);
                assertTrue(text.contains("nexacloud@okhdfcbank"), "UPI ID missing on Invoice PDF for " + tpl);
                assertTrue(text.contains("Annual Cloud Retainer"), "Line item missing for " + tpl);
                assertTrue(text.contains("Powered by InvoiceMate"), "Branded footer missing on Invoice PDF for " + tpl);
            }
        }

        // Estimates must exclude UPI Scan & Pay block and include ESTIMATE + Signature box label + branded footer
        InvoiceResponse est = new InvoiceResponse();
        est.setInvoiceNumber("EST-009");
        est.setTemplate("business");
        est.setEstimate(true);
        est.setInvoiceDate(LocalDate.of(2026, 12, 4));
        est.setDueDate(LocalDate.of(2027, 1, 3));
        est.setCustomerName("Vanguard Tech Pvt Ltd");
        est.setSubtotal(47500.0);
        est.setGstPercent(18.0);
        est.setGstAmount(8550.0);
        est.setGrandTotal(56050.0);
        est.setItems(List.of(item));

        byte[] estPdf = pdfService.generatePdf(est, user);
        try (PdfReader reader = new PdfReader(estPdf)) {
            String text = new PdfTextExtractor(reader).getTextFromPage(1);
            assertTrue(text.contains("ESTIMATE"));
            assertTrue(text.contains("Estimated Total:"));
            assertTrue(text.contains("For NexaCloud Solutions Pvt Ltd"));
            assertTrue(text.contains("Powered by InvoiceMate"), "Branded footer missing on Estimate PDF");
            assertFalse(text.contains("Scan & Pay via UPI"), "Estimate PDF must NOT render UPI Scan & Pay");
            assertFalse(text.contains("nexacloud@okhdfcbank"), "Estimate PDF must NOT contain UPI VPA");
        }

        // Expenses PDF statement includes branded footer
        Expense exp = new Expense(99L, "AWS Mumbai Hosting", "Software", 4250.0,
                LocalDate.of(2026, 12, 5), "UPI", "Monthly cloud bill");
        byte[] expPdf = pdfService.generateExpensesPdf(user, List.of(exp), "Category: All Categories");
        assertTrue(expPdf.length > 1000);
        try (PdfReader reader = new PdfReader(expPdf)) {
            String text = new PdfTextExtractor(reader).getTextFromPage(1);
            assertTrue(text.contains("EXPENSE STATEMENT"));
            assertTrue(text.contains("AWS Mumbai Hosting"));
            assertTrue(text.contains("Powered by InvoiceMate"));
        }
    }
}
