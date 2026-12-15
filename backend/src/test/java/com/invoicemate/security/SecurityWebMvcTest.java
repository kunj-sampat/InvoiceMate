package com.invoicemate.security;

import com.invoicemate.config.JwtUtil;
import com.invoicemate.model.Customer;
import com.invoicemate.model.Invoice;
import com.invoicemate.model.InvoiceItem;
import com.invoicemate.model.RecurringInvoice;
import com.invoicemate.model.User;
import com.invoicemate.repository.CustomerRepository;
import com.invoicemate.repository.InvoiceItemRepository;
import com.invoicemate.repository.InvoiceRepository;
import com.invoicemate.repository.RecurringInvoiceRepository;
import com.invoicemate.repository.UserRepository;
import com.invoicemate.service.RecurringInvoiceService;
import com.invoicemate.service.UserService;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:security_test_db;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "mail.enabled=false"
})
class SecurityWebMvcTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private InvoiceRepository invoiceRepository;

    @Autowired
    private InvoiceItemRepository itemRepository;

    @Autowired
    private RecurringInvoiceRepository recurringRepository;

    @Autowired
    private RecurringInvoiceService recurringService;

    @Autowired
    private UserService userService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    @Test
    void blocksSensitiveFilesAndEnforcesCspAndSecurityHeaders() throws Exception {
        // Unauthenticated sensitive-file requests are rejected at security edge (401)
        mockMvc.perform(get("/.env")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/.git/HEAD")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/database/schema.sql")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/hosts.txt")).andExpect(status().isUnauthorized());

        // Even authenticated users are denied access (403)
        String userToken = jwtUtil.generateToken("user@biz.in", 1L, "USER", false);
        mockMvc.perform(get("/.env").header("Authorization", "Bearer " + userToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/.git/HEAD").header("Authorization", "Bearer " + userToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/database/schema.sql").header("Authorization", "Bearer " + userToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/hosts.txt").header("Authorization", "Bearer " + userToken)).andExpect(status().isForbidden());

        mockMvc.perform(get("/api/public/health"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "SAMEORIGIN"))
                .andExpect(header().string("Content-Security-Policy", containsString("object-src 'none'")))
                .andExpect(header().string("Content-Security-Policy", containsString("frame-ancestors 'self'")))
                .andExpect(header().string("Content-Security-Policy", containsString("https://www.googletagmanager.com")))
                .andExpect(header().string("Content-Security-Policy", containsString("https://*.google-analytics.com")));

        mockMvc.perform(get("/api/public/auth-config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.googleClientId").value("653234335349-srkh41nougs8vanoer5iuvfg1fqsoa1a.apps.googleusercontent.com"));

        mockMvc.perform(get("/api/public/analytics-config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.measurementId").value("G-Z37X9CDN3R"));
    }

    @Test
    void protectsAdminRoutesWithServerSideRbacAndRejectsUnsafeLogoPaths() throws Exception {
        // Unauthenticated -> 401
        mockMvc.perform(get("/api/admin/users")).andExpect(status().isUnauthorized());

        // Normal USER JWT -> 403 Forbidden
        String userToken = jwtUtil.generateToken("user@biz.in", 1L, "USER", false);
        mockMvc.perform(get("/api/admin/users").header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/dashboard").header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden());

        // Public invoice sequential ID lookup rejected cleanly -> 404
        mockMvc.perform(get("/api/public/invoices/1")).andExpect(status().isNotFound());

        // Unsafe / traversal logo extension rejected -> 404
        mockMvc.perform(get("/uploads/logos/evil.html")).andExpect(status().isNotFound());
        mockMvc.perform(get("/uploads/logos/logo.svg")).andExpect(status().isNotFound());
    }

    @Test
    void migratesPopulatedLegacyUsersTableWithoutRoleColumn() throws Exception {
        String dbName = "legacy_upgrade_" + UUID.randomUUID().toString().replace("-", "");
        String jdbcUrl = "jdbc:h2:mem:" + dbName + ";DB_CLOSE_DELAY=-1";

        Configuration createCfg = new Configuration()
                .setProperty("hibernate.connection.driver_class", "org.h2.Driver")
                .setProperty("hibernate.connection.url", jdbcUrl)
                .setProperty("hibernate.connection.username", "sa")
                .setProperty("hibernate.connection.password", "")
                .setProperty("hibernate.dialect", "org.hibernate.dialect.H2Dialect")
                .setProperty("hibernate.physical_naming_strategy",
                        "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy")
                .setProperty("hibernate.hbm2ddl.auto", "create")
                .addAnnotatedClass(User.class);
        try (SessionFactory ignored = createCfg.buildSessionFactory()) {}

        try (Connection conn = DriverManager.getConnection(jdbcUrl, "sa", "");
             Statement st = conn.createStatement()) {
            st.execute("ALTER TABLE users DROP COLUMN role");
            st.execute("INSERT INTO users (full_name, email, password, next_invoice_number, next_estimate_number, default_gst, default_payment_terms_days) " +
                    "VALUES ('Legacy Owner', 'legacy@biz.in', 'hashed', 1, 1, 18.0, 30)");

            Configuration updateCfg = new Configuration()
                    .setProperty("hibernate.connection.driver_class", "org.h2.Driver")
                    .setProperty("hibernate.connection.url", jdbcUrl)
                    .setProperty("hibernate.connection.username", "sa")
                    .setProperty("hibernate.connection.password", "")
                    .setProperty("hibernate.dialect", "org.hibernate.dialect.H2Dialect")
                    .setProperty("hibernate.physical_naming_strategy",
                            "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy")
                    .setProperty("hibernate.hbm2ddl.auto", "update")
                    .addAnnotatedClass(User.class);

            try (SessionFactory sf = updateCfg.buildSessionFactory();
                 Session session = sf.openSession()) {
                List<User> migratedUsers = session.createQuery("FROM User WHERE email = 'legacy@biz.in'", User.class).list();
                assertEquals(1, migratedUsers.size());
                assertEquals("USER", migratedUsers.get(0).getRole());
            }

            try (var rs = st.executeQuery("SELECT role FROM users WHERE email = 'legacy@biz.in'")) {
                assertTrue(rs.next());
                assertNull(rs.getString(1));
            }
        }
    }

    @Test
    void loadsInvoiceDetailAndBackfillsLegacyNullRoleSafely() throws Exception {
        User owner = new User();
        owner.setFullName("Kunj Owner");
        owner.setEmail("owner-detail-" + UUID.randomUUID() + "@biz.in");
        owner.setBusinessName("Sampat Labs");
        owner.setPassword(passwordEncoder.encode("StrongPass9"));
        owner = userRepository.save(owner);

        // Simulate legacy existing DB row whose newly added role column starts as NULL
        jdbcTemplate.update("UPDATE users SET role = NULL WHERE id = ?", owner.getId());

        Customer cust = new Customer();
        cust.setUserId(owner.getId());
        cust.setName("Acme Pvt Ltd");
        cust.setEmail("billing@acme.in");
        cust = customerRepository.save(cust);

        Invoice inv = new Invoice();
        inv.setUserId(owner.getId());
        inv.setCustomerId(cust.getId());
        inv.setInvoiceNumber("INV-9001");
        inv.setInvoiceDate(LocalDate.now());
        inv.setDueDate(LocalDate.now().plusDays(15));
        inv.setSubtotal(1000.0);
        inv.setGstPercent(18.0);
        inv.setGstAmount(180.0);
        inv.setGrandTotal(1180.0);
        inv.setDraft(false);
        inv.setEstimate(false);
        inv.setStatus("PENDING");
        inv = invoiceRepository.save(inv);

        InvoiceItem item = new InvoiceItem();
        item.setInvoiceId(inv.getId());
        item.setName("Cloud Setup");
        item.setQuantity(1);
        item.setPrice(1000.0);
        item.setTotal(1000.0);
        itemRepository.save(item);

        String legacyToken = jwtUtil.generateToken(owner.getEmail(), owner.getId(), false);

        mockMvc.perform(get("/api/invoices/" + inv.getId())
                        .header("Authorization", "Bearer " + legacyToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.invoiceNumber").value("INV-9001"))
                .andExpect(jsonPath("$.businessName").value("Sampat Labs"))
                .andExpect(jsonPath("$.shareToken").isNotEmpty())
                .andExpect(jsonPath("$.items[0].name").value("Cloud Setup"));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + owner.getEmail() + "\",\"password\":\"StrongPass9\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty());

        userService.repairLegacyUserRoles();
        String roleInDb = jdbcTemplate.queryForObject("SELECT role FROM users WHERE id = ?", String.class, owner.getId());
        assertEquals("USER", roleInDb);
    }

    @Test
    void recordsPaymentSavesAppearanceAndAutoIssuesDueRecurringInvoices() throws Exception {
        User owner = new User();
        owner.setFullName("Theme Owner");
        owner.setEmail("theme-owner-" + UUID.randomUUID() + "@biz.in");
        owner.setPassword(passwordEncoder.encode("StrongPass9"));
        owner = userRepository.save(owner);

        Customer cust = new Customer();
        cust.setUserId(owner.getId());
        cust.setName("Beta Corp");
        cust.setEmail("ap@betacorp.in");
        cust = customerRepository.save(cust);

        Invoice inv = new Invoice();
        inv.setUserId(owner.getId());
        inv.setCustomerId(cust.getId());
        inv.setInvoiceNumber("INV-7001");
        inv.setInvoiceDate(LocalDate.now());
        inv.setDueDate(LocalDate.now().plusDays(10));
        inv.setSubtotal(500.0);
        inv.setGstPercent(0.0);
        inv.setGstAmount(0.0);
        inv.setGrandTotal(500.0);
        inv.setDraft(false);
        inv.setEstimate(false);
        inv.setStatus("PENDING");
        inv = invoiceRepository.save(inv);

        String token = jwtUtil.generateToken(owner.getEmail(), owner.getId(), "USER", false);

        // 1. POST /api/payments (matches fixed payments.js endpoint)
        mockMvc.perform(post("/api/payments")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"invoiceId\":" + inv.getId() + ",\"amount\":500.0,\"paymentDate\":\"" + LocalDate.now() + "\",\"paymentMethod\":\"UPI\",\"notes\":\"UTR123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").value(500.0));

        Invoice updatedInv = invoiceRepository.findById(inv.getId()).orElseThrow();
        assertEquals("PAID", updatedInv.getStatus());

        // 2. Save appearance branding + invoice heading + password change
        mockMvc.perform(put("/api/settings/appearance")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"theme\":\"light\",\"accentColor\":\"#205646\",\"invoiceHeading\":\"TAX INVOICE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.theme").value("light"))
                .andExpect(jsonPath("$.accentColor").value("#205646"))
                .andExpect(jsonPath("$.invoiceHeading").value("TAX INVOICE"));

        mockMvc.perform(get("/api/settings")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.theme").value("light"));

        mockMvc.perform(put("/api/settings/password")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"StrongPass9\",\"newPassword\":\"NewStrong99\",\"confirmPassword\":\"NewStrong99\"}"))
                .andExpect(status().isOk());

        // 3. Scheduled auto-generation of due ACTIVE recurring profile
        RecurringInvoice due = new RecurringInvoice();
        due.setUserId(owner.getId());
        due.setCustomerId(cust.getId());
        due.setProfileName("Monthly Retainer");
        due.setFrequency("MONTHLY");
        due.setStartDate(LocalDate.now().minusMonths(1));
        due.setNextIssueDate(LocalDate.now());
        due.setStatus("ACTIVE");
        due.setItemsJson("[{\"name\":\"Retainer\",\"quantity\":1,\"price\":2000}]");
        due = recurringRepository.save(due);

        RecurringInvoice paused = new RecurringInvoice();
        paused.setUserId(owner.getId());
        paused.setCustomerId(cust.getId());
        paused.setProfileName("Paused Plan");
        paused.setFrequency("MONTHLY");
        paused.setStartDate(LocalDate.now().minusMonths(1));
        paused.setNextIssueDate(LocalDate.now());
        paused.setStatus("PAUSED");
        paused.setItemsJson("[{\"name\":\"Paused\",\"quantity\":1,\"price\":1000}]");
        paused = recurringRepository.save(paused);

        long beforeCount = invoiceRepository.countByUserId(owner.getId());
        int issued = recurringService.processDueRecurringInvoices();
        assertTrue(issued >= 1);
        assertEquals(beforeCount + 1, invoiceRepository.countByUserId(owner.getId()));

        RecurringInvoice refreshedDue = recurringRepository.findById(due.getId()).orElseThrow();
        assertEquals(LocalDate.now(), refreshedDue.getLastIssuedDate());
        assertEquals(LocalDate.now().plusMonths(1), refreshedDue.getNextIssueDate());

        RecurringInvoice refreshedPaused = recurringRepository.findById(paused.getId()).orElseThrow();
        assertNull(refreshedPaused.getLastIssuedDate());
    }

    @Test
    void persistsUploadedLogoAcrossDiskResetAndRemovesUpgradeEndpoint() throws Exception {
        boolean hasUpgradeEndpoint = handlerMapping.getHandlerMethods().keySet().stream()
                .anyMatch(info -> info.getPatternValues().contains("/api/settings/upgrade"));
        assertFalse(hasUpgradeEndpoint, "/api/settings/upgrade endpoint should be removed");

        User owner = new User();
        owner.setFullName("Cloud Owner");
        owner.setEmail("logo-cloud-" + UUID.randomUUID() + "@biz.in");
        owner.setPassword(passwordEncoder.encode("StrongPass9"));
        owner = userRepository.save(owner);
        String token = jwtUtil.generateToken(owner.getEmail(), owner.getId(), "USER", false);

        byte[] realPngHeader = new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13};
        MockMultipartFile pngFile = new MockMultipartFile("file", "brand.png", "image/png", realPngHeader);

        String logoWebPath = mockMvc.perform(multipart("/api/settings/logo")
                        .file(pngFile)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertTrue(logoWebPath.matches("^/uploads/logos/[0-9a-f-]{36}\\.png$"));
        String filename = logoWebPath.substring("/uploads/logos/".length());
        Path diskLogo = Paths.get("uploads", "logos", filename).toAbsolutePath().normalize();

        try {
            // Simulate ephemeral container redeploy wiping local uploads directory
            Files.deleteIfExists(diskLogo);
            assertFalse(Files.exists(diskLogo));

            mockMvc.perform(get(logoWebPath))
                    .andExpect(status().isOk())
                    .andExpect(content().contentType(MediaType.IMAGE_PNG))
                    .andExpect(content().bytes(realPngHeader));
        } finally {
            Files.deleteIfExists(diskLogo);
        }
    }
}
