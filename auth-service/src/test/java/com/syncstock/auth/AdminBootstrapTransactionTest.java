package com.syncstock.auth;

import com.syncstock.auth.config.DataSeeder;
import com.syncstock.auth.dto.RegisterRequest;
import com.syncstock.auth.entity.User;
import com.syncstock.auth.repository.UserRepository;
import com.syncstock.auth.service.AuthService;
import com.syncstock.common.security.JwtUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterAll;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import java.sql.DriverManager;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@DataJpaTest(showSql = false, properties = {"spring.jpa.hibernate.ddl-auto=validate"})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AdminBootstrapTransactionTest {
    private static String container;

    // Use Docker CLI and the existing MySQL driver: no additional test dependencies.
    // Deliberately fail if Docker is unavailable rather than silently skip this regression.
    @DynamicPropertySource
    static void mysql(DynamicPropertyRegistry properties) throws Exception {
        container = docker("run", "--rm", "-d", "--tmpfs", "/var/lib/mysql",
                "-e", "MYSQL_ALLOW_EMPTY_PASSWORD=yes", "-e", "MYSQL_DATABASE=bootstrap_test",
                "-p", "127.0.0.1::3306", "mysql:8.0.33").trim();
        try {
            String mapping = docker("port", container, "3306/tcp").trim();
            String port = mapping.substring(mapping.lastIndexOf(':') + 1);
            String url = "jdbc:mysql://127.0.0.1:" + port + "/bootstrap_test?allowPublicKeyRetrieval=true&useSSL=false";
            long deadline = System.nanoTime() + Duration.ofSeconds(90).toNanos();
            while (true) {
                try (var connection = DriverManager.getConnection(url, "root", "")) { break; }
                catch (java.sql.SQLException e) {
                    if (System.nanoTime() > deadline) throw e;
                    Thread.sleep(250);
                }
            }
            properties.add("spring.datasource.url", () -> url);
            properties.add("spring.datasource.username", () -> "root");
            properties.add("spring.datasource.password", () -> "");
            properties.add("spring.datasource.driver-class-name", () -> "com.mysql.cj.jdbc.Driver");
        } catch (Exception e) {
            stopMysql();
            throw e;
        }
    }

    @AfterAll static void stopMysql() throws Exception {
        if (container != null) { docker("stop", container); container = null; }
    }

    private static String docker(String... arguments) throws Exception {
        var command = new java.util.ArrayList<String>();
        command.add("docker");
        command.addAll(java.util.List.of(arguments));
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        if (!process.waitFor(120, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException("Docker command timed out");
        }
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (process.exitValue() != 0) throw new IllegalStateException("Docker test setup failed: " + output);
        return output;
    }

    @Autowired UserRepository users;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager manager;

    private AuthService instance() {
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        when(encoder.encode(anyString())).thenReturn("test-hash");
        return new AuthService(jdbc, users, encoder, mock(JwtUtils.class));
    }

    private void register(AuthService service, String username) {
        service.register(RegisterRequest.builder().username(username).password("TestPass123").build());
    }

    @Test void independentInstancesWaitUntilCommit() throws Exception { race(false, false, false); }
    @Test void registrationThenSeederUsesSameLock() throws Exception { race(false, true, false); }
    @Test void seederThenRegistrationUsesSameLock() throws Exception { race(true, false, false); }
    @Test void rollbackAllowsWaitingRegistrationToBecomeAdmin() throws Exception { race(false, false, true); }
    @Test void twoSeedersUseSameLock() throws Exception { race(true, true, false); }

    private void race(boolean seedFirst, boolean seedSecond, boolean rollback) throws Exception {
        users.deleteAll();
        AuthService first = instance(), second = instance();
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        when(encoder.encode(anyString())).thenReturn("seed-hash");
        DataSeeder seeder1 = new DataSeeder(jdbc, users, encoder);
        DataSeeder seeder2 = new DataSeeder(jdbc, users, encoder);
        CountDownLatch methodReturned = new CountDownLatch(1);
        CountDownLatch allowCommit = new CountDownLatch(1);
        CountDownLatch contenderStarted = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> a = pool.submit(() -> new TransactionTemplate(manager).executeWithoutResult(tx -> {
                if (seedFirst) seeder1.run(); else register(first, "first");
                methodReturned.countDown();
                await(allowCommit);
                if (rollback) tx.setRollbackOnly();
            }));
            assertTrue(methodReturned.await(10, TimeUnit.SECONDS));
            Future<?> b = pool.submit(() -> new TransactionTemplate(manager).executeWithoutResult(tx -> {
                contenderStarted.countDown();
                if (seedSecond) seeder2.run(); else register(second, "second");
            }));
            assertTrue(contenderStarted.await(10, TimeUnit.SECONDS));
            long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
            // Observe an actual InnoDB lock waiter, not merely a scheduled Java task.
            while (jdbc.queryForObject("SELECT COUNT(*) FROM performance_schema.data_lock_waits", Long.class) == 0) {
                assertFalse(b.isDone(), "Contender completed before the first transaction committed");
                assertTrue(System.nanoTime() < deadline, "Contender never waited for the database lock");
                Thread.sleep(10);
            }
            // First service method has returned, but its outer transaction has not committed.
            assertThrows(TimeoutException.class, () -> b.get(300, TimeUnit.MILLISECONDS));
            allowCommit.countDown();
            a.get(10, TimeUnit.SECONDS);
            b.get(10, TimeUnit.SECONDS);
            // Fresh transaction after BOTH commits, rather than assertions on method responses.
            new TransactionTemplate(manager).executeWithoutResult(tx -> {
                var committed = users.findAll();
                assertEquals(1, committed.stream().filter(u -> "Admin".equals(u.getRole())).count());
                int expected = rollback || seedSecond ? 1 : 2;
                assertEquals(expected, committed.size());
                if (!seedSecond) assertEquals(rollback ? "Admin" : "ThuKho",
                        users.findByUsername("second").orElseThrow().getRole());
                if (rollback) assertFalse(users.existsByUsername("first"));
            });
        } finally {
            allowCommit.countDown();
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    @Test void bootstrapDoesNotForbidAdditionalAdmins() {
        users.deleteAll();
        new TransactionTemplate(manager).executeWithoutResult(tx -> {
            register(instance(), "initial");
            users.save(User.builder().username("managed-admin").passwordHash("test-hash")
                    .role("Admin").isActive(true).build());
        });
        assertEquals(2, users.findByRoleOrderByUsernameAsc("Admin").size());
    }

    @Test void sessionVersionAndLogoutAreDurableInMySql() {
        users.deleteAll();
        var jwt = new JwtUtils("MySqlSessionRegressionSecretAtLeast32Bytes", "test", "test", 3600000);
        var encoder = mock(PasswordEncoder.class);
        var management = new com.syncstock.auth.service.UserService(users, encoder);
        var validator = new com.syncstock.auth.service.AuthSessionTokenValidator(users, jdbc);
        var otherReplica = new com.syncstock.auth.service.AuthSessionTokenValidator(users, jdbc);
        var transactions = new TransactionTemplate(manager);
        User user = users.saveAndFlush(User.builder().username("session-user").passwordHash("unchanged-legacy-hash")
                .role("ThuKho").isActive(true).build());
        String old = jwt.generateToken(user.getId(), user.getUsername(), user.getRole(), user.getTokenVersion());
        assertTrue(validator.isActive(old, jwt.getClaims(old)));
        transactions.executeWithoutResult(tx -> management.updateRole(user.getId(), new com.syncstock.auth.dto.UpdateRoleRequest("KeToan")));
        assertEquals(1L, users.findById(user.getId()).orElseThrow().getTokenVersion());
        assertFalse(otherReplica.isActive(old, jwt.getClaims(old)));
        transactions.executeWithoutResult(tx -> management.updateStatus(user.getId(), new com.syncstock.auth.dto.UpdateStatusRequest(false), -1));
        transactions.executeWithoutResult(tx -> management.updateStatus(user.getId(), new com.syncstock.auth.dto.UpdateStatusRequest(true), -1));
        User current = users.findById(user.getId()).orElseThrow();
        assertEquals(3L, current.getTokenVersion());
        assertEquals("unchanged-legacy-hash", current.getPasswordHash());
        String fresh = jwt.generateToken(current.getId(), current.getUsername(), current.getRole(), current.getTokenVersion());
        assertTrue(otherReplica.isActive(fresh, jwt.getClaims(fresh)));
        var service = new AuthService(jdbc, users, encoder, jwt);
        var request = new org.springframework.mock.web.MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer " + fresh);
        transactions.executeWithoutResult(tx -> service.logout(request, new org.springframework.mock.web.MockHttpServletResponse()));
        transactions.executeWithoutResult(tx -> service.logout(request, new org.springframework.mock.web.MockHttpServletResponse()));
        assertFalse(otherReplica.isActive(fresh, jwt.getClaims(fresh)));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM revoked_tokens WHERE jti = ?", Integer.class,
                jwt.getClaims(fresh).getId()));
    }

    private static void await(CountDownLatch latch) {
        try { assertTrue(latch.await(10, TimeUnit.SECONDS)); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new AssertionError(e); }
    }
}
