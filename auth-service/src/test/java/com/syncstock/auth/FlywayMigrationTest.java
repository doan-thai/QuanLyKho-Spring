package com.syncstock.auth;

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
    @DisplayName("Flyway executes V1 through V3 on clean schema")
    void testFlywayMigrationCleanDb() throws Exception {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:auth_flyway_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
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
        assertEquals(3, result.migrationsExecuted);

        try (Connection conn = ds.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM users")) {
            try (Statement lockStatement = conn.createStatement();
                 ResultSet lock = lockStatement.executeQuery("SELECT id FROM admin_bootstrap_lock")) {
                assertTrue(lock.next());
                assertEquals(1, lock.getInt(1));
                assertFalse(lock.next());
            }
            assertTrue(rs.next());
            assertEquals(0, rs.getInt(1));
        }
    }

    @Test
    @DisplayName("Flyway baselineOnMigrate skips V1 and applies V2/V3 preserving legacy credentials")
    void testFlywayBaselineOnMigrateExistingDb() throws Exception {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:auth_baseline_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        ds.setUser("sa");
        ds.setPassword("");

        // Simulate an existing database created before Flyway
        try (Connection conn = ds.getConnection();
             Statement stmt = conn.createStatement()) {
            stmt.execute("CREATE TABLE users (id INT PRIMARY KEY AUTO_INCREMENT, username VARCHAR(50) NOT NULL, password_hash VARCHAR(255) NOT NULL, role VARCHAR(20) NOT NULL, is_active BIT(1) NOT NULL)");
            stmt.execute("INSERT INTO users (username, password_hash, role, is_active) VALUES ('existing_user', 'hash', 'ThuKho', 1)");
        }

        Flyway flyway = Flyway.configure()
                .dataSource(ds)
                .locations("classpath:db/migration")
                .baselineOnMigrate(true)
                .baselineVersion("1")
                .load();

        MigrateResult result = flyway.migrate();
        assertTrue(result.success);
        // V1 is baselined; later migrations install the lock and session policy.
        assertEquals(2, result.migrationsExecuted);
        try (Connection conn = ds.getConnection(); Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT password_hash, token_version FROM users WHERE username = 'existing_user'")) {
            assertTrue(rs.next());
            assertEquals("hash", rs.getString("password_hash"));
            assertEquals(0L, rs.getLong("token_version"));
        }

        // Data should still be preserved
        try (Connection conn = ds.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM users")) {
            try (Statement lockStatement = conn.createStatement();
                 ResultSet lock = lockStatement.executeQuery("SELECT id FROM admin_bootstrap_lock")) {
                assertTrue(lock.next());
                assertEquals(1, lock.getInt(1));
                assertFalse(lock.next());
            }
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
        }
    }
}

