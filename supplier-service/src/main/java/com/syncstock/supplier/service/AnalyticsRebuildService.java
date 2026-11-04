package com.syncstock.supplier.service;

import com.syncstock.common.time.BusinessTime;
import com.syncstock.supplier.client.InventoryAnalyticsClient;
import com.syncstock.supplier.dto.ImportAnalyticsSnapshot;
import com.syncstock.supplier.repository.ProcessedEventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;

import static org.springframework.http.HttpStatus.CONFLICT;

/** Offline replacement, never an additive backfill into existing totals. */
@Service
@RequiredArgsConstructor
public class AnalyticsRebuildService {
    private final JdbcTemplate jdbc;
    private final InventoryAnalyticsClient inventory;
    private final ProcessedEventRepository processedEvents;

    @Value("${supplier.analytics.rebuild-enabled:false}")
    private boolean rebuildEnabled;

    public record Result(LocalDateTime sourceAsOf, int receiptCount, int missingReceipts,
                         int unexpectedReceipts, int conflictingReceipts, int mismatchedSuppliers) {}
    private record Totals(int count, BigDecimal value, LocalDateTime last) {}

    @Transactional
    public Result reconcile(String token, boolean writesPaused) {
        requireMaintenance(writesPaused);
        processedEvents.lockAnalyticsForRebuild();
        jdbc.queryForList("SELECT id FROM suppliers ORDER BY id FOR UPDATE", Integer.class);
        var snapshot = inventory.getSnapshot(token);
        return compare(snapshot, validate(snapshot));
    }

    @Transactional
    public Result rebuild(String token, boolean writesPaused) {
        requireMaintenance(writesPaused);
        processedEvents.lockAnalyticsForRebuild();
        jdbc.queryForList("SELECT id FROM suppliers ORDER BY id FOR UPDATE", Integer.class);
        var snapshot = inventory.getSnapshot(token);
        var expected = validate(snapshot);
        var result = compare(snapshot, expected);
        if (result.unexpectedReceipts() > 0) {
            throw invalid("Local receipts absent from inventory; restore or reconcile missing source history before replacement");
        }

        jdbc.update("DELETE FROM supplier_import_stage");
        jdbc.update("DELETE FROM supplier_analytics_stage");
        for (var receipt : snapshot.receipts()) {
            jdbc.update("INSERT INTO supplier_import_stage (receipt_id,supplier_id,total_import_amount,import_date) VALUES (?,?,?,?)",
                    receipt.receiptId(), receipt.supplierId(), receipt.totalImportAmount(), receipt.importDate());
        }
        for (var entry : expected.entrySet()) {
            var total = entry.getValue();
            jdbc.update("INSERT INTO supplier_analytics_stage (supplier_id,total_transactions,total_import_value,last_transaction_at) VALUES (?,?,?,?)",
                    entry.getKey(), total.count(), total.value(), total.last());
        }
        // Stage constraints and reconciliation must succeed before touching the live generation.
        Integer staged = jdbc.queryForObject("SELECT COUNT(*) FROM supplier_import_stage", Integer.class);
        if (staged == null || staged != snapshot.receipts().size()) throw invalid("Incomplete stage");
        var stagedTotals = jdbc.query("SELECT supplier_id,COUNT(*),SUM(total_import_amount),MAX(import_date) " +
                        "FROM supplier_import_stage GROUP BY supplier_id",
                (rs, n) -> Map.entry(rs.getInt(1), new Totals(rs.getInt(2), rs.getBigDecimal(3), rs.getTimestamp(4).toLocalDateTime())));
        for (var entry : stagedTotals) {
            var total = expected.get(entry.getKey());
            if (total == null || total.count() != entry.getValue().count()
                    || total.value().compareTo(entry.getValue().value()) != 0
                    || !Objects.equals(total.last(), entry.getValue().last())) throw invalid("Stage totals disagree with source");
        }

        jdbc.update("DELETE FROM supplier_analytics_previous");
        jdbc.update("INSERT INTO supplier_analytics_previous SELECT id,total_transactions,total_import_value,reliability_score,last_transaction_at FROM suppliers");
        jdbc.update("DELETE FROM supplier_import_previous");
        jdbc.update("INSERT INTO supplier_import_previous SELECT * FROM supplier_import_contributions");
        jdbc.update("DELETE FROM supplier_processed_previous");
        jdbc.update("INSERT INTO supplier_processed_previous SELECT * FROM processed_events");

        jdbc.update("DELETE FROM supplier_import_contributions");
        jdbc.update("INSERT INTO supplier_import_contributions SELECT * FROM supplier_import_stage");
        jdbc.update("DELETE FROM processed_events");
        jdbc.update("INSERT INTO processed_events (receipt_id,processed_at) SELECT receipt_id,? FROM supplier_import_stage", BusinessTime.now());
        var asOf = BusinessTime.now();
        for (var entry : expected.entrySet()) {
            var total = entry.getValue();
            Boolean active = jdbc.queryForObject("SELECT is_active FROM suppliers WHERE id=?", Boolean.class, entry.getKey());
            jdbc.update("UPDATE suppliers SET total_transactions=?,total_import_value=?,last_transaction_at=?,reliability_score=? WHERE id=?",
                    total.count(), total.value(), total.last(),
                    ReliabilityScore.calculate(active, total.count(), total.value(), total.last(), asOf), entry.getKey());
        }
        // InnoDB commits totals, per-receipt contributions and deduplication markers together.
        return result;
    }

