ALTER TABLE products ADD COLUMN row_version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE checkout_attempts ADD COLUMN created_at DATETIME(6);
CREATE INDEX ix_checkout_user_mode_created ON checkout_attempts (user_id, mode, created_at);
