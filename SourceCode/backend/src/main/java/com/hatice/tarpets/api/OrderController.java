package com.hatice.tarpets.api;

import com.hatice.tarpets.api.CreateOrderRequest.Item;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class OrderController {
    record DemoResult(@NotNull Boolean paid) {}
    private final CheckoutService checkout;
    private final OrderRepository orders;

    OrderController(CheckoutService checkout, OrderRepository orders) {
        this.checkout = checkout;
        this.orders = orders;
    }

    @GetMapping("/checkout-mode")
    Map<String, Object> mode() {
        return Map.of("mode", checkout.mode(), "freeShippingMinor", CheckoutService.FREE_SHIPPING_MINOR);
    }

    record QuoteRequest(@NotEmpty @Size(max = 25) List<@NotNull @Valid Item> items) {}

    @PostMapping("/cart-quote")
    CheckoutService.Quote quote(@Valid @RequestBody QuoteRequest input) {
        return checkout.quote(input.items());
    }

    @PostMapping("/create-checkout-session")
    CheckoutService.Checkout start(@AuthenticationPrincipal Jwt token, @Valid @RequestBody CreateOrderRequest input) {
        return checkout.start(JwtUtil.userId(token), input);
    }

    @GetMapping("/checkout/{id}")
    CheckoutService.Checkout status(@PathVariable UUID id, @AuthenticationPrincipal Jwt token) {
        return checkout.inspect(JwtUtil.userId(token), id.toString());
    }

    @PostMapping("/checkout/{id}/simulate")
    CheckoutService.Checkout simulate(@PathVariable UUID id, @AuthenticationPrincipal Jwt token,
                                      @Valid @RequestBody DemoResult input) {
        return checkout.simulate(JwtUtil.userId(token), id.toString(), input.paid());
    }

    @PostMapping("/stripe/webhook")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void webhook(@RequestHeader("Stripe-Signature") String signature, @RequestBody String payload) {
        checkout.webhook(payload, signature);
    }

    @GetMapping("/orders/user/{userId}")
    @Transactional(readOnly = true)
    List<StoreViews.OrderView> ownOrders(@PathVariable Long userId, @AuthenticationPrincipal Jwt token) {
        if (!userId.equals(JwtUtil.userId(token))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return orders.findByUserId(userId).stream().map(StoreViews::order).toList();
    }

    @GetMapping("/orders")
    @Transactional(readOnly = true)
    List<StoreViews.OrderView> allOrders() {
        return orders.findAll().stream().map(StoreViews::order).toList();
    }
}
