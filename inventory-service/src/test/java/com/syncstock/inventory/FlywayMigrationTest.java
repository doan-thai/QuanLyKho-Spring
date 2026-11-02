package com.syncstock.inventory;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.*;

class FlywayMigrationTest {

    @Test
    @DisplayName("Flyway executes V1__baseline.sql on clean schema and creates inventory tables")
    void testFlywayMigrationCleanDb() throws Exception {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:inventory_flyway_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        ds.setUser("sa");
        ds.setPassword("");

        Flyway flyway = Flyway.configure()
                .dataSource(ds)
                .locations("classpath:db/migration")
                .baselineOnMigrate(true)
                .baselineVersion("1")
                .cleanDisabled(false)
                .load();

        flyway.clean();
        MigrateResult result = flyway.migrate();
        assertTrue(result.success);
        assertEquals(6, result.migrationsExecuted);

        try (Connection conn = ds.getConnection();
             Statement stmt = conn.createStatement()) {
            assertTableExists(stmt, "categories");
            assertTableExists(stmt, "products");
            assertTableExists(stmt, "import_receipts");
            assertTableExists(stmt, "export_receipts");
            assertTableExists(stmt, "stock_transactions");
            assertTableExists(stmt, "receipt_idempotency");
            assertTableExists(stmt, "inventory_outbox");
        }
    }

    @Test
    @DisplayName("Flyway baselines the full legacy schema at V1 and applies V2 without losing data")
    void testFlywayBaselineOnMigrateExistingDb() throws Exception {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:inventory_baseline_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        ds.setUser("sa");
        ds.setPassword("");

        // Simulate the complete pre-Flyway V1 schema, with preserved legacy data.
        try (Connection conn = ds.getConnection();
             Statement stmt = conn.createStatement()) {
            try (var source = getClass().getResourceAsStream("/db/migration/V1__baseline.sql")) {
                String baseline = new String(source.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                for (String sql : baseline.split(";")) {
                    if (!sql.isBlank()) stmt.execute(sql);
                }
            }
            stmt.execute("INSERT INTO products(id,category,min_stock,name,stock,unit) VALUES (7,'C',0,'Same',3,'item'),(8,'C',0,'Same',4,'item')");
            stmt.execute("INSERT INTO categories (name) VALUES ('Điện tử')");
        }

        Flyway flyway = Flyway.configure()
                .dataSource(ds)
                .locations("classpath:db/migration")
                .baselineOnMigrate(true)
                .baselineVersion("1")
                .load();

        MigrateResult result = flyway.migrate();
        assertTrue(result.success);
        assertEquals(5, result.migrationsExecuted);
        try (var conn = ds.getConnection(); var stmt = conn.createStatement();
             var rows = stmt.executeQuery("SELECT id,sku,stock FROM products ORDER BY id")) {
            assertTrue(rows.next()); assertEquals(7, rows.getInt("id")); assertEquals("SP-7", rows.getString("sku")); assertEquals(3, rows.getInt("stock"));
            assertTrue(rows.next()); assertEquals(8, rows.getInt("id")); assertEquals("SP-8", rows.getString("sku")); assertEquals(4, rows.getInt("stock"));
            assertFalse(rows.next());
        }

        try (Connection conn = ds.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM categories")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
        }
    }

    private void assertTableExists(Statement stmt, String tableName) throws Exception {
        try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM " + tableName)) {
            assertTrue(rs.next());
            assertEquals(0, rs.getInt(1));
        }
    }
}

