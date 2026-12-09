CREATE TABLE checkout_attempts (
    id VARCHAR(36) PRIMARY KEY,
    user_id BIGINT NOT NULL,
    request_id VARCHAR(36) NOT NULL,
    mode VARCHAR(20) NOT NULL,
    state VARCHAR(20) NOT NULL,
    stripe_session_id VARCHAR(255) UNIQUE,
    total_minor BIGINT NOT NULL,
    order_id BIGINT UNIQUE,
    CONSTRAINT fk_checkout_user FOREIGN KEY (user_id) REFERENCES users(id),
    CONSTRAINT fk_checkout_order FOREIGN KEY (order_id) REFERENCES orders(id),
    CONSTRAINT uq_checkout_request UNIQUE (user_id, request_id)
);
CREATE TABLE checkout_items (
    checkout_id VARCHAR(36),
    product_id BIGINT,
    quantity INT NOT NULL,
    unit_minor BIGINT NOT NULL,
    PRIMARY KEY (checkout_id, product_id),
    CONSTRAINT fk_checkout_line FOREIGN KEY (checkout_id) REFERENCES checkout_attempts(id),
    CONSTRAINT fk_checkout_product FOREIGN KEY (product_id) REFERENCES products(id)
);
