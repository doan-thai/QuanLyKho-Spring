-- Nullable for legacy receipts: today's supplier name is not a historical snapshot.
ALTER TABLE import_receipts ADD COLUMN supplier_name_snapshot VARCHAR(200) NULL;
