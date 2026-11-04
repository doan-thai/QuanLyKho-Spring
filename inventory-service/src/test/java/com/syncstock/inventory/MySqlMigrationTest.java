package com.syncstock.inventory;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.*;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Real MySQL contract; Docker absence is a failure, never a skipped acceptance check. */
class MySqlMigrationTest {
    private static String container;
    private static String url;

    @BeforeAll static void start() throws Exception {
        // Only a new tmpfs-backed container; never attach a Compose volume or external URL.
        container = docker("run", "--rm", "-d", "--tmpfs", "/var/lib/mysql",
                "-e", "MYSQL_ALLOW_EMPTY_PASSWORD=yes", "-e", "MYSQL_DATABASE=migration_test",
                "-p", "127.0.0.1::3306", "mysql:8.0.33").trim();
        try {
            String port = docker("port", container, "3306/tcp").trim();
            url = "jdbc:mysql://127.0.0.1:" + port.substring(port.lastIndexOf(':') + 1)
                    + "/migration_test?allowPublicKeyRetrieval=true&useSSL=false&allowMultiQueries=true";
            long deadline = System.nanoTime() + Duration.ofSeconds(90).toNanos();
            while (true) {
                try (var ignored = connection()) { break; }
                catch (SQLException failure) {
                    if (System.nanoTime() > deadline) throw failure;
                    Thread.sleep(250);
                }
            }
        } catch (Exception failure) {
            stop();
            throw failure;
        }
    }

    @AfterAll static void stop() throws Exception {
        if (container != null) { docker("stop", container); container = null; }
    }

