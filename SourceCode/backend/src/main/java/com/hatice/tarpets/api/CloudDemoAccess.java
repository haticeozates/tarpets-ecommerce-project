package com.hatice.tarpets.api;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

@Component
final class CloudDemoAccess {
    static final String PROFILE = "cloud-demo";
    static final String HEADER = "X-TarPets-Demo-Gate";
    private final byte[] gate;

    CloudDemoAccess(Environment environment) {
        if (!environment.acceptsProfiles(Profiles.of(PROFILE))) {
            gate = null;
            return;
        }

        if (environment.acceptsProfiles(Profiles.of("prod | local | test"))
                || !PROFILE.equals(environment.getProperty("tarpets.checkout.mode"))
                || !environment.getProperty("tarpets.checkout.stripe-key", "").isBlank()
                || !environment.getProperty("tarpets.checkout.webhook-secret", "").isBlank()) {
            throw new IllegalStateException("Cloud demo requires its exclusive profile without Stripe credentials");
        }

        var database = environment.getRequiredProperty("TARPETS_CLOUD_DEMO_DB_URL");
        if (!database.equals(environment.getRequiredProperty("spring.datasource.url")) || !demoDatabase(database)
                || !"tarpets_cloud_demo".equals(environment.getRequiredProperty("spring.datasource.username"))
                || environment.getRequiredProperty("spring.datasource.password").isBlank()
                || !"127.0.0.1".equals(environment.getProperty("server.address"))) {
            throw new IllegalStateException("Cloud demo requires its dedicated database, user and loopback API");
        }

        try {
            var secret = environment.getRequiredProperty("TARPETS_CLOUD_DEMO_GATE");
            if (Base64.getUrlDecoder().decode(secret).length < 32) {
                throw new IllegalArgumentException();
            }
            gate = secret.getBytes(StandardCharsets.US_ASCII);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("Cloud demo access key must be at least 32 random base64url bytes");
        }
    }

    private static boolean demoDatabase(String database) {
        try {
            if (!database.startsWith("jdbc:mysql://")) return false;
            var url = URI.create(database.substring(5));
            return url.getHost() != null && url.getUserInfo() == null && url.getFragment() == null
                    && "/tarpets_cloud_demo".equals(url.getPath());
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    boolean enabled() {
        return gate != null;
    }

    boolean allows(String credential) {
        return !enabled() || credential != null && MessageDigest.isEqual(gate, credential.getBytes(StandardCharsets.UTF_8));
    }
}
