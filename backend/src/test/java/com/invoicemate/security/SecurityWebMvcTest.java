package com.invoicemate.security;

import com.invoicemate.config.JwtUtil;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
                .andExpect(header().string("Content-Security-Policy", containsString("frame-ancestors 'self'")));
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
}
