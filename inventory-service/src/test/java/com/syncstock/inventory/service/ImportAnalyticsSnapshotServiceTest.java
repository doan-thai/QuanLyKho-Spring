package com.syncstock.inventory.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ImportAnalyticsSnapshotServiceTest {
    private JdbcTemplate jdbc;
    private ImportAnalyticsSnapshotService service;
    private final LocalDateTime date = LocalDateTime.of(2026, 1, 1, 0, 0, 0, 123000000);

    @BeforeEach
    void setup() {
        var ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(ds);
        jdbc.execute("CREATE TABLE import_receipts (id INT PRIMARY KEY,supplier_id INT,import_date TIMESTAMP(6))");
        jdbc.execute("CREATE TABLE stock_transactions (id INT PRIMARY KEY,supplier_id INT,transaction_type VARCHAR(20),transaction_date TIMESTAMP(6),quantity INT,unit_price DECIMAL(18,2),note VARCHAR(500))");
        jdbc.execute("CREATE TABLE inventory_outbox (receipt_id INT,event_type VARCHAR(50),payload TEXT)");
        service = new ImportAnalyticsSnapshotService(jdbc, new ObjectMapper().findAndRegisterModules());
    }

    private void receipt(int id, Integer supplier) {
        jdbc.update("INSERT INTO import_receipts VALUES (?,?,?)", id, supplier, date);
    }

    private void line(int id, int receipt, Integer supplier, String type, String note) {
        jdbc.update("INSERT INTO stock_transactions VALUES (?,?,?,?,?,?,?)", id, supplier, type, date, 2, new BigDecimal("10.50"),
                note == null ? "Nhập theo phiếu " + receipt : note);
    }

    @Test
    void completeSnapshotCountsReceiptsRatherThanLinesBeyondHistoryLimitAndIgnoresExports() {
        for (int id = 1; id <= 1001; id++) {
            receipt(id, 7);
            line(id, id, 7, "IMPORT", null);
        }
        line(2000, 1, 7, "IMPORT", "Nhập theo phiếu 1 - ghi chú\nnhiều dòng");
        line(2001, 1, 7, "IMPORT", null);
        line(2002, 1, 7, "EXPORT", "Xuất kho");
        receipt(1002, null);
        line(2003, 1002, null, "IMPORT", null);
        var snapshot = service.snapshot();
        assertNotNull(snapshot.asOf());
        assertEquals(1001, snapshot.receipts().size());
        var first = snapshot.receipts().getFirst();
        assertEquals(1, first.receiptId());
        assertEquals(7, first.supplierId());
        assertEquals(new BigDecimal("63.00"), first.totalImportAmount());
        assertEquals(date.withNano(0), first.importDate());
        assertEquals(snapshot.receipts(), service.snapshot().receipts());
    }

    @Test
    void ambiguousOrOrphanLegacyLinesPreventPartialRebuild() {
        receipt(1, 7);
        line(1, 1, 7, "IMPORT", "legacy note with no receipt");
        assertThrows(ResponseStatusException.class, service::snapshot);
        jdbc.update("UPDATE stock_transactions SET note='Nhập theo phiếu 99'");
        assertThrows(ResponseStatusException.class, service::snapshot);
        jdbc.update("UPDATE stock_transactions SET note='Nhập theo phiếu 1',supplier_id=8");
        assertThrows(ResponseStatusException.class, service::snapshot);
        jdbc.update("UPDATE stock_transactions SET supplier_id=7,transaction_date=?", date.plusSeconds(1));
        assertThrows(ResponseStatusException.class, service::snapshot);
    }

    @Test
    void missingLinesAndInvalidQuantitiesAreRejected() {
        receipt(1, 7);
        assertThrows(ResponseStatusException.class, service::snapshot);
        line(1, 1, 7, "IMPORT", null);
        jdbc.update("UPDATE stock_transactions SET quantity=0");
        assertThrows(ResponseStatusException.class, service::snapshot);
    }

    @Test
    void storedMoneyMustMatchReplayableOutboxEvent() {
        receipt(1, 7);
        line(1, 1, 7, "IMPORT", null);
        jdbc.update("INSERT INTO inventory_outbox VALUES (1,'IMPORT_COMPLETED',?)", """
                {"receiptId":1,"supplierId":7,"totalImportAmount":21.00,"importDate":"2026-01-01T00:00:00"}
                """);
        assertEquals(new BigDecimal("21.00"), service.snapshot().receipts().getFirst().totalImportAmount());
        jdbc.update("UPDATE inventory_outbox SET payload=?", """
                {"receiptId":1,"supplierId":7,"totalImportAmount":21.01,"importDate":"2026-01-01T00:00:00"}
                """);
        assertThrows(ResponseStatusException.class, service::snapshot);
        jdbc.update("UPDATE inventory_outbox SET payload='invalid-json'");
        assertThrows(ResponseStatusException.class, service::snapshot);
    }
}
