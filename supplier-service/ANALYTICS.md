# Supplier analytics and offline rebuild

## Contract (SPEC.md: supplier analytics)

Inventory's committed import receipts and their stored import lines are the sole
business source. Supplier totals are an eventually consistent projection of those
receipts, updated by events and repaired from a complete inventory snapshot.
`GET /api/supplier/analytics` retains its response JSON and `limit` parameter;
`limit` no longer truncates the data. It reads the persisted projection without
calling inventory. `totalTransactions` counts distinct import receipt IDs, never
line items. `totalImportValue` sums the stored line price times quantity once per
receipt. Supplier-less imports do not contribute. `lastTransactionAt` is the maximum
receipt date. The period is the full retained history through the latest completed
rebuild, plus successfully consumed receipts since then. Missing/delayed events can
make the projection stale until reconciliation/rebuild; no delivery-time freshness
guarantee is claimed.

`reliabilityScore` in the analytics response is computed at read time with one
`asOf` for the response, using BusinessTime (Asia/Ho_Chi_Minh). Activity is
min(50, receiptCount * 2); value is min(30, totalValue / 100000000 * 30).
Recency is 20 for age <=30 days, 12 for age <=90 days, otherwise 6; age is
max(0, elapsed whole seconds / 86400.0). Multiply by 0.5 for inactive suppliers,
clamp to 0..100 and round HALF_UP to two decimals. No receipts means 50 active / 25
inactive, with a null last date. The existing DB score column remains a cache for
compatibility; it is not the source of the analytics response score.

## Maintenance procedure (SPEC.md: recovery and reconciliation)

This code does not automatically pause inventory writes or run a production rebuild.
An operator must establish the maintenance window before using these Admin-only APIs:

1. Back up supplier totals, processed markers and contribution tables together.
   Retain an external backup of the pre-maintenance generation, especially if
   rebuilding repeatedly (the built-in previous tables retain only the last generation).
2. Block new inventory import requests on **all** replicas, drain in-flight import
   transactions, and block supplier create/update/delete. Stop supplier Rabbit
   listeners on all replicas (`spring.rabbitmq.listener.simple.auto-startup=false`
   on restart) and wait for in-flight handlers to finish. Preserve queues and outbox;
   do not purge messages, reset databases or alter stock.
3. Enable `supplier.analytics.rebuild-enabled=true` only on the maintenance instance.
   Use an Admin Authorization header. Call
   `POST /api/supplier/analytics/reconcile?writesPaused=true` to report
   `sourceAsOf`, receipt count, missing/unexpected/conflicting receipts and mismatched
   supplier totals. Reconciliation makes no data changes. The flag and acknowledgement
   are required for both operations; the acknowledgement is the operator's assertion,
   not automatic verification that remote traffic is blocked.
4. Inventory's Admin-only `GET /api/inventory/analytics/import-snapshot` reads every
   receipt and IMPORT line in one REPEATABLE_READ transaction, without history's
   page/limit cap. Existing data has no structured receipt-to-line foreign key:
   recovery accepts only the exact generated note prefix `Nhập theo phiếu <id>`
   (optionally ` - <note>`) and verifies receipt existence, supplier and stored date.
   It rejects missing lines, malformed/orphan links, invalid amounts, future supplier
   receipts and discrepancies with retained outbox payloads. It never guesses a
   receipt from timestamps alone. Analytics dates use second precision to match
   the existing event JSON contract; stored business timestamps are unchanged.
   `sourceAsOf` is the snapshot request's business time, not a commit cursor or a
   promise that concurrent writers have stopped; maintenance must establish that boundary.
5. Resolve every rejected record from trustworthy inventory records/backups before
   proceeding. Missing suppliers, unreadable legacy notes or inconsistent historical
   price rounding block the entire rebuild. Do not invent missing history, alter
   totals to pass validation, or replay an import business operation. If evidence is
   unavailable, leave the current generation intact and report the unrecoverable range.
   Local contribution/marker IDs absent from the source also block replacement:
   investigate/restore the missing source history before removing any old receipt.
6. Call `POST /api/supplier/analytics/rebuild?writesPaused=true`. Under a shared DB
   gate also acquired by consumers, it builds receipt and aggregate stage tables from
   zero, checks their totals, saves the previous generation, then replaces live totals,
   contributions and processed markers in **one InnoDB transaction**. No runtime
   TRUNCATE/DDL and no addition of old totals. Supplier contact/status metadata is
   preserved. Any failure rolls back stage, backup and live changes together.
