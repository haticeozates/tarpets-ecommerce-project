CREATE TABLE users (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    full_name VARCHAR(255),
    email VARCHAR(255) NOT NULL UNIQUE,
    password VARCHAR(255),
    phone_number VARCHAR(255),
    role VARCHAR(255)
);
CREATE TABLE products (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(255),
    description VARCHAR(1000),
    price DOUBLE PRECISION,
    old_price DOUBLE PRECISION,
    is_discounted BOOLEAN,
    category VARCHAR(255),
    subcategory VARCHAR(255),
    image_url VARCHAR(2000),
    stock INT
);
CREATE TABLE pets (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(255),
    type VARCHAR(255),
    user_id BIGINT,
    CONSTRAINT fk_pet_user FOREIGN KEY (user_id) REFERENCES users(id)
);
CREATE TABLE orders (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    total_price DOUBLE PRECISION,
    created_at DATETIME(6),
    user_id BIGINT,
    CONSTRAINT fk_order_user FOREIGN KEY (user_id) REFERENCES users(id)
);
CREATE TABLE order_items (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    order_id BIGINT,
    product_id BIGINT,
    price DOUBLE PRECISION,
    quantity INT,
    CONSTRAINT fk_item_order FOREIGN KEY (order_id) REFERENCES orders(id),
    CONSTRAINT fk_item_product FOREIGN KEY (product_id) REFERENCES products(id)
);
