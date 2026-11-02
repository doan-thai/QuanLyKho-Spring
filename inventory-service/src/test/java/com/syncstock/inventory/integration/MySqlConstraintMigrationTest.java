package com.syncstock.inventory.integration;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class MySqlConstraintMigrationTest {
    @Container
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.33");
    private JdbcTemplate jdbc;

    private Flyway flyway(String target) {
        return Flyway.configure().dataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword())
                .locations("classpath:db/migration").target(target).cleanDisabled(false).load();
    }

    @BeforeEach
    void baseline() {
        flyway("1").clean();
        flyway("1").migrate();
        jdbc = new JdbcTemplate(new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword()));
        jdbc.update("INSERT INTO products(category,min_stock,name,stock,unit) VALUES ('test',0,'legacy',10,'item')");
    }

    @Test
    void snapshotMigrationPreservesLegacyReceiptWithoutInventingHistoricalName() {
        jdbc.update("INSERT INTO import_receipts(code,import_date,supplier_id) VALUES ('OLD-RECEIPT',NOW(),7)");
        flyway("latest").migrate();
        assertEquals(7, jdbc.queryForObject("SELECT supplier_id FROM import_receipts WHERE code='OLD-RECEIPT'", Integer.class));
        assertNull(jdbc.queryForObject("SELECT supplier_name_snapshot FROM import_receipts WHERE code='OLD-RECEIPT'", String.class));
    }

    @Test
    void constraintsRejectNegativeStockAndDuplicateCodesAndKeepLegacyData() {
        flyway("latest").migrate();
        var rejectedStock = assertThrows(org.springframework.jdbc.UncategorizedSQLException.class,
                () -> jdbc.update("UPDATE products SET stock=-1"));
        assertEquals(3819, rejectedStock.getSQLException().getErrorCode());
        assertTrue(rejectedStock.getSQLException().getMessage().contains("ck_products_stock_nonnegative"));
        assertEquals(10, jdbc.queryForObject("SELECT stock FROM products", Integer.class));
        for (String type : new String[]{"import", "export"}) {
            jdbc.update("INSERT INTO " + type + "_receipts(code," + type + "_date) VALUES ('LEGACY',NOW())");
            assertThrows(org.springframework.dao.DuplicateKeyException.class,
                    () -> jdbc.update("INSERT INTO " + type + "_receipts(code," + type + "_date) VALUES ('legacy',NOW())"));
        }
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(DISTINCT index_name) FROM information_schema.statistics "
                + "WHERE table_schema=DATABASE() AND table_name='stock_transactions' AND index_name LIKE 'ix_stock_transactions_%'", Integer.class));
        assertEquals("product_id", jdbc.queryForObject("SELECT GROUP_CONCAT(column_name ORDER BY seq_in_index) "
                + "FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='stock_transactions' "
                + "AND index_name='ix_stock_transactions_product'", String.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"negative", "import", "export"})
    void preflightRejectsInvalidLegacyDataBeforeAnyConstraintIsAdded(String violation) {
        if (violation.equals("negative")) {
            jdbc.update("UPDATE products SET stock=-2");
        } else {
            jdbc.update("INSERT INTO " + violation + "_receipts(code," + violation + "_date) VALUES ('dup',NOW()),('DUP',NOW())");
        }
        FlywayException error = assertThrows(FlywayException.class, () -> flyway("latest").migrate());
        assertTrue(rootMessage(error).contains("Preflight query:"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.table_constraints "
                + "WHERE constraint_schema=DATABASE() AND constraint_name IN "
                + "('ck_products_stock_nonnegative','uk_import_receipts_code','uk_export_receipts_code')", Integer.class));
        if (violation.equals("negative")) {
            assertEquals(-2, jdbc.queryForObject("SELECT stock FROM products", Integer.class));
        } else {
            assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM " + violation + "_receipts", Integer.class));
        }
    }

    @Test
    void skuBackfillKeepsSameNameProductsSeparateAndEnforcesCanonicalUniqueSku() {
        jdbc.update("INSERT INTO products(category,min_stock,name,stock,unit) VALUES ('test',0,'legacy',20,'item')");
        flyway("latest").migrate();
        var rows = jdbc.queryForList("SELECT id,sku,stock FROM products ORDER BY id");
        assertEquals(2, rows.size());
        for (var row : rows) assertEquals("SP-" + row.get("id"), row.get("sku"));
        assertEquals(30, jdbc.queryForObject("SELECT SUM(stock) FROM products", Integer.class));
        jdbc.update("INSERT INTO products(sku,category,min_stock,name,stock,unit) VALUES ('ABC-1','test',0,'legacy',0,'item')");
        assertThrows(org.springframework.dao.DuplicateKeyException.class, () -> jdbc.update(
                "INSERT INTO products(sku,category,min_stock,name,stock,unit) VALUES ('ABC-1','test',0,'legacy',0,'item')"));
        assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update(
                "INSERT INTO products(sku,category,min_stock,name,stock,unit) VALUES ('abc-1','test',0,'legacy',0,'item')"));
        for (String invalid : new String[]{"", "A B", "ABC ", "ABC\n", "é", "-ABC"}) {
            assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update(
                    "INSERT INTO products(sku,category,min_stock,name,stock,unit) VALUES (?,'test',0,'legacy',0,'item')", invalid));
        }
        assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update(
                "INSERT INTO products(category,min_stock,name,stock,unit) VALUES ('test',0,'legacy',0,'item')"));
    }

    @Test
    void refusesExistingSkuColumnWithoutOverwritingItsData() {
        flyway("5").migrate();
        jdbc.execute("ALTER TABLE products ADD COLUMN sku VARCHAR(64)");
        jdbc.update("UPDATE products SET sku='EXISTING'");
        assertThrows(FlywayException.class, () -> flyway("latest").migrate());
        assertEquals("EXISTING", jdbc.queryForObject("SELECT sku FROM products", String.class));
    }

    @Test
    void concurrentWritersCannotInsertTheSameSku() throws Exception {
        flyway("latest").migrate();
        var barrier = new java.util.concurrent.CyclicBarrier(2);
        try (var workers = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Boolean> insert = () -> {
                barrier.await(10, java.util.concurrent.TimeUnit.SECONDS);
                try {
                    jdbc.update("INSERT INTO products(sku,category,min_stock,name,stock,unit) VALUES ('RACE-SKU','test',0,'same',0,'item')");
                    return true;
                } catch (org.springframework.dao.DuplicateKeyException expected) {
                    return false;
                }
            };
            var first = workers.submit(insert);
            var second = workers.submit(insert);
            int inserted = (first.get(30, java.util.concurrent.TimeUnit.SECONDS) ? 1 : 0)
                    + (second.get(30, java.util.concurrent.TimeUnit.SECONDS) ? 1 : 0);
            assertEquals(1, inserted);
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM products WHERE sku='RACE-SKU'", Integer.class));
        }
    }

    private String rootMessage(Throwable error) {
        while (error.getCause() != null) error = error.getCause();
        return error.getMessage();
    }
}
