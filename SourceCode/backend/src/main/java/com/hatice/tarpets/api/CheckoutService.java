package com.hatice.tarpets.api;

import com.stripe.exception.SignatureVerificationException;
import com.stripe.exception.StripeException;
import com.stripe.model.checkout.Session;
import com.stripe.net.RequestOptions;
import com.stripe.net.Webhook;
import com.stripe.param.checkout.SessionCreateParams;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
class CheckoutService {
    static final long FREE_SHIPPING_MINOR = 50_000;
    private static final long SHIPPING_MINOR = 2_990;
    record Quote(long subtotalMinor, long shippingMinor, long totalMinor, long freeShippingMinor, Map<Long, Long> lineTotalsMinor) {}
    record Checkout(String id, String mode, String state, long totalMinor, Long orderId,
                    String clientSecret, Instant expiresAt, long subtotalMinor, long shippingMinor) {}
    private record Attempt(String id, long userId, String mode, String state, long total, Long orderId,
                           String session, LocalDateTime expiresAt, long shippingMinor) {}
    private record Line(long productId, int quantity, long unitMinor, String label) {}

    private final JdbcTemplate sql;
    private final UserRepository users;
    private final OrderRepository orders;
    private final ProductRepository products;
    private final TransactionTemplate transactions;
    private final String mode;
    private final String stripeKey;
    private final String webhookSecret;
    private final String frontendOrigin;

    CheckoutService(JdbcTemplate sql, UserRepository users, OrderRepository orders, ProductRepository products,
                    PlatformTransactionManager transactionManager, Environment environment,
                    @Value("${tarpets.checkout.mode}") String mode,
                    @Value("${tarpets.checkout.stripe-key}") String stripeKey,
                    @Value("${tarpets.checkout.webhook-secret}") String webhookSecret,
                    @Value("${tarpets.cors.origin}") String frontendOrigin) {
        this.sql = sql;
        this.users = users;
        this.orders = orders;
        this.products = products;
        this.transactions = new TransactionTemplate(transactionManager);
        this.mode = mode;
        this.stripeKey = stripeKey;
        this.webhookSecret = webhookSecret;
        this.frontendOrigin = frontendOrigin;
        if (mode.equals("disabled")) {
            return;
        }
        if (mode.equals(CloudDemoAccess.PROFILE)) {
            if (!environment.acceptsProfiles(Profiles.of("cloud-demo & !prod & !local & !test"))) {
                throw new IllegalStateException("Cloud checkout requires the protected cloud-demo profile");
            }
            return;
        }
        String database = environment.getRequiredProperty("spring.datasource.url");
        boolean isolated = database.startsWith("jdbc:h2:mem:tarpets_")
                || database.matches("jdbc:mysql://127[.]0[.]0[.]1:[0-9]+/tarpets_(stage1|demo)[A-Za-z0-9_]*(?:[?].*)?");
        if (!environment.acceptsProfiles(Profiles.of("(local | test) & !prod")) || !isolated) {
            throw new IllegalStateException("Test checkout requires a local profile and an isolated TarPets database");
        }
        if (mode.equals("stripe-test")) {
            URI origin = URI.create(frontendOrigin);
            if (!(stripeKey.startsWith("sk_test_") || stripeKey.startsWith("rk_test_"))
                    || !webhookSecret.startsWith("whsec_")
                    || !List.of("http", "https").contains(origin.getScheme()) || origin.getHost() == null) {
                throw new IllegalStateException("Stripe test checkout requires test credentials and an explicit origin");
            }
        } else if (!mode.equals("demo")) {
            throw new IllegalStateException("Unsupported checkout mode");
        }
    }

    String mode() {
        return mode;
    }

    @Transactional
    Checkout start(long actor, CreateOrderRequest input) {
        if (mode.equals("disabled")) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Checkout is disabled");
        }
        if (sql.queryForList("SELECT id FROM users WHERE id = ? FOR UPDATE", Long.class, actor).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        var id = UUID.nameUUIDFromBytes(("tarpets:" + actor + ":" + input.requestId())
                .getBytes(StandardCharsets.UTF_8)).toString();
        var quantities = quantities(input.items());
        var existing = find(id, true);
        if (existing != null) {
            if (!existing.mode().equals(mode) || !quantities.equals(savedQuantities(id))) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Checkout request already used");
            }
            existing = expireIfDue(existing);
            return checkout(existing, existing.state().equals("PENDING") && mode.equals("stripe-test")
                    ? retrieveSecret(existing.session()) : null);
        }