    private static String docker(String... arguments) throws Exception {
        var command = new ArrayList<String>();
        command.add("docker");
        command.addAll(List.of(arguments));
        // Redirect to a temporary file so a full pipe cannot deadlock image pulls.
        Path output = Files.createTempFile("migration-docker-", ".log");
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true)
                    .redirectOutput(output.toFile()).start();
            if (!process.waitFor(120, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IllegalStateException("Docker migration setup timed out");
            }
            if (process.exitValue() != 0) throw new IllegalStateException("Docker migration setup failed");
            return Files.readString(output, StandardCharsets.UTF_8);
        } finally { Files.deleteIfExists(output); }
    }

    private static Connection connection() throws SQLException {
        return DriverManager.getConnection(url, "root", "");
    }

    private Flyway flyway(boolean baseline, String target) {
        return Flyway.configure().dataSource(url, "root", "")
                .locations("classpath:db/migration").baselineOnMigrate(baseline)
                .baselineVersion("1").target(target).cleanDisabled(false).load();
    }

    @BeforeEach void emptyOwnedTestDatabase() { flyway(false, "latest").clean(); }

    @Test void migratesEmptyMySqlAndExportsSchemaReference() throws Exception {
        Flyway migration = flyway(false, "latest");
        assertEquals(7, migration.migrate().migrationsExecuted);
        migration.validate();
        assertEquals(0, migration.migrate().migrationsExecuted);
        try (var connection = connection(); var sql = connection.createStatement()) {
            assertEquals("8.0.33", scalar(sql, "SELECT VERSION()"));
            assertEquals("varchar(64):NO", scalar(sql, "SELECT CONCAT(COLUMN_TYPE, ':', IS_NULLABLE) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='products' AND column_name='sku'"));
            assertEquals("bigint:YES", scalar(sql, "SELECT CONCAT(COLUMN_TYPE, ':', IS_NULLABLE) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='products' AND column_name='version'"));
            assertEquals("0", scalar(sql, "SELECT non_unique FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='import_receipts' AND index_name='uk_import_receipts_code'"));
            assertEquals("transaction_date", scalar(sql, "SELECT column_name FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='stock_transactions' AND index_name='ix_stock_transactions_date'"));
            sql.executeUpdate("INSERT INTO products(category,min_stock,name,stock,unit,sku) VALUES ('C',0,'Synthetic',1,'item','SP-TEST')");
            assertThrows(SQLException.class, () -> sql.executeUpdate("UPDATE products SET stock=-1"));
            assertThrows(SQLException.class, () -> sql.executeUpdate("UPDATE products SET sku='bad sku'"));
            sql.executeUpdate("INSERT INTO import_receipts(code,import_date) VALUES ('TEST',CURRENT_TIMESTAMP(6))");
            assertThrows(SQLException.class, () -> sql.executeUpdate("INSERT INTO import_receipts(code,import_date) VALUES ('TEST',CURRENT_TIMESTAMP(6))"));
            exportSchema(sql);
        }
    }

    @Test void rejectsNonemptySchemaUnlessBaselineExplicitlyApproved() throws Exception {
        try (var connection = connection(); var sql = connection.createStatement()) {
            sql.execute("CREATE TABLE legacy_marker(id INT PRIMARY KEY)");
            sql.execute("INSERT INTO legacy_marker VALUES (7)");
            assertThrows(FlywayException.class, () -> flyway(false, "latest").migrate());
            assertEquals("7", scalar(sql, "SELECT id FROM legacy_marker"));
        }
        var source = new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml")).getFirst();
        assertEquals("${SPRING_FLYWAY_BASELINE_ON_MIGRATE:false}", source.getProperty("spring.flyway.baseline-on-migrate"));
    }

    @Test void baselineIsNotSchemaSynchronization() throws Exception {
        try (var connection = connection(); var sql = connection.createStatement()) {
            sql.execute("CREATE TABLE legacy_marker(id INT PRIMARY KEY)");
            assertEquals(0, flyway(true, "1").migrate().migrationsExecuted);
            assertEquals("0", scalar(sql, "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='products'"));
            assertEquals("1", scalar(sql, "SELECT COUNT(*) FROM flyway_schema_history WHERE type='BASELINE' AND version='1'"));
        }
    }

    @Test void preflightFindsViolationsEvenWhenLegacyConstraintsAreMissing() throws Exception {
        flyway(false, "latest").migrate();
        try (var connection = connection(); var sql = connection.createStatement()) {
            sql.execute("CREATE DATABASE migration_reference");
        }
        Flyway.configure().dataSource(url.replace("/migration_test?", "/migration_reference?"), "root", "")
                .locations("classpath:db/migration").load().migrate();
        try (var connection = connection(); var sql = connection.createStatement()) {
            sql.execute("ALTER TABLE products DROP CHECK ck_products_stock_nonnegative"); sql.execute("INSERT INTO products(category,min_stock,name,stock,unit,sku) VALUES ('C',0,'Synthetic',-1,'item','SP-TEST')");
            sql.execute("ALTER TABLE stock_transactions DROP FOREIGN KEY fk_stock_import_receipt");
            sql.execute("INSERT INTO stock_transactions(product_id,quantity,transaction_date,transaction_type,unit_price,import_receipt_id,line_number) VALUES (1,1,CURRENT_TIMESTAMP(6),'IMPORT',0,999,1)");
            sql.execute("ALTER TABLE products DROP CHECK ck_products_sku_format");
            sql.execute("UPDATE products SET sku='bad sku'");
            String script = Files.readString(Path.of("../.github/workflows/migration-preflight.sql"));
            List<String> rules = new ArrayList<>();
            boolean result = sql.execute(script);
            while (true) {
                if (result) {
                    try (var rows = sql.getResultSet()) {
                        if (rows.getMetaData().getColumnLabel(1).equals("preflight_sql")) {
                            while (rows.next()) rules.add(rows.getString(1));
                        }
                    }
                } else if (sql.getUpdateCount() == -1) break;
                result = sql.getMoreResults();
            }
            assertFalse(rules.isEmpty());
            Map<String, Long> violations = new HashMap<>();
            for (String rule : rules) {
                try (var rows = sql.executeQuery(rule)) {
                    assertTrue(rows.next());
                    violations.put(rows.getString("rule"), rows.getLong("violations"));
                }
            }
            assertEquals(1L, violations.get("products.ck_products_stock_nonnegative CHECK"));
            assertEquals(1L, violations.get("stock_transactions.fk_stock_import_receipt FOREIGN KEY"));
            assertEquals(1L, violations.get("products.ck_products_sku_format CHECK"));
            assertEquals(3L, violations.values().stream().mapToLong(Long::longValue).sum());
        }
    }
    private static String scalar(Statement sql, String query) throws SQLException {
        try (var rows = sql.executeQuery(query)) { assertTrue(rows.next()); return rows.getString(1); }
    }

    private static void exportSchema(Statement sql) throws Exception {
        // Metadata only: no credentials, row contents, AUTO_INCREMENT counters or live DB access.
        Map<String, String> queries = new LinkedHashMap<>();
        String filter = " WHERE table_schema=DATABASE() AND table_name <> 'flyway_schema_history'";
        queries.put("columns", "SELECT table_name,column_name,ordinal_position,column_type,is_nullable,column_default,extra,character_set_name,collation_name FROM information_schema.columns" + filter + " ORDER BY table_name,ordinal_position");
        queries.put("indexes", "SELECT table_name,index_name,non_unique,seq_in_index,column_name,sub_part,collation,index_type,is_visible,expression FROM information_schema.statistics" + filter + " ORDER BY table_name,index_name,seq_in_index");
        queries.put("constraints", "SELECT table_name,constraint_name,constraint_type,enforced FROM information_schema.table_constraints" + filter + " ORDER BY table_name,constraint_name");
        queries.put("checks", "SELECT t.table_name,c.constraint_name,c.check_clause FROM information_schema.check_constraints c JOIN information_schema.table_constraints t ON c.constraint_schema=t.constraint_schema AND c.constraint_name=t.constraint_name WHERE t.table_schema=DATABASE() ORDER BY t.table_name,c.constraint_name");
        queries.put("keys", "SELECT table_name,constraint_name,column_name,ordinal_position,referenced_table_name,referenced_column_name FROM information_schema.key_column_usage" + filter + " ORDER BY table_name,constraint_name,ordinal_position");
        StringBuilder snapshot = new StringBuilder();
        for (var query : queries.entrySet()) {
            snapshot.append('[').append(query.getKey()).append("]\n");
            try (var rows = sql.executeQuery(query.getValue())) {
                int columns = rows.getMetaData().getColumnCount();
                while (rows.next()) {
                    for (int i = 1; i <= columns; i++) {
                        if (i > 1) snapshot.append('\t');
                        snapshot.append(Objects.toString(rows.getString(i), "<NULL>"));
                    }
                    snapshot.append('\n');
                }
            }
        }
        Files.createDirectories(Path.of("target"));
        Files.writeString(Path.of("target/migration-schema.tsv"), snapshot, StandardCharsets.UTF_8);
    }
}
