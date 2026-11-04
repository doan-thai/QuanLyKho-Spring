-- Provision idempotency on pre-Flyway schemas baselined at V1 as well.
-- V1 already enforces uniqueness through the primary key.
CREATE TABLE IF NOT EXISTS processed_events (
    receipt_id INT NOT NULL PRIMARY KEY,
    processed_at DATETIME(6) NOT NULL
);
