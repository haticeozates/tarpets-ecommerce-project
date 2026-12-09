package com.hatice.tarpets.api;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

final class StoreViews {
    private StoreViews() {}

    record PetView(Long id, String name, String type) {}
    record UserView(Long id, String name, String email, String phone, String role, String petType,
                    int petCount, List<PetView> pets, Map<String, Long> petTypeCounts) {}
    record Customer(Long id, String name, String email) {}
    record OrderLine(Long id, Product product, int quantity, double price) {}
    record OrderView(Long id, double totalPrice, long shippingMinor, Instant createdAt, Customer user, List<OrderLine> items) {}

    static PetView pet(Pet pet) {
        return new PetView(pet.getId(), pet.getName(), pet.getType());
    }

    static UserView user(User user) {
        var pets = user.getPets().stream().map(StoreViews::pet).toList();
        return new UserView(user.getId(), user.getFullName(), user.getEmail(), user.getPhoneNumber(),
                user.getRole(), user.getPetTypeForFrontend(), pets.size(), pets, pets.stream()
                .collect(Collectors.groupingBy(PetView::type, Collectors.counting())));
    }

    static OrderView order(Order order) {
        var user = order.getUser();
        var items = order.getItems().stream().map(it ->
                new OrderLine(it.getId(), it.getProduct(), it.getQuantity(), it.getPrice())).toList();
        return new OrderView(order.getId(), order.getTotalPrice(), order.getShippingMinor(), order.getCreatedAt().toInstant(ZoneOffset.UTC),
                new Customer(user.getId(), user.getFullName(), user.getEmail()), items);
    }
}