7. Reconcile again: all four difference counts must be zero. Rebuilding the same
   snapshot twice yields identical counts, values and last dates; scores may age if
   the current time crosses a scoring boundary. Processed timestamps are audit time,
   not a business total. A replay of an included receipt cannot increment totals again.
8. Ensure all supplier replicas run this migration-aware version. Disable the
   maintenance flag, restart listeners and restore writes. Monitor
   consumer errors/backlog. A duplicate with different contribution content is rejected
   for reconciliation rather than added. Legacy markers without contribution details
   retain their prior deduplication behavior until the first rebuild.

Run reconciliation periodically in a controlled maintenance window to detect missing
events even when no event arrives to signal the gap. Repair differences using the same
replacement rebuild. The contribution ledger permits receipt-level comparison;
the old total alone does not establish completeness.

For rollback **before writes/listeners resume**, restore totals (including cached
score), contributions and markers together from the external backup or the three
`*_previous` tables in one transaction while holding the analytics control row lock.
Keep current supplier metadata. After traffic resumes, do not blindly restore the old
generation: take a new snapshot and reconcile/rebuild so newer receipts are retained.

The complete snapshot is intentionally an offline operation, currently materialized
in memory. Size the maintenance instance and transaction timeout for the retained
history; a failed/oversized fetch must abort rather than fall back to partial history.

## Verification

Run `mvnw.cmd -pl supplier-service,inventory-service -am clean test`, then the same
module selection with `clean verify -B`. Docker is required for the MySQL rebuild
tests and existing MySQL/RabbitMQ integration tests. Regression coverage includes
multi-line receipts beyond the 1000-line history limit, replay/out-of-order events,
missing events, conflicting contributions, two identical rebuilds, transactional
rollback during promotion, maintenance guards and time-dependent score boundaries.

On Docker Desktop 29, the local test run uses `DOCKER_HOST` set to
`npipe:////./pipe/dockerDesktopLinuxEngine`, `DOCKER_API_VERSION=1.44`, and Maven
`-Dapi.version=1.44` for the existing docker-java client. These are process-local
test settings; no dependency upgrade or test suppression is needed.

## Files changed by this implementation

Supplier production files (paths relative to `supplier-service/`):

- `src/main/java/com/syncstock/supplier/client/InventoryAnalyticsClient.java`
- `src/main/java/com/syncstock/supplier/controller/AnalyticsRebuildController.java`
- `src/main/java/com/syncstock/supplier/dto/ImportAnalyticsSnapshot.java`
- `src/main/java/com/syncstock/supplier/messaging/ImportEventConsumer.java`
- `src/main/java/com/syncstock/supplier/repository/ProcessedEventRepository.java`
- `src/main/java/com/syncstock/supplier/service/AnalyticsRebuildService.java`
- `src/main/java/com/syncstock/supplier/service/ReliabilityScore.java`
- `src/main/java/com/syncstock/supplier/service/SupplierService.java`
- `src/main/resources/db/migration/V3__analytics_rebuild.sql`

Inventory read-only API files (paths relative to `inventory-service/`):

- `src/main/java/com/syncstock/inventory/controller/ImportAnalyticsController.java`
- `src/main/java/com/syncstock/inventory/dto/ImportAnalyticsSnapshot.java`
- `src/main/java/com/syncstock/inventory/service/ImportAnalyticsSnapshotService.java`

Tests (paths relative to the repository):

- `supplier-service/src/test/java/com/syncstock/supplier/FlywayMigrationTest.java`
- `supplier-service/src/test/java/com/syncstock/supplier/client/InventoryAnalyticsClientTest.java`
- `supplier-service/src/test/java/com/syncstock/supplier/controller/AnalyticsRebuildControllerTest.java`
- `supplier-service/src/test/java/com/syncstock/supplier/integration/AnalyticsRebuildIntegrationTest.java`
- `supplier-service/src/test/java/com/syncstock/supplier/integration/SupplierAggregationIntegrationTest.java`
- `supplier-service/src/test/java/com/syncstock/supplier/service/ReliabilityScoreTest.java`
- `supplier-service/src/test/java/com/syncstock/supplier/service/SupplierServiceTest.java`
- `supplier-service/src/test/java/com/syncstock/supplier/service/SupplierTimeTest.java`
- `inventory-service/src/test/java/com/syncstock/inventory/controller/ImportAnalyticsControllerTest.java`
- `inventory-service/src/test/java/com/syncstock/inventory/service/ImportAnalyticsSnapshotServiceTest.java`

Documentation: `supplier-service/ANALYTICS.md` (this file). Existing user changes in
the other three integration test files are excluded from the implementation commit.
