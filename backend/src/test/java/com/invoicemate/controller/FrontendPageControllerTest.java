package com.invoicemate.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:frontend_page_test_db;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "mail.enabled=false",
        "app.base-url=http://localhost:8080"
})
class FrontendPageControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void landingPageResolvesAbsoluteHttpsOpenGraphUrlsBehindRenderProxy() throws Exception {
        mockMvc.perform(get("/")
                        .header("X-Forwarded-Proto", "https")
                        .header("Host", "invoicemate-demo.onrender.com"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/html"))
                .andExpect(content().string(containsString(
                        "property=\"og:image\" content=\"https://invoicemate-demo.onrender.com/assets/og-preview.png\"")))
                .andExpect(content().string(containsString(
                        "name=\"twitter:image\" content=\"https://invoicemate-demo.onrender.com/assets/og-preview.png\"")))
                .andExpect(content().string(containsString(
                        "property=\"og:url\" content=\"https://invoicemate-demo.onrender.com/\"")))
                .andExpect(content().string(containsString(
                        "name=\"author\" content=\"Kunj Sampat\"")))
                .andExpect(content().string(containsString(
                        "property=\"article:published_time\" content=\"2026-12-13T11:30:00+05:30\"")))
                .andExpect(content().string(containsString("js/analytics.js")));
    }

    @Test
    void payPortalResolvesAbsoluteOpenGraphTagsAndRejectsUnsafeHostHeaders() throws Exception {
        mockMvc.perform(get("/pay.html")
                        .queryParam("token", "sample-token")
                        .header("Host", "evil.com\"><script>alert(1)</script>"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("evil.com"))))
                .andExpect(content().string(containsString(
                        "property=\"og:image\" content=\"http://localhost:8080/assets/og-preview.png\"")))
                .andExpect(content().string(containsString(
                        "property=\"og:url\" content=\"http://localhost:8080/pay.html\"")))
                .andExpect(content().string(containsString("js/analytics.js")));
    }

    @Test
    void openGraphBannerAndHdPngIconArePubliclyAccessible() throws Exception {
        mockMvc.perform(get("/assets/og-preview.png"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("image/png"));

        mockMvc.perform(get("/assets/invoicemate_icon_hd.png"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("image/png"));
    }
}
