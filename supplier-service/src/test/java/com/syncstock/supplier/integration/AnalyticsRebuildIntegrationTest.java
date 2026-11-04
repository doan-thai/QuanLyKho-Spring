package com.syncstock.supplier.integration;

import com.syncstock.common.time.BusinessTime;
import com.syncstock.supplier.client.InventoryAnalyticsClient;
import com.syncstock.supplier.dto.ImportAnalyticsSnapshot;
import com.syncstock.supplier.entity.SupplierInfo;
import com.syncstock.supplier.event.ImportCompletedEvent;
import com.syncstock.supplier.messaging.ImportEventConsumer;
import com.syncstock.supplier.repository.ProcessedEventRepository;
import com.syncstock.supplier.repository.SupplierRepository;
import com.syncstock.supplier.service.AnalyticsRebuildService;
import com.syncstock.supplier.service.SupplierService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@Testcontainers
@SpringBootTest(properties = {"spring.rabbitmq.listener.simple.auto-startup=false", "spring.rabbitmq.dynamic=false",
        "supplier.analytics.rebuild-enabled=true"})
class AnalyticsRebuildIntegrationTest {
    @Container
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.33");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", mysql::getJdbcUrl);
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.datasource.password", mysql::getPassword);
        String signingKey = UUID.randomUUID().toString();
        registry.add("jwt.secret", () -> signingKey);
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired SupplierRepository suppliers;
    @Autowired ProcessedEventRepository markers;
    @Autowired ImportEventConsumer consumer;
    @Autowired SupplierService service;
    @Autowired AnalyticsRebuildService rebuild;
    @MockBean InventoryAnalyticsClient inventory;

    private SupplierInfo supplier;
    private ImportAnalyticsSnapshot.Receipt oldReceipt;
    private ImportAnalyticsSnapshot.Receipt recentReceipt;

    @BeforeEach
    void setup() {
        for (String table : List.of("supplier_import_stage", "supplier_analytics_stage", "supplier_import_contributions",
                "processed_events", "supplier_analytics_previous", "supplier_import_previous", "supplier_processed_previous", "suppliers")) {
            jdbc.update("DELETE FROM " + table);
        }
        ReflectionTestUtils.setField(rebuild, "rebuildEnabled", true);
        supplier = suppliers.saveAndFlush(SupplierInfo.builder().name("Analytics supplier").phone("0900000000").build());
        var now = BusinessTime.now().truncatedTo(ChronoUnit.SECONDS);
        oldReceipt = new ImportAnalyticsSnapshot.Receipt(10, supplier.getId(), new BigDecimal("30.00"), now.minusDays(100));
        recentReceipt = new ImportAnalyticsSnapshot.Receipt(11, supplier.getId(), new BigDecimal("70.00"), now.minusDays(1));
        source(List.of(oldReceipt, recentReceipt));
    }

    private void source(List<ImportAnalyticsSnapshot.Receipt> receipts) {
        when(inventory.getSnapshot("token")).thenReturn(new ImportAnalyticsSnapshot(BusinessTime.now(), receipts));
    }

    private void deliver(ImportAnalyticsSnapshot.Receipt receipt) {
        consumer.handleImportCompleted(ImportCompletedEvent.builder().receiptId(receipt.receiptId())
                .supplierId(receipt.supplierId()).totalImportAmount(receipt.totalImportAmount()).importDate(receipt.importDate()).build());
    }

    @Test
    void consumerAndReadApiAgreeAndTwoRebuildsNeverDoubleCount() {
        deliver(recentReceipt);
        deliver(oldReceipt); // Out of order must retain the most recent date.
        deliver(recentReceipt);
        var before = service.getAnalytics(1, null);
        assertEquals(2, before.getFirst().getTotalTransactions());
        assertEquals(new BigDecimal("100.00"), before.getFirst().getTotalImportValue());
        assertEquals(recentReceipt.importDate(), before.getFirst().getLastTransactionAt());
        assertEquals(before, service.getAnalytics(1000, null));
        assertEquals(0, rebuild.rebuild("token", true).mismatchedSuppliers());
        assertEquals(before, service.getAnalytics(1, null));
        var second = rebuild.rebuild("token", true);
        assertEquals(0, second.missingReceipts());
        assertEquals(0, second.conflictingReceipts());
        assertEquals(0, second.unexpectedReceipts());
        assertEquals(before, service.getAnalytics(1000, null));
        deliver(oldReceipt); // Replay of data included in rebuild must be ignored.
        assertEquals(before, service.getAnalytics(1, null));
        assertEquals(2, markers.count());
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM supplier_import_contributions", Integer.class));
    }

    @Test
    void missingEventAndCorruptedTotalsAreReconciledByReplacementIncludingEmptySuppliers() {
        deliver(recentReceipt);
        var empty = suppliers.saveAndFlush(SupplierInfo.builder().name("No receipts").phone("0900000001")
                .totalTransactions(9).totalImportValue(new BigDecimal("999")).lastTransactionAt(oldReceipt.importDate()).build());
        jdbc.update("UPDATE suppliers SET total_import_value=999 WHERE id=?", supplier.getId());
        var diff = rebuild.reconcile("token", true);
        assertEquals(1, diff.missingReceipts());
        assertEquals(2, diff.mismatchedSuppliers());
        rebuild.rebuild("token", true);
        var actual = suppliers.findById(supplier.getId()).orElseThrow();
        assertEquals(2, actual.getTotalTransactions());
        assertEquals(new BigDecimal("100.00"), actual.getTotalImportValue());
        assertEquals(new BigDecimal("999.00"), jdbc.queryForObject(
                "SELECT total_import_value FROM supplier_analytics_previous WHERE supplier_id=?", BigDecimal.class, supplier.getId()));
        var cleared = suppliers.findById(empty.getId()).orElseThrow();
        assertEquals(0, cleared.getTotalTransactions());
        assertEquals(new BigDecimal("0.00"), cleared.getTotalImportValue());
        assertNull(cleared.getLastTransactionAt());
        assertEquals("No receipts", cleared.getName());
        deliver(oldReceipt);
        assertEquals(2, suppliers.findById(supplier.getId()).orElseThrow().getTotalTransactions());
        assertEquals(0, rebuild.reconcile("token", true).mismatchedSuppliers());
    }

    @Test
    void conflictingDuplicateIsRejectedAndCanBeRepairedFromInventory() {
        deliver(recentReceipt);
        var conflict = new ImportAnalyticsSnapshot.Receipt(11, supplier.getId(), new BigDecimal("80.00"), recentReceipt.importDate());
        assertThrows(org.springframework.amqp.AmqpRejectAndDontRequeueException.class, () -> deliver(conflict));
        jdbc.update("UPDATE supplier_import_contributions SET total_import_amount=80 WHERE receipt_id=11");
        assertEquals(1, rebuild.reconcile("token", true).conflictingReceipts());
        rebuild.rebuild("token", true);
        assertEquals(0, rebuild.reconcile("token", true).conflictingReceipts());
    }

    @Test
    void unexplainedMissingSourceHistoryCannotErasePreviouslyProcessedReceipts() {
        deliver(oldReceipt);
        deliver(recentReceipt);
        var before = service.getAnalytics(1, null);
        source(List.of(recentReceipt));
        assertEquals(1, rebuild.reconcile("token", true).unexpectedReceipts());
        assertThrows(ResponseStatusException.class, () -> rebuild.rebuild("token", true));
        assertEquals(before, service.getAnalytics(1, null));
        assertEquals(2, markers.count());
    }

    @Test
    void invalidIncompleteOrUnavailableSourceDoesNotChangeLiveGeneration() {
        deliver(recentReceipt);
        var before = service.getAnalytics(1, null);
        source(List.of(oldReceipt, oldReceipt));
        assertThrows(ResponseStatusException.class, () -> rebuild.rebuild("token", true));
        source(List.of(new ImportAnalyticsSnapshot.Receipt(99, 999999, BigDecimal.TEN, oldReceipt.importDate())));
        assertThrows(ResponseStatusException.class, () -> rebuild.rebuild("token", true));
        when(inventory.getSnapshot("token")).thenThrow(new IllegalStateException("Source unavailable"));
        assertThrows(IllegalStateException.class, () -> rebuild.rebuild("token", true));
        assertEquals(before, service.getAnalytics(1, null));
        assertEquals(1, markers.count());
    }

    @Test
    void failureDuringPromotionRollsBackTotalsMarkersContributionsAndBackup() {
        deliver(recentReceipt);
        var before = service.getAnalytics(1, null);
        jdbc.execute("ALTER TABLE suppliers ADD CONSTRAINT test_rebuild_failure CHECK (total_transactions < 2)");
        try {
            var failure = assertThrows(org.springframework.jdbc.UncategorizedSQLException.class,
                    () -> rebuild.rebuild("token", true));
            assertNotNull(failure.getSQLException());
            assertEquals(3819, failure.getSQLException().getErrorCode());
            assertTrue(failure.getSQLException().getMessage().contains("test_rebuild_failure"));
            assertEquals(before, service.getAnalytics(1, null));
            assertTrue(markers.existsById(11));
            assertFalse(markers.existsById(10));
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM supplier_import_contributions", Integer.class));
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM supplier_analytics_previous", Integer.class));
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM supplier_import_previous", Integer.class));
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM supplier_processed_previous", Integer.class));
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM supplier_import_stage", Integer.class));
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM supplier_analytics_stage", Integer.class));
        } finally {
            jdbc.execute("ALTER TABLE suppliers DROP CHECK test_rebuild_failure");
        }
    }

    @Test
    void maintenanceFlagAndPauseAcknowledgementAreRequired() {
        assertThrows(ResponseStatusException.class, () -> rebuild.rebuild("token", false));
        ReflectionTestUtils.setField(rebuild, "rebuildEnabled", false);
        assertThrows(ResponseStatusException.class, () -> rebuild.rebuild("token", true));
        verifyNoInteractions(inventory);
    }

    @Test
    void consumerWaitsForAtomicPromotionThenRecognizesRebuiltReceipt() throws Exception {
        var snapshotStarted = new java.util.concurrent.CountDownLatch(1);
        var finishSnapshot = new java.util.concurrent.CountDownLatch(1);
        var consumerStarted = new java.util.concurrent.CountDownLatch(1);
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        when(inventory.getSnapshot("token")).thenAnswer(invocation -> {
            snapshotStarted.countDown();
            if (!finishSnapshot.await(10, java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("Test timed out");
            return new ImportAnalyticsSnapshot(BusinessTime.now(), List.of(oldReceipt, recentReceipt));
        });
        try {
            var rebuilding = executor.submit(() -> rebuild.rebuild("token", true));
            assertTrue(snapshotStarted.await(10, java.util.concurrent.TimeUnit.SECONDS));
            var consuming = executor.submit(() -> {
                consumerStarted.countDown();
                deliver(recentReceipt);
            });
            assertTrue(consumerStarted.await(10, java.util.concurrent.TimeUnit.SECONDS));
            assertThrows(java.util.concurrent.TimeoutException.class,
                    () -> consuming.get(200, java.util.concurrent.TimeUnit.MILLISECONDS));
            finishSnapshot.countDown();
            rebuilding.get(10, java.util.concurrent.TimeUnit.SECONDS);
            consuming.get(10, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(2, suppliers.findById(supplier.getId()).orElseThrow().getTotalTransactions());
            assertEquals(new BigDecimal("100.00"), service.getAnalytics(1, null).getFirst().getTotalImportValue());
            assertEquals(2, markers.count());
        } finally {
            finishSnapshot.countDown();
            executor.shutdownNow();
        }
    }
}