    private void requireMaintenance(boolean writesPaused) {
        if (!rebuildEnabled || !writesPaused) {
            throw invalid("Enable supplier.analytics.rebuild-enabled and confirm inventory/supplier writes are paused");
        }
    }

    private Map<Integer, Totals> validate(ImportAnalyticsSnapshot snapshot) {
        if (snapshot == null || snapshot.asOf() == null || snapshot.receipts() == null) throw invalid("Incomplete snapshot");
        Map<Integer, Totals> totals = new HashMap<>();
        jdbc.queryForList("SELECT id FROM suppliers", Integer.class)
                .forEach(id -> totals.put(id, new Totals(0, BigDecimal.ZERO, null)));
        var ids = new HashSet<Integer>();
        for (var r : snapshot.receipts()) {
            if (r == null || r.receiptId() == null || r.receiptId() <= 0 || !ids.add(r.receiptId())
                    || r.supplierId() == null || !totals.containsKey(r.supplierId())
                    || r.totalImportAmount() == null || r.totalImportAmount().signum() < 0
                    || r.totalImportAmount().stripTrailingZeros().scale() > 2
                    || r.importDate() == null || r.importDate().isAfter(snapshot.asOf())) {
                throw invalid("Invalid, duplicate or orphan receipt; reconcile source first");
            }
            var old = totals.get(r.supplierId());
            BigDecimal value = old.value().add(r.totalImportAmount());
            if (value.compareTo(new BigDecimal("9999999999999999.99")) > 0) throw invalid("Aggregate exceeds storage capacity");
            totals.put(r.supplierId(), new Totals(Math.addExact(old.count(), 1), value,
                    old.last() == null || r.importDate().isAfter(old.last()) ? r.importDate() : old.last()));
        }
        return totals;
    }

    private Result compare(ImportAnalyticsSnapshot snapshot, Map<Integer, Totals> totals) {
        Map<Integer, ImportAnalyticsSnapshot.Receipt> actual = new HashMap<>();
        jdbc.query("SELECT receipt_id,supplier_id,total_import_amount,import_date FROM supplier_import_contributions",
                (org.springframework.jdbc.core.RowCallbackHandler) rs -> actual.put(rs.getInt(1),
                        new ImportAnalyticsSnapshot.Receipt(rs.getInt(1), rs.getInt(2), rs.getBigDecimal(3), rs.getTimestamp(4).toLocalDateTime())));
        var markers = new HashSet<>(jdbc.queryForList("SELECT receipt_id FROM processed_events", Integer.class));
        int missing = 0, conflicts = 0;
        for (var r : snapshot.receipts()) {
            var existing = actual.remove(r.receiptId());
            boolean marked = markers.remove(r.receiptId());
            if (existing == null || !marked) missing++;
            if (existing != null && (!Objects.equals(existing.supplierId(), r.supplierId())
                    || existing.totalImportAmount().compareTo(r.totalImportAmount()) != 0
                    || !existing.importDate().equals(r.importDate()))) conflicts++;
        }
        var unexpected = new HashSet<>(actual.keySet());
        unexpected.addAll(markers);
        int mismatches = jdbc.query("SELECT id,total_transactions,total_import_value,last_transaction_at FROM suppliers",
                (rs, n) -> {
                    var expected = totals.get(rs.getInt(1));
                    var timestamp = rs.getTimestamp(4);
                    return expected.count() != rs.getInt(2) || expected.value().compareTo(rs.getBigDecimal(3)) != 0
                            || !Objects.equals(expected.last(), timestamp == null ? null : timestamp.toLocalDateTime());
                }).stream().mapToInt(different -> different ? 1 : 0).sum();
        return new Result(snapshot.asOf(), snapshot.receipts().size(), missing, unexpected.size(), conflicts, mismatches);
    }

    private ResponseStatusException invalid(String message) {
        return new ResponseStatusException(CONFLICT, message);
    }
}
