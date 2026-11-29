package com.invoicemate.config;

import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class FallbackHostsResolverTest {

    @Test
    void loadsNeonHostsFromHostsTxt() {
        Map<String, List<byte[]>> overrides = FallbackHostsResolverProvider.loadHostsOverrides();
        assertTrue(overrides.containsKey("ep-sparkling-cake-b3mcai4h-pooler.c-4.ap-southeast-1.aws.neon.tech"));
        assertTrue(overrides.containsKey("ep-sparkling-cake-b3mcai4h.c-4.ap-southeast-1.aws.neon.tech"));
    }

    @Test
    void resolvesBothHostsOverrideAndRealExternalDns() throws Exception {
        InetAddress neonAddr = InetAddress.getByName("ep-sparkling-cake-b3mcai4h-pooler.c-4.ap-southeast-1.aws.neon.tech");
        assertEquals("52.76.246.190", neonAddr.getHostAddress());

        InetAddress gmailAddr = InetAddress.getByName("smtp.gmail.com");
        assertNotNull(gmailAddr.getHostAddress());
        assertFalse(gmailAddr.getHostAddress().isBlank());
    }
}
