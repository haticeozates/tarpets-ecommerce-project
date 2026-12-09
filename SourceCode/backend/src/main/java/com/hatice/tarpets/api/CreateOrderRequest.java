package com.hatice.tarpets.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

record CreateOrderRequest(@NotNull UUID requestId, @NotEmpty @Size(max = 25) List<@NotNull @Valid Item> items, @PositiveOrZero Long expectedTotalMinor) {
    record Item(@NotNull @Positive Long productId, @NotNull @Positive @Max(100) Integer quantity) {}
}
