package com.syncstock.inventory.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

abstract class ReceiptLineMigrationContract {
    protected abstract DataSource dataSource();
    private DataSource source;
    private JdbcTemplate jdbc;

    private Flyway flyway(String target) {
        return Flyway.configure().dataSource(source).locations("classpath:db/migration")
                .target(target).cleanDisabled(false).load();
    }

    @BeforeEach
    void prepareLegacySchema() {
        source = dataSource();
        flyway("6").clean();
        flyway("6").migrate();
        jdbc = new JdbcTemplate(source);
        jdbc.update("INSERT INTO import_receipts(id,code,supplier_id,import_date,note) "
                + "VALUES (11,'IN-11',7,'2026-01-02 03:04:05.123456','batch')");
        jdbc.update("INSERT INTO export_receipts(id,code,export_date,reason) "
                + "VALUES (11,'OUT-11','2026-01-02 03:04:05.123456','sale'),"
                + "(12,'OUT-12','2026-01-02 03:04:05.123456','Xuất kho')");
    }

    private void legacyLine(int id, String type, Integer supplier, String note, String date) {
        jdbc.update("INSERT INTO stock_transactions(id,product_id,transaction_type,quantity,unit_price,"
                + "supplier_id,transaction_date,note) VALUES (?,5,?,2,3.50,?,?,?)", id, type, supplier, date, note);
    }

    @Test
    void backfillLinksOnlyConsistentLinesAndPreservesEveryHistoricalValue() {
        String date = "2026-01-02 03:04:05.123456";
        legacyLine(20, "IMPORT", 7, "Nhập theo phiếu 11 - batch", date);
        legacyLine(10, "IMPORT", 7, "Nhập theo phiếu 11 - batch", date);
        legacyLine(30, "EXPORT", null, "Xuất theo phiếu 11 - sale", date);
        legacyLine(31, "EXPORT", null, "Xuất theo phiếu 12", date);
        legacyLine(40, "IMPORT", 7, "Nhập theo phiếu 999 - batch", date);
        legacyLine(41, "IMPORT", 8, "Nhập theo phiếu 11 - batch", date);
        legacyLine(42, "IMPORT", 7, "Nhập theo phiếu 11 - batch", "2026-01-02 03:04:05.123455");
        legacyLine(43, "IMPORT", 7, "Nhập theo phiếu 11 - different", date);
        legacyLine(44, "EXPORT", null, "Nhập theo phiếu 11 - sale", date);
        legacyLine(45, "IMPORT", 7, "Nhập theo phiếu 999999999999999999999 - batch", date);
        legacyLine(46, "IMPORT", 7, null, date);
        legacyLine(47, "EXPORT", 7, "Xuất theo phiếu 11 - sale", date);
        String original = "SELECT id,product_id,transaction_type,quantity,unit_price,supplier_id,transaction_date,note "
                + "FROM stock_transactions ORDER BY id";
        var before = jdbc.queryForList(original);
        flyway("latest").migrate();
        assertEquals(before, jdbc.queryForList(original));
        assertEquals(List.of(1, 2), jdbc.queryForList("SELECT line_number FROM stock_transactions "
                + "WHERE import_receipt_id=11 ORDER BY id", Integer.class));
        assertEquals(11, jdbc.queryForObject("SELECT export_receipt_id FROM stock_transactions WHERE id=30", Integer.class));
        assertEquals(12, jdbc.queryForObject("SELECT export_receipt_id FROM stock_transactions WHERE id=31", Integer.class));
        assertEquals(8, jdbc.queryForObject("SELECT COUNT(*) FROM stock_transactions WHERE import_receipt_id IS NULL "
                + "AND export_receipt_id IS NULL AND line_number IS NULL", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM import_receipts", Integer.class));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM export_receipts", Integer.class));
    }

    private void linkedLine(String type, Integer inward, Integer outward, Integer ordinal) {
        jdbc.update("INSERT INTO stock_transactions(product_id,transaction_type,quantity,unit_price,transaction_date,"
                + "import_receipt_id,export_receipt_id,line_number) VALUES (5,?,1,0,'2026-01-02 03:04:05',?,?,?)",
                type, inward, outward, ordinal);
    }

    @Test
    void foreignKeysAndLineUniquenessProtectBothReceiptTypesAndRestrictDeletion() {
        flyway("latest").migrate();
        linkedLine("IMPORT", 11, null, 1);
        linkedLine("EXPORT", null, 11, 1);
        for (String type : List.of("IMPORT", "EXPORT")) {
            boolean imports = type.equals("IMPORT");
            assertThrows(org.springframework.dao.DataAccessException.class,
                    () -> linkedLine(type, imports ? 11 : null, imports ? null : 11, 1));
            assertThrows(org.springframework.dao.DataAccessException.class,
                    () -> linkedLine(type, imports ? 999 : null, imports ? null : 999, 2));
            assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update(
                    "DELETE FROM " + (imports ? "import" : "export") + "_receipts WHERE id=11"));
        }
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM stock_transactions", Integer.class));
    }

    @Test
    void checkRejectsPartialWrongTypeAndDoubleLinksButRetainsUnresolvedLegacyLines() {
        flyway("latest").migrate();
        linkedLine("IMPORT", null, null, null);
        for (Integer ordinal : new Integer[]{null, 0, -1}) {
            assertThrows(org.springframework.dao.DataAccessException.class, () -> linkedLine("IMPORT", 11, null, ordinal));
            assertThrows(org.springframework.dao.DataAccessException.class, () -> linkedLine("EXPORT", null, 11, ordinal));
        }
        assertThrows(org.springframework.dao.DataAccessException.class, () -> linkedLine("EXPORT", 11, null, 1));
        assertThrows(org.springframework.dao.DataAccessException.class, () -> linkedLine("IMPORT", null, 11, 1));
        assertThrows(org.springframework.dao.DataAccessException.class, () -> linkedLine("IMPORT", 11, 11, 1));
        assertThrows(org.springframework.dao.DataAccessException.class, () -> linkedLine("IMPORT", null, null, 1));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM stock_transactions", Integer.class));
    }

    @Test
    void unexpectedExistingLinkColumnIsRejectedWithoutOverwritingData() {
        jdbc.execute("ALTER TABLE stock_transactions ADD COLUMN import_receipt_id INT");
        legacyLine(1, "IMPORT", 7, "Nhập theo phiếu 11 - batch", "2026-01-02 03:04:05.123456");
        jdbc.update("UPDATE stock_transactions SET import_receipt_id=123");
        assertThrows(org.flywaydb.core.api.FlywayException.class, () -> flyway("latest").migrate());
        assertEquals(123, jdbc.queryForObject("SELECT import_receipt_id FROM stock_transactions", Integer.class));
    }
}
