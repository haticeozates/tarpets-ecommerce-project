ALTER TABLE checkout_attempts ADD COLUMN expires_at DATETIME(6);

UPDATE checkout_attempts
SET expires_at = TIMESTAMP '2000-01-01 00:00:00'
WHERE mode = 'demo' AND state = 'PENDING';

CREATE INDEX ix_checkout_demo_expiration
ON checkout_attempts (mode, state, expires_at);