        var createdAt = now();
        if (mode.equals(CloudDemoAccess.PROFILE)) checkCloudQuota(actor, createdAt);
        var lines = pricedLines(quantities, true);
        var quote = totals(lines);
        if (input.expectedTotalMinor() != null && input.expectedTotalMinor() != quote.totalMinor()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cart total changed");
        }
        LocalDateTime expiresAt = synthetic(mode) ? createdAt.plusMinutes(15) : null;
        sql.update("INSERT INTO checkout_attempts(id,user_id,request_id,mode,state,total_minor,expires_at,shipping_minor,created_at) VALUES(?,?,?,?,?,?,?,?,?)",
                id, actor, input.requestId().toString(), mode, "PENDING", quote.totalMinor(), expiresAt, quote.shippingMinor(), createdAt);
        for (var line : lines) {
            sql.update("INSERT INTO checkout_items(checkout_id,product_id,quantity,unit_minor) VALUES(?,?,?,?)",
                    id, line.productId(), line.quantity(), line.unitMinor());
        }
        String secret = null;
        if (mode.equals("stripe-test")) {
            var session = createSession(id, lines, quote.shippingMinor());
            sql.update("UPDATE checkout_attempts SET stripe_session_id=? WHERE id=?", session.getId(), id);
            secret = session.getClientSecret();
        }
        return checkout(find(id, false), secret);
    }

    private void checkCloudQuota(long actor, LocalDateTime time) {
        var today = time.toLocalDate().atStartOfDay();
        long attempts = sql.queryForObject("""
                SELECT COUNT(*) FROM checkout_attempts
                WHERE user_id=? AND mode='cloud-demo' AND created_at>=?
                """, Long.class, actor, today);
        if (attempts >= 5) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Daily cloud demo checkout limit reached");
        }
        long pending = sql.queryForObject("""
                SELECT COUNT(*) FROM checkout_attempts
                WHERE user_id=? AND mode='cloud-demo' AND state='PENDING' AND expires_at>?
                """, Long.class, actor, time);
        if (pending > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A cloud demo checkout is already pending");
        }
    }

    private static boolean synthetic(String mode) {
        return mode.equals("demo") || mode.equals(CloudDemoAccess.PROFILE);
    }

    @Transactional(readOnly = true)
    Quote quote(List<CreateOrderRequest.Item> items) {
        return totals(pricedLines(quantities(items), false));
    }

    private static Map<Long, Integer> quantities(List<CreateOrderRequest.Item> items) {
        var quantities = new TreeMap<Long, Integer>();
        for (var item : items) {
            if (quantities.putIfAbsent(item.productId(), item.quantity()) != null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Duplicate product");
            }
        }
        return quantities;
    }

    private List<Line> pricedLines(Map<Long, Integer> quantities, boolean reserve) {
        var lines = new ArrayList<Line>();
        for (var item : quantities.entrySet()) {
            var product = (reserve ? products.findLocked(item.getKey()) : products.findById(item.getKey()))
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Product unavailable"));
            if (product.getStock() == null || product.getStock() < item.getValue()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Insufficient stock");
            }
            lines.add(new Line(product.getId(), item.getValue(), minorUnits(product.getPrice()), product.getName()));
            if (reserve) product.setStock(product.getStock() - item.getValue());
        }
        return lines;
    }

    private static Quote totals(List<Line> lines) {
        var amounts = new TreeMap<Long, Long>();
        long subtotal = 0;
        for (var line : lines) {
            long amount = Math.multiplyExact(line.unitMinor(), line.quantity());
            amounts.put(line.productId(), amount);
            subtotal = Math.addExact(subtotal, amount);
        }
        long shipping = subtotal >= FREE_SHIPPING_MINOR ? 0 : SHIPPING_MINOR;
        long total = Math.addExact(subtotal, shipping);
        if (total > 99_999_999L) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Checkout exceeds the allowed total");
        }
        return new Quote(subtotal, shipping, total, FREE_SHIPPING_MINOR, amounts);
    }

    @Transactional
    Checkout inspect(long actor, String id) {
        var attempt = owned(actor, id, false);
        return checkout(mode.equals(attempt.mode()) && isDue(attempt, now())
                ? expireIfDue(owned(actor, id, true)) : attempt, null);
    }

    @Transactional
    Checkout simulate(long actor, String id, boolean paid) {
        var attempt = owned(actor, id, true);
        if (!synthetic(mode) || !attempt.mode().equals(mode)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        attempt = expireIfDue(attempt);
        resolve(attempt, paid ? "PAID" : "FAILED");
        return checkout(find(id, false), null);
    }

    @Transactional
    void webhook(String body, String signature) {
        if (!mode.equals("stripe-test")) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        var event = signedEvent(body, signature, webhookSecret);
        String type = event.getType();
        boolean success = List.of("checkout.session.completed", "checkout.session.async_payment_succeeded").contains(type);
        if (!success && !List.of("checkout.session.expired", "checkout.session.async_payment_failed").contains(type)) {
            return;
        }
        var object = event.getDataObjectDeserializer().getObject().orElse(null);
        if (!(object instanceof Session session) || session.getMetadata() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid Checkout event");
        }
        String id = session.getMetadata().get("tarpets_checkout");
        var attempt = id == null ? null : find(id, true);
        if (attempt == null || !attempt.mode().equals("stripe-test") || !session.getId().equals(attempt.session())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Checkout reference mismatch");
        }
        if (success && !"paid".equals(session.getPaymentStatus())) {
            return;
        }
        if (success && (!"complete".equals(session.getStatus()) || !"try".equals(session.getCurrency())
                || !Long.valueOf(attempt.total()).equals(session.getAmountTotal()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Checkout amount or state mismatch");
        }
        resolve(attempt, success ? "PAID" : "FAILED");
    }

    static com.stripe.model.Event signedEvent(String body, String signature, String secret) {
        try {
            var event = Webhook.constructEvent(body, signature, secret);
            if (!Boolean.FALSE.equals(event.getLivemode())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Test Stripe event required");
            }
            return event;
        } catch (SignatureVerificationException | IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid webhook signature");
        }
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    void expireAbandonedDemoCheckouts() {
        if (!synthetic(mode)) {
            return;
        }
        var ids = sql.queryForList("""
                SELECT id FROM checkout_attempts
                WHERE mode=? AND state='PENDING' AND expires_at<=?
                ORDER BY expires_at,id LIMIT 100
                """, String.class, mode, now());
        for (String id : ids) {
            transactions.executeWithoutResult(transaction -> {
                var attempt = find(id, true);
                if (attempt != null) {
                    expireIfDue(attempt);
                }
            });
        }
    }

    private Attempt expireIfDue(Attempt attempt) {
        if (isDue(attempt, now())) {
            resolve(attempt, "EXPIRED");
            return find(attempt.id(), false);
        }
        return attempt;
    }

    private static boolean isDue(Attempt attempt, LocalDateTime time) {
        return synthetic(attempt.mode()) && attempt.state().equals("PENDING")
                && attempt.expiresAt() != null && !attempt.expiresAt().isAfter(time);
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(Clock.systemUTC());
    }

    private void resolve(Attempt attempt, String state) {
        if (!attempt.state().equals("PENDING")) {
            return;
        }
        var lines = lines(attempt.id());
        if (!state.equals("PAID")) {
            for (var line : lines) {
                var product = products.findLocked(line.productId()).orElseThrow();
                product.setStock(Math.addExact(product.getStock(), line.quantity()));
            }
            sql.update("UPDATE checkout_attempts SET state=? WHERE id=?", state, attempt.id());
            return;
        }

        var order = new Order();
        order.setUser(users.getReferenceById(attempt.userId()));
        order.setTotalPrice(attempt.total() / 100.0);
        order.setShippingMinor(attempt.shippingMinor());
        order.setCreatedAt(now());
        for (var line : lines) {
            var item = new OrderItem();
            item.setProduct(products.getReferenceById(line.productId()));
            item.setOrder(order);
            item.setQuantity(line.quantity());
            item.setPrice(line.unitMinor() / 100.0);
            order.getItems().add(item);
        }
        orders.saveAndFlush(order);
        sql.update("UPDATE checkout_attempts SET state='PAID', order_id=? WHERE id=?", order.getId(), attempt.id());
    }

    private Attempt owned(long actor, String id, boolean lock) {
        var result = find(id, lock);
        if (result == null || result.userId() != actor) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return result;
    }

    private Attempt find(String id, boolean lock) {
        var attempts = sql.query("SELECT * FROM checkout_attempts WHERE id=?" + (lock ? " FOR UPDATE" : ""),
                (rs, row) -> new Attempt(rs.getString("id"), rs.getLong("user_id"), rs.getString("mode"),
                        rs.getString("state"), rs.getLong("total_minor"), rs.getObject("order_id", Long.class),
                        rs.getString("stripe_session_id"),
                        rs.getObject("expires_at", LocalDateTime.class), rs.getLong("shipping_minor")), id);
        return attempts.isEmpty() ? null : attempts.get(0);
    }

    private List<Line> lines(String id) {
        return sql.query("SELECT * FROM checkout_items WHERE checkout_id=? ORDER BY product_id",
                (rs, row) -> new Line(rs.getLong("product_id"), rs.getInt("quantity"), rs.getLong("unit_minor"), null), id);
    }

    private Map<Long, Integer> savedQuantities(String id) {
        var result = new TreeMap<Long, Integer>();
        lines(id).forEach(line -> result.put(line.productId(), line.quantity()));
        return result;
    }

    private static Checkout checkout(Attempt attempt, String secret) {
        var expiration = attempt.expiresAt() == null ? null : attempt.expiresAt().toInstant(ZoneOffset.UTC);
        return new Checkout(attempt.id(), attempt.mode(), attempt.state(), attempt.total(), attempt.orderId(), secret, expiration,
                attempt.total() - attempt.shippingMinor(), attempt.shippingMinor());
    }

    static long minorUnits(Double amount) {
        if (amount == null || !Double.isFinite(amount) || amount <= 0 || amount > 100_000) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Product price unavailable");
        }
        try {
            return BigDecimal.valueOf(amount).movePointRight(2).setScale(0, RoundingMode.UNNECESSARY).longValueExact();
        } catch (ArithmeticException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Invalid product price precision");
        }
    }

    private Session createSession(String id, List<Line> lines, long shippingMinor) {
        var params = SessionCreateParams.builder().setMode(SessionCreateParams.Mode.PAYMENT)
                .setUiMode(SessionCreateParams.UiMode.EMBEDDED_PAGE).putMetadata("tarpets_checkout", id)
                .setReturnUrl(frontendOrigin + "/success?checkout=" + id);
        for (var line : lines) {
            params.addLineItem(SessionCreateParams.LineItem.builder().setQuantity((long) line.quantity())
                    .setPriceData(SessionCreateParams.LineItem.PriceData.builder().setCurrency("try")
                            .setUnitAmount(line.unitMinor())
                            .setProductData(SessionCreateParams.LineItem.PriceData.ProductData.builder()
                                    .setName(line.label()).build()).build()).build());
        }
        if (shippingMinor > 0) {
            params.addLineItem(SessionCreateParams.LineItem.builder().setQuantity(1L)
                    .setPriceData(SessionCreateParams.LineItem.PriceData.builder().setCurrency("try")
                            .setUnitAmount(shippingMinor)
                            .setProductData(SessionCreateParams.LineItem.PriceData.ProductData.builder()
                                    .setName("Shipping").build()).build()).build());
        }
        try {
            return Session.create(params.build(), RequestOptions.builder().setApiKey(stripeKey)
                    .setIdempotencyKey("tarpets-" + id).build());
        } catch (StripeException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Stripe test checkout unavailable");
        }
    }

    private String retrieveSecret(String sessionId) {
        try {
            return Session.retrieve(sessionId, RequestOptions.builder().setApiKey(stripeKey).build()).getClientSecret();
        } catch (StripeException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Stripe test checkout unavailable");
        }
    }
}
