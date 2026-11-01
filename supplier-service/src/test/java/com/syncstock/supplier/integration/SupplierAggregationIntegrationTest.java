package com.syncstock.supplier.integration;

import com.syncstock.supplier.entity.SupplierInfo;
import com.syncstock.supplier.event.ImportCompletedEvent;
import com.syncstock.supplier.messaging.ImportEventConsumer;
import com.syncstock.supplier.repository.SupplierRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
@SpringBootTest(properties = "spring.rabbitmq.listener.simple.auto-startup=false")
class SupplierAggregationIntegrationTest {
    @Container
    // Allow the test user to install the failure-injection trigger in this disposable database.
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.33")
            .withCommand("--log-bin-trust-function-creators=1");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", mysql::getJdbcUrl);
        r.add("spring.datasource.username", mysql::getUsername);
        r.add("spring.datasource.password", mysql::getPassword);
        r.add("jwt.secret", () -> UUID.randomUUID().toString());
    }

    @Autowired ImportEventConsumer consumer;
    @Autowired SupplierRepository suppliers;
    @Autowired JdbcTemplate jdbc;
    SupplierInfo supplier;
    LocalDateTime date = LocalDateTime.of(2026, 10, 1, 12, 0);

    @BeforeEach
    void setup() {
        jdbc.execute("DROP TRIGGER IF EXISTS fail_marker");
        jdbc.update("DELETE FROM processed_events");
        jdbc.update("DELETE FROM supplier_import_contributions");
        suppliers.deleteAll();
        supplier = suppliers.saveAndFlush(SupplierInfo.builder().name("Concurrency test")
                .phone("0900000001").build());
    }

    ImportCompletedEvent event(int receipt, LocalDateTime at) {
        return ImportCompletedEvent.builder().receiptId(receipt).supplierId(supplier.getId())
                .totalImportAmount(new BigDecimal("10.00")).importDate(at).build();
    }

    void concurrently(ImportCompletedEvent a, ImportCompletedEvent b) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<?> x = pool.submit(() -> deliver(a, ready, start));
            Future<?> y = pool.submit(() -> deliver(b, ready, start));
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            x.get(30, TimeUnit.SECONDS);
            y.get(30, TimeUnit.SECONDS);
        } finally {
            start.countDown();
            pool.shutdownNow();
        }
    }

    void deliver(ImportCompletedEvent e, CountDownLatch ready, CountDownLatch start) {
        ready.countDown();
        try {
            if (!start.await(10, TimeUnit.SECONDS)) throw new AssertionError("Start timeout");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AssertionError(ex);
        }
        consumer.handleImportCompleted(e);
    }

    void assertTotals(int count) {
        SupplierInfo actual = suppliers.findById(supplier.getId()).orElseThrow();
        assertEquals(count, actual.getTotalTransactions());
        assertEquals(new BigDecimal("10.00").multiply(BigDecimal.valueOf(count)), actual.getTotalImportValue());
        assertEquals(count, jdbc.queryForObject("SELECT COUNT(*) FROM processed_events", Integer.class));
        assertEquals(count, jdbc.queryForObject("SELECT COUNT(*) FROM supplier_import_contributions", Integer.class));
    }

    @Test void sameReceiptConcurrently() throws Exception {
        concurrently(event(1, date), event(1, date));
        assertTotals(1);
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () ->
                jdbc.update("INSERT INTO processed_events VALUES (1, CURRENT_TIMESTAMP)"));
    }

    @Test void differentReceiptsSameSupplier() throws Exception {
        concurrently(event(1, date), event(2, date));
        assertTotals(2);
    }

    @Test void oldEventCannotMoveDateBackwards() {
        consumer.handleImportCompleted(event(1, date));
        consumer.handleImportCompleted(event(2, date.minusDays(5)));
        assertTotals(2);
        assertEquals(date, suppliers.findById(supplier.getId()).orElseThrow().getLastTransactionAt());
    }

    @Test void markerFailureRollsBackFlushedTotalsAndAllowsRetry() {
        jdbc.execute("CREATE TRIGGER fail_marker BEFORE INSERT ON processed_events FOR EACH ROW "
                + "SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'injected marker failure'");
        try {
            assertThrows(RuntimeException.class, () -> consumer.handleImportCompleted(event(1, date)));
            assertTotals(0);
            assertNull(suppliers.findById(supplier.getId()).orElseThrow().getLastTransactionAt());
        } finally {
            jdbc.execute("DROP TRIGGER fail_marker");
        }
        consumer.handleImportCompleted(event(1, date));
        assertTotals(1);
    }
}
