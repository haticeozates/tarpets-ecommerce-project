package com.hatice.tarpets.api;

import java.util.List;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/products")
class ProductController {
    record PriceChange(@NotNull @PositiveOrZero Long version, @NotNull Double price) {}
    record StockChange(@NotNull @PositiveOrZero Long version, @NotNull @PositiveOrZero Integer stock) {}

    private final ProductRepository products;

    ProductController(ProductRepository products) {
        this.products = products;
    }

    @GetMapping
    List<Product> catalog(@RequestParam(required = false) String search,
                           @RequestParam(required = false) String category) {
        if (search != null && !search.isBlank()) {
            return products.findByNameContainingIgnoreCase(search);
        }
        return category != null && !category.isBlank() ? products.findByCategory(category) : products.findAll();
    }

    @GetMapping("/category/{category}")
    List<Product> category(@PathVariable String category) {
        return products.findByCategory(category);
    }

    @GetMapping("/discounted")
    List<Product> discounted() {
        return products.findByIsDiscountedTrue();
    }

    @GetMapping("/{id}")
    Product detail(@PathVariable Long id) {
        return products.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Product create(@RequestBody Product input) {
        validate(input);
        if (input.getVersion() != null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        input.setId(null);
        return products.save(input);
    }

    @PutMapping("/{id}")
    @Transactional
    Product update(@PathVariable Long id, @RequestBody Product input) {
        validate(input);
        var current = versionedProduct(id, input.getVersion());
        current.setName(input.getName());
        current.setDescription(input.getDescription());
        current.setPrice(input.getPrice());
        current.setOldPrice(input.getOldPrice());
        current.setIsDiscounted(input.getIsDiscounted());
        current.setCategory(input.getCategory());
        current.setSubcategory(input.getSubcategory());
        current.setImageUrl(input.getImageUrl());
        current.setStock(input.getStock());
        products.flush();
        return current;
    }

    @PutMapping("/{id}/price")
    @Transactional
    Product updatePrice(@PathVariable Long id, @Valid @RequestBody PriceChange input) {
        var product = versionedProduct(id, input.version());
        validatePrice(input.price(), product.getOldPrice(), product.getIsDiscounted());
        product.setPrice(input.price());
        products.flush();
        return product;
    }

    @PutMapping("/{id}/stock")
    @Transactional
    Product updateStock(@PathVariable Long id, @Valid @RequestBody StockChange input) {
        var product = versionedProduct(id, input.version());
        product.setStock(input.stock());
        products.flush();
        return product;
    }

    private Product versionedProduct(Long id, Long version) {
        var product = products.findLocked(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (!product.getVersion().equals(version)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Product changed. Reload before saving.");
        }
        return product;
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void delete(@PathVariable Long id) {
        var current = products.findLocked(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        try {
            products.delete(current);
            products.flush();
        } catch (DataIntegrityViolationException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Product has order or checkout records");
        }
    }

    private static void validate(Product product) {
        if (product.getName() == null || product.getName().isBlank() || product.getStock() == null
                || product.getStock() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Product name and valid stock are required");
        }
        validatePrice(product.getPrice(), product.getOldPrice(), product.getIsDiscounted());
    }

    private static void validatePrice(Double price, Double oldPrice, Boolean discounted) {
        long current = CheckoutService.minorUnits(price);
        long previous = oldPrice == null || oldPrice == 0 ? 0 : CheckoutService.minorUnits(oldPrice);
        if (Boolean.TRUE.equals(discounted) && previous <= current) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Discount requires a higher previous price");
        }
    }
}
