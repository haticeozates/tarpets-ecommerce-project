package com.hatice.tarpets.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestLimitsTests {
    @Test
    void capsRepeatedLoginRequestsBeforeAuthentication() throws Exception {
        var limits = new RequestLimits(new CloudDemoAccess(new MockEnvironment()));
        int refused = 0;
        // Two full windows of request capacity also account for a minute boundary.
        for (int i = 0; i < 81; i++) {
            var request = new MockHttpServletRequest("POST", "/api/login");
            request.setServletPath("/api/login");
            var response = new MockHttpServletResponse();
            limits.doFilter(request, response, new MockFilterChain());
            if (response.getStatus() == 429) {
                refused++;
                assertEquals("60", response.getHeader("Retry-After"));
            }
        }
        assertTrue(refused > 0);
    }

    @Test
    void cloudDemoRequiresOnlyItsProfileDedicatedDatabaseAndGate() {
        var secret = java.util.Base64.getUrlEncoder().encodeToString(new byte[32]);
        var environment = new MockEnvironment().withProperty("tarpets.checkout.mode", "cloud-demo")
                .withProperty("TARPETS_CLOUD_DEMO_GATE", secret)
                .withProperty("server.address", "127.0.0.1")
                .withProperty("spring.datasource.username", "tarpets_cloud_demo")
                .withProperty("spring.datasource.password", "synthetic-fixture")
                .withProperty("TARPETS_CLOUD_DEMO_DB_URL", "jdbc:mysql://internal/tarpets_cloud_demo")
                .withProperty("spring.datasource.url", "jdbc:mysql://internal/tarpets_cloud_demo");
        environment.setActiveProfiles("cloud-demo");
        var access = new CloudDemoAccess(environment);
        assertTrue(access.allows(secret));
        assertFalse(access.allows(null));
        assertFalse(access.allows("different"));
        environment.setProperty("spring.datasource.url", "jdbc:mysql://internal/tarpets_prod");
        assertThrows(IllegalStateException.class, () -> new CloudDemoAccess(environment));
        environment.setActiveProfiles("cloud-demo", "prod");
        assertThrows(IllegalStateException.class, () -> new CloudDemoAccess(environment));
    }
}
