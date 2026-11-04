CREATE TABLE receipt_idempotency (
 user_id INT NOT NULL,
 operation VARCHAR(6) NOT NULL,
 idempotency_key VARCHAR(36) NOT NULL,
 request_hash VARCHAR(64) NOT NULL,
 hash_version INT NOT NULL,
 response_json TEXT NULL,
 import_receipt_id INT NULL,
 export_receipt_id INT NULL,
 created_at TIMESTAMP(6) NOT NULL,
 completed_at TIMESTAMP(6) NULL,
 expires_at TIMESTAMP(6) NOT NULL,
 PRIMARY KEY (user_id, operation, idempotency_key),
 FOREIGN KEY (import_receipt_id) REFERENCES import_receipts(id),
 FOREIGN KEY (export_receipt_id) REFERENCES export_receipts(id),
 CHECK (operation IN ('IMPORT', 'EXPORT')),
 CHECK ((response_json IS NULL AND import_receipt_id IS NULL AND export_receipt_id IS NULL) OR
   (response_json IS NOT NULL AND completed_at IS NOT NULL AND
    ((operation = 'IMPORT' AND import_receipt_id IS NOT NULL AND export_receipt_id IS NULL) OR
     (operation = 'EXPORT' AND export_receipt_id IS NOT NULL AND import_receipt_id IS NULL))))
);
CREATE INDEX ix_receipt_idempotency_expiry ON receipt_idempotency(expires_at);
