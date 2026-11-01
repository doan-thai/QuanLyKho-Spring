# Import event outbox

No new dependency is required. Flyway V4 adds `inventory_outbox`; do not edit applied migrations.
The receipt, stock, history, idempotency response and outbox row commit together. The BEFORE_COMMIT
listener requires the existing transaction; serialization or DB errors roll it back. Broker access
occurs only in the worker. Imports without a supplier do not create events.

The existing JSON fields/date format, Jackson type header, exchange, queue and routing key are unchanged.
Messages are persistent. Correlated publisher ACK with no mandatory return is required for SENT.
NACK, return, timeout and connection errors retry. ACK proves broker acceptance, not consumer completion.
This provides at-least-once delivery: retain supplier `processed_events` deduplication keys while replay
is possible. No historical reconstruction of events lost before V4 is performed.

## Worker and observation

Defaults: poll every 1s, up to 20 records per poll, at most 10 sends/s per instance; confirm timeout 5s,
claim lease 180s, 20 attempts, exponential retry cap 15 minutes with jitter (minimum 5s).
Configure using `outbox.*` in application.yml. `outbox.enabled=false` pauses polling/cleanup.
Aggregate throughput is the per-instance rate multiplied by active replicas.

MySQL 8.0 `FOR UPDATE SKIP LOCKED` claims one record in a short transaction. Sending occurs outside
the DB transaction. A unique claim token fences all status updates, including late callbacks/recovery.
Expired leases can be reclaimed; a crash on the last attempt moves to FAILED after lease expiry.
Confirm timeouts are ambiguous and intentionally permit duplicate delivery.

The outbox health contributor reports backlog, failed count and oldest outstanding creation timestamp.
Polling/retry logs contain IDs, attempt counts and error categories, not payloads or connection secrets.
Inspect status with a read-only query, for example:

```sql
SELECT status, COUNT(*) AS records, MIN(created_at) AS oldest, MAX(attempts) AS max_attempts
FROM inventory_outbox GROUP BY status;
SELECT id, receipt_id, status, attempts, next_attempt_at, lease_until, last_error
FROM inventory_outbox WHERE status = 'FAILED' ORDER BY id LIMIT 100;
```

Alert on FAILED, growing backlog and excessive oldest-event age. SENT rows are deleted after 30 days,
at most 500 per hourly cleanup. PENDING, PROCESSING and FAILED are never deleted automatically.

## Requeue a failed record

First fix the reported broker/routing/configuration fault. Use a controlled DB session and a transaction;
record the approved operator identity using a bound parameter. Do not edit payload, receipt ID or route.
Only FAILED records may be requeued. Preserve the row's previous attempt count/error in the operation's
audit record before resetting the retry budget. `requeued_at/requeued_by` retain the latest operation.

```sql
START TRANSACTION;
SELECT id, receipt_id, attempts, last_error FROM inventory_outbox WHERE id = ? AND status = 'FAILED' FOR UPDATE;
UPDATE inventory_outbox
SET status = 'PENDING', attempts = 0, next_attempt_at = CURRENT_TIMESTAMP(6),
    claim_token = NULL, lease_until = NULL, requeued_at = CURRENT_TIMESTAMP(6), requeued_by = ?
WHERE id = ? AND status = 'FAILED';
COMMIT;
```

Do not replay SENT records through this operation. Check supplier deduplication retention before any
exceptional historical replay. Confirm the deployed MySQL version supports SKIP LOCKED before rollout.

## Specification changes required

SPEC.md sections 1, 2.4, 2.5 and 3 should describe the schema/retention, atomic persistence,
at-least-once delivery, confirms/returns, consumer deduplication, operations and the three regression
scenarios. Both repeated inventory sections currently name topology differently from source code;
the actual names remain `syncstock.inventory.exchange`, `inventory.import.completed`,
`syncstock.supplier.import.queue`.

The three new integration tests require Docker, fail when it is unavailable, and cover receipt rollback,
broker recovery plus publisher lease replay, and the existing supplier consumer receiving the same
confirmed payload from a replacement publisher. Supplier production code is unchanged; concurrent
duplicate processing by multiple supplier instances remains a separate prerequisite to verify.
