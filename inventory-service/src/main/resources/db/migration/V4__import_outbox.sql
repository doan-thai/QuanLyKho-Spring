CREATE TABLE inventory_outbox (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    event_type VARCHAR(64) NOT NULL,
    receipt_id INT NOT NULL,
    payload TEXT NOT NULL,
    exchange_name VARCHAR(255) NOT NULL,
    routing_key VARCHAR(255) NOT NULL,
    status VARCHAR(16) NOT NULL,
    attempts INT NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP(6) NOT NULL,
    claim_token VARCHAR(36),
    lease_until TIMESTAMP(6),
    created_at TIMESTAMP(6) NOT NULL,
    sent_at TIMESTAMP(6),
    last_error VARCHAR(128),
    requeued_at TIMESTAMP(6),
    requeued_by VARCHAR(128),
    CONSTRAINT uk_outbox_import UNIQUE (event_type, receipt_id)
);
CREATE INDEX ix_outbox_due ON inventory_outbox(status, next_attempt_at, id);
CREATE INDEX ix_outbox_lease ON inventory_outbox(status, lease_until, id);
CREATE INDEX ix_outbox_sent ON inventory_outbox(status, sent_at, id);
