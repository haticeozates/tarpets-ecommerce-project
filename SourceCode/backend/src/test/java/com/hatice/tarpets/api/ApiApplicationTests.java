package com.hatice.tarpets.api;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ApiApplicationTests {
    @LocalServerPort int port;
    @Autowired ObjectMapper json;
    @Autowired ProductRepository products;
    @Autowired UserRepository users;
    @Autowired CheckoutService checkout;
    @Autowired JdbcTemplate sql;
    @Autowired PasswordEncoder passwords;
    private final HttpClient http = HttpClient.newHttpClient();

    @DynamicPropertySource
    static void isolatedSettings(DynamicPropertyRegistry registry) {
        String external = System.getenv("TARPETS_TEST_DB_URL");
        if (external != null && !external.matches("jdbc:mysql://127[.]0[.]0[.]1:(43396/tarpets_stage1|43406/tarpets_demo_stage2|43406/tarpets_demo_modernization)")) {
            throw new IllegalArgumentException("Use the dedicated TarPets test database");
        }
        registry.add("spring.datasource.url", () -> external == null
                ? "jdbc:h2:mem:tarpets_test;MODE=MySQL;DB_CLOSE_DELAY=-1" : external);
        registry.add("spring.datasource.username", () -> external == null ? "sa" : System.getenv("TARPETS_TEST_DB_USER"));
        registry.add("spring.datasource.password", () -> external == null ? "" : System.getenv("TARPETS_TEST_DB_PASSWORD"));
        registry.add("server.address", () -> "127.0.0.1");
        registry.add("tarpets.jwt.secret", ApiApplicationTests::newSecret);
        registry.add("tarpets.cors.origin", () -> "http://127.0.0.1:5173");
        registry.add("tarpets.checkout.mode", () -> "demo");
    }

    @Test
    void contextLoads() {
        assertEquals(200, call("GET", "/api/checkout-mode", null, null).statusCode());
        assertEquals(200, call("GET", "/api/products", null, null).statusCode());
    }

    @Test
    void roleAndOwnershipAreEnforced() {
        Account alice = register();
        Account bob = register();
        Account admin = administrator();
        assertEquals(401, call("GET", "/api/users/" + alice.id(), null, null).statusCode());
        assertEquals(401, call("GET", "/api/users/" + alice.id(), "invalid", null).statusCode());
        assertEquals(404, call("GET", "/api/users/" + alice.id(), bob.token(), null).statusCode());
        assertEquals(200, call("GET", "/api/users/" + alice.id(), alice.token(), null).statusCode());
        assertFalse(body(call("GET", "/api/users/" + alice.id(), alice.token(), null)).has("password"));
        assertEquals(403, call("GET", "/api/admin/users", alice.token(), null).statusCode());
        assertEquals(200, call("GET", "/api/admin/users", admin.token(), null).statusCode());
        assertEquals(403, call("GET", "/api/orders", alice.token(), null).statusCode());
        assertEquals(200, call("GET", "/api/orders", admin.token(), null).statusCode());
        assertEquals(404, call("GET", "/api/orders/user/" + bob.id(), alice.token(), null).statusCode());
        assertEquals(403, call("GET", "/h2-console/", admin.token(), null).statusCode());
        assertEquals(403, call("POST", "/api/orders", alice.token(), Map.of()).statusCode());

        var petInput = Map.of("name", "Synthetic pet", "type", "Cat");
        var response = call("POST", "/pets", alice.token(), petInput);
        assertEquals(201, response.statusCode());
        long id = body(response).get("id").asLong();
        assertEquals(404, call("PUT", "/pets/" + id, bob.token(), petInput).statusCode());
        assertEquals(404, call("DELETE", "/pets/" + id, bob.token(), null).statusCode());
        assertEquals(200, call("PUT", "/pets/" + id, alice.token(), petInput).statusCode());
        assertEquals(204, call("DELETE", "/pets/" + id, alice.token(), null).statusCode());

        Product product = fixtureProduct(3);
        var change = Map.of("name", product.getName(), "stock", 8, "price", 42.50, "version", product.getVersion());
        assertEquals(403, call("PUT", "/api/products/" + product.getId(), alice.token(), change).statusCode());
        assertEquals(200, call("PUT", "/api/products/" + product.getId(), admin.token(), change).statusCode());
        assertEquals(8, products.findById(product.getId()).orElseThrow().getStock());
    }

    @Test
    void registrationRejectsMissingFieldsAndRoleInjection() {
        assertEquals(400, call("POST", "/api/register", null, Map.of("email", "invalid")).statusCode());
        assertEquals(400, call("POST", "/api/register", null, Map.of("email", testEmail(), "name", "Synthetic",
                "password", newSecret(), "role", "ADMIN")).statusCode());
        assertEquals(401, call("POST", "/api/login", null, Map.of("email", testEmail(), "password", newSecret())).statusCode());
    }

    @Test
    void registrationPersistsNamesOfMultiplePetsOfTheSameType() {
        String email = testEmail();
        String password = newSecret();
        var response = call("POST", "/api/register", null, Map.of("email", email, "name", "Synthetic",
                "password", password, "pets", java.util.List.of(Map.of("name", "Tarçın", "type", "cat"),
                        Map.of("name", "Çakıl", "type", "cat"))));
        assertEquals(202, response.statusCode());
        assertTrue(response.body().isBlank());
        Account actor = account(call("POST", "/api/login", null, Map.of("email", email, "password", password)));
        var profile = body(call("GET", "/api/users/" + actor.id(), actor.token(), null));
        var names = new java.util.HashSet<String>();
        profile.get("pets").forEach(pet -> names.add(pet.get("name").asString()));
        assertEquals(java.util.Set.of("Tarçın", "Çakıl"), names);
        assertEquals(400, call("POST", "/api/register", null, Map.of("email", testEmail(), "name", "Synthetic",
                "password", newSecret(), "pets", java.util.List.of(Map.of("name", "Tarçın", "type", "invalid")))).statusCode());
    }

    @Test
    void priceOwnershipStockAndDuplicatePaymentAreCheckedServerSide() throws Exception {
        Account alice = register();
        Account bob = register();
        Product product = fixtureProduct(2);
        String orderBase = "/api/orders/user/" + alice.id();
        UUID request = UUID.randomUUID();
        var line = Map.of("productId", product.getId(), "quantity", 2);
        assertEquals(400, start(alice, Map.of("requestId", request, "items", new Object[]{line},
                "totalPrice", 1, "userId", bob.id())).statusCode());
        assertEquals(400, start(alice, Map.of("requestId", request,
                "items", new Object[]{Map.of("productId", product.getId(), "quantity", 1, "price", 0.01)})).statusCode());
        assertEquals(400, start(alice, Map.of("requestId", request, "items", new Object[]{line, line})).statusCode());

        Map<String, Object> proposal = Map.of("requestId", request, "items", new Object[]{line});
        var first = start(alice, proposal);
        assertEquals(200, first.statusCode());
        var pending = body(first);
        var id = pending.get("id").asString();
        assertEquals(8500, pending.get("subtotalMinor").asInt());
        assertEquals(2990, pending.get("shippingMinor").asInt());
        assertEquals(11490, pending.get("totalMinor").asInt());
        assertEquals(id, body(start(alice, proposal)).get("id").asString());
        assertEquals("PENDING", body(call("GET", "/api/checkout/" + id, alice.token(), null)).get("state").asString());
        assertEquals(0, body(call("GET", orderBase, alice.token(), null)).size());
        assertEquals(404, call("GET", "/api/checkout/" + id, bob.token(), null).statusCode());
        assertEquals(404, simulate(bob, id, true).statusCode());
        assertEquals(409, start(bob, Map.of("requestId", UUID.randomUUID(), "items", new Object[]{line})).statusCode());

        var one = CompletableFuture.supplyAsync(() -> simulate(alice, id, true));
        var two = CompletableFuture.supplyAsync(() -> simulate(alice, id, true));
        var paid = one.get();
        var replay = two.get();
        assertEquals(200, paid.statusCode());
        assertEquals(200, replay.statusCode());
        assertEquals("PAID", body(paid).get("state").asString());
        assertEquals(body(paid).get("orderId"), body(replay).get("orderId"));
        var history = body(call("GET", orderBase, alice.token(), null));
        assertEquals(1, history.size());
        assertEquals(2990, history.get(0).get("shippingMinor").asInt());
        assertTrue(history.get(0).get("createdAt").asString().endsWith("Z"));
        assertEquals(114.90, history.get(0).get("totalPrice").asDouble());
        assertEquals(0, products.findById(product.getId()).orElseThrow().getStock());
    }

    @Test
    void shippingQuoteUsesCurrentPricesAndThresholdWithoutReservingStock() {
        for (var price : new double[]{499.99, 500, 500.01}) {
            var product = fixtureProduct(3);
            product.setPrice(price);
            products.saveAndFlush(product);
            var items = java.util.List.of(Map.of("productId", product.getId(), "quantity", 1));
            var response = call("POST", "/api/cart-quote", null, Map.of("items", items));
            assertEquals(200, response.statusCode());
            var quote = body(response);
            var subtotal = Math.round(price * 100);
            assertEquals(subtotal, quote.get("subtotalMinor").asLong());
            assertEquals(price < 500 ? 2990 : 0, quote.get("shippingMinor").asLong());
            assertEquals(subtotal + (price < 500 ? 2990 : 0), quote.get("totalMinor").asLong());
            assertEquals(3, products.findById(product.getId()).orElseThrow().getStock());
            assertEquals(400, call("POST", "/api/cart-quote", null, Map.of("items",
                    java.util.List.of(Map.of("productId", product.getId(), "quantity", 1, "price", 1)))).statusCode());
        }
    }

    @Test
    void failedPaymentReleasesStockOnceAndCannotCreateAnOrder() {
        Account actor = register();
        Product product = fixtureProduct(1);
        var start = start(actor, Map.of("requestId", UUID.randomUUID(),
                "items", new Object[]{Map.of("productId", product.getId(), "quantity", 1)}));
        assertEquals(200, start.statusCode());
        var id = body(start).get("id").asString();
        assertEquals("FAILED", body(simulate(actor, id, false)).get("state").asString());
        assertEquals("FAILED", body(simulate(actor, id, false)).get("state").asString());
        assertEquals("FAILED", body(simulate(actor, id, true)).get("state").asString());
        assertEquals(1, products.findById(product.getId()).orElseThrow().getStock());
        assertEquals(0, body(call("GET", "/api/orders/user/" + actor.id(), actor.token(), null)).size());
    }

    @Test
    void expiredDemoCheckoutReleasesStockOnceWhilePaymentAndScheduledSweepRace() throws Exception {
        Account actor = register();
        Product product = fixtureProduct(1);
        var proposal = Map.<String, Object>of("requestId", UUID.randomUUID(),
                "items", new Object[]{Map.of("productId", product.getId(), "quantity", 1)});
        var started = body(start(actor, proposal));
        var id = started.get("id").asString();
        assertTrue(Instant.parse(started.get("expiresAt").asString()).isAfter(Instant.now()));
        assertEquals(0, products.findById(product.getId()).orElseThrow().getStock());
        sql.update("UPDATE checkout_attempts SET expires_at=? WHERE id=?",
                LocalDateTime.of(2000, 1, 1, 0, 0), id);

        var sweep = CompletableFuture.runAsync(checkout::expireAbandonedDemoCheckouts);
        var payment = CompletableFuture.supplyAsync(() -> simulate(actor, id, true));
        sweep.get();
        assertEquals("EXPIRED", body(payment.get()).get("state").asString());
        checkout.expireAbandonedDemoCheckouts();

        assertEquals("EXPIRED", body(start(actor, proposal)).get("state").asString());
        assertEquals(1, products.findById(product.getId()).orElseThrow().getStock());
        assertEquals(0, body(call("GET", "/api/orders/user/" + actor.id(), actor.token(), null)).size());
        var next = Map.<String, Object>of("requestId", UUID.randomUUID(), "items", proposal.get("items"));
        assertEquals("PENDING", body(start(actor, next)).get("state").asString());
        assertEquals(0, products.findById(product.getId()).orElseThrow().getStock());
    }

    @Test
    void concurrentCustomersCannotReserveTheLastUnitTwice() throws Exception {
        Account alice = register();
        Account bob = register();
        Product product = fixtureProduct(1);
        var proposal = Map.<String, Object>of("requestId", UUID.randomUUID(),
                "items", new Object[]{Map.of("productId", product.getId(), "quantity", 1)});
        var a = CompletableFuture.supplyAsync(() -> start(alice, proposal));
        var b = CompletableFuture.supplyAsync(() -> start(bob, proposal));
        assertEquals(java.util.List.of(200, 409),
                java.util.stream.Stream.of(a.get(), b.get()).map(HttpResponse::statusCode).sorted().toList());
        assertEquals(0, products.findById(product.getId()).orElseThrow().getStock());
    }

    @Test
    void signedStripeEventRequiresTheCorrectSignatureAndTestMode() throws Exception {
        String secret = newSecret();
        String payload = "{\"id\":\"evt_fixture\",\"object\":\"event\",\"type\":\"checkout.session.completed\",\"livemode\":false}";
        String correct = stripeSignature(payload, secret);
        assertNotNull(CheckoutService.signedEvent(payload, correct, secret));
        assertThrows(ResponseStatusException.class, () -> CheckoutService.signedEvent(payload, correct, newSecret()));
        String live = payload.replace("false", "true");
        String liveSignature = stripeSignature(live, secret);
        assertThrows(ResponseStatusException.class, () -> CheckoutService.signedEvent(live, liveSignature, secret));
        assertEquals(404, call("POST", "/api/stripe/webhook", null, Map.of(),
                Map.of("Stripe-Signature", correct)).statusCode());
    }

    @Test
    void syntheticAndStripeModesFailClosedOutsideAnIsolatedProfile() {
        var environment = new MockEnvironment().withProperty("spring.datasource.url", "jdbc:h2:mem:tarpets_test");
        environment.setActiveProfiles("prod", "local");
        assertThrows(IllegalStateException.class,
                () -> new CheckoutService(null, null, null, null, null, environment, "demo", "", "", ""));
        assertThrows(IllegalStateException.class,
                () -> new CheckoutService(null, null, null, null, null, environment, "cloud-demo", "", "", ""));
        environment.setActiveProfiles("test");
        assertThrows(IllegalStateException.class,
                () -> new CheckoutService(null, null, null, null, null, environment, "stripe-test", "", "", "http://127.0.0.1"));
    }

    @Test
    void reservationInvalidatesTheAdministratorStockVersionAndPriceCannotWriteStock() throws Exception {
        Account actor = register();
        Account admin = administrator();
        Product product = fixtureProduct(2);
        var initial = product.getVersion();
        var productPath = "/api/products/" + product.getId();
        var order = Map.of("requestId", UUID.randomUUID(), "items",
                java.util.List.of(Map.of("productId", product.getId(), "quantity", 1)));
        // Both callers begin with the same saved inventory state. The write order may vary.
        var reservation = CompletableFuture.supplyAsync(() -> start(actor, order));
        var pricing = CompletableFuture.supplyAsync(() -> call("PUT", productPath + "/price", admin.token(),
                Map.of("version", initial, "price", 43)));
        assertEquals(200, reservation.get().statusCode());
        int priceStatus = pricing.get().statusCode();
        assertTrue(priceStatus == 200 || priceStatus == 409);
        assertEquals(409, call("PUT", productPath + "/stock", admin.token(),
                Map.of("version", initial, "stock", 2)).statusCode());
        assertEquals(403, call("PUT", productPath + "/price", actor.token(),
                Map.of("version", initial, "price", 43)).statusCode());
        var current = products.findById(product.getId()).orElseThrow();
        assertEquals(1, current.getStock());
        assertTrue(current.getVersion() > initial);
        assertEquals(200, call("PUT", productPath + "/price", admin.token(),
                Map.of("version", current.getVersion(), "price", 44)).statusCode());
        assertEquals(1, products.findById(product.getId()).orElseThrow().getStock());
    }

    @Test
    void staleCheckoutQuoteDoesNotReserveStockAndRevokedAdminRoleIsRefused() {
        Account actor = register();
        Account admin = administrator();
        var product = fixtureProduct(1);
        var order = Map.of("requestId", UUID.randomUUID(), "expectedTotalMinor", 1,
                "items", java.util.List.of(Map.of("productId", product.getId(), "quantity", 1)));
        assertEquals(409, start(actor, order).statusCode());
        assertEquals(1, products.findById(product.getId()).orElseThrow().getStock());
        var account = users.findById(admin.id()).orElseThrow();
        account.setRole("USER");
        users.saveAndFlush(account);
        assertEquals(403, call("GET", "/api/admin/users", admin.token(), null).statusCode());
    }

    @Test
    void registrationDoesNotDiscloseExistingAccountAndOversizeQuoteIsRejected() {
        var registration = Map.of("email", testEmail(), "name", "Synthetic Customer", "password", newSecret());
        var first = call("POST", "/api/register", null, registration);
        var repeat = call("POST", "/api/register", null, registration);
        assertEquals(202, first.statusCode());
        assertEquals(first.statusCode(), repeat.statusCode());
        assertEquals(first.body(), repeat.body());
        assertEquals(413, call("POST", "/api/cart-quote", null, Map.of("items", " ".repeat(16_385))).statusCode());
    }

    private Account register() {
        String email = testEmail();
        String password = newSecret();
        var result = call("POST", "/api/register", null, Map.of("email", email, "name", "Synthetic Customer",
                "password", password));
        assertEquals(202, result.statusCode());
        var login = call("POST", "/api/login", null, Map.of("email", email, "password", password));
        assertEquals(200, login.statusCode());
        return account(login);
    }

    private Account administrator() {
        String password = newSecret();
        var admin = new User();
        admin.setFullName("Synthetic Admin");
        admin.setEmail(testEmail());
        admin.setRole("ADMIN");
        admin.setPassword(passwords.encode(password));
        users.saveAndFlush(admin);
        var response = call("POST", "/api/login", null, Map.of("email", admin.getEmail(), "password", password));
        assertEquals(200, response.statusCode());
        return account(response);
    }

    private Product fixtureProduct(int stock) {
        return products.saveAndFlush(new Product("Synthetic product " + UUID.randomUUID(), "Synthetic catalog row",
                42.50, 0.0, false, "cat", "Food", "/cat.jpg", stock));
    }

    private HttpResponse<String> start(Account actor, Map<String, Object> proposal) {
        return call("POST", "/api/create-checkout-session", actor.token(), proposal);
    }

    private HttpResponse<String> simulate(Account actor, String id, boolean paid) {
        return call("POST", "/api/checkout/" + id + "/simulate", actor.token(), Map.of("paid", paid));
    }

    private Account account(HttpResponse<String> response) {
        var data = body(response);
        return new Account(data.get("id").asLong(), data.get("token").asString());
    }

    private HttpResponse<String> call(String verb, String path, String token, Object input) {
        return call(verb, path, token, input, Map.of());
    }

    private HttpResponse<String> call(String verb, String path, String token, Object input, Map<String, String> headers) {
        try {
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                    .header("Content-Type", "application/json");
            if (token != null) request.header("Authorization", "Bearer " + token);
            headers.forEach(request::header);
            request.method(verb, input == null ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(input)));
            return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Test request interrupted", e);
        } catch (Exception e) {
            throw new AssertionError("Test request failed", e);
        }
    }

    private JsonNode body(HttpResponse<String> response) {
        return json.readTree(response.body());
    }

    private static String stripeSignature(String payload, String secret) throws Exception {
        long timestamp = Instant.now().getEpochSecond();
        var mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "t=" + timestamp + ",v1=" + HexFormat.of().formatHex(
                mac.doFinal((timestamp + "." + payload).getBytes(StandardCharsets.UTF_8)));
    }

    private static String newSecret() {
        byte[] bytes = new byte[40];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    private static String testEmail() {
        return UUID.randomUUID() + "@example.test";
    }

    private record Account(long id, String token) {}
}
