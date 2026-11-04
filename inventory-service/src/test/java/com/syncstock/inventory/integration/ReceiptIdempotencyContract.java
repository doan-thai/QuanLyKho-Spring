package com.syncstock.inventory.integration;

import com.syncstock.inventory.dto.*;
import com.syncstock.inventory.entity.Product;
import com.syncstock.inventory.repository.ProductRepository;
import com.syncstock.inventory.service.InventoryService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

abstract class ReceiptIdempotencyContract {
    @org.springframework.boot.test.mock.mockito.MockBean
    com.syncstock.inventory.client.SupplierClient supplierClient;
    @org.junit.jupiter.api.BeforeEach
    void supplierAvailable() {
        org.mockito.Mockito.when(supplierClient.requireActive(1)).thenReturn(
                new com.syncstock.inventory.client.SupplierClient.Supplier(1, "Supplier", true));
    }
    @Autowired InventoryService service;
    @Autowired ProductRepository products;
    @Autowired JdbcTemplate jdbc;

    private ReceiptResponse submit(boolean inward, String key, Product product, int quantity) {
        var items = List.of(StockItemRequest.builder().productId(product.getId()).quantity(quantity).price(java.math.BigDecimal.ZERO).build());
        return inward
                ? service.importStock(ImportRequest.builder().supplierId(1).items(items).build(), 123, key)
                : service.exportStock(ExportRequest.builder().items(items).build(), 123, key);
    }

    private Product product() {
        return products.save(Product.builder().sku("TEST-" + java.util.UUID.randomUUID().toString().toUpperCase(java.util.Locale.ROOT)).name(UUID.randomUUID().toString()).category("test")
                .unit("piece").stock(100).minStock(0).build());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void concurrentAndLostResponseRetryCreateOnlyOneReceipt(boolean inward) throws Exception {
        Product product = product();
        String key = UUID.randomUUID().toString();
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2), start = new CountDownLatch(1);
        try {
            Callable<ReceiptResponse> work = () -> {
                ready.countDown();
                assertTrue(start.await(10, TimeUnit.SECONDS));
                return submit(inward, key, product, 3);
            };
            Future<ReceiptResponse> first = executor.submit(work), second = executor.submit(work);
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            ReceiptResponse result = first.get(30, TimeUnit.SECONDS);
            assertEquals(result, second.get(30, TimeUnit.SECONDS));
            // The original HTTP response could have been lost after the service committed.
            assertEquals(result, submit(inward, key, product, 3));
            assertEquals(inward ? 103 : 97, products.findById(product.getId()).orElseThrow().getStock());
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM stock_transactions WHERE product_id=?", Integer.class, product.getId()));
            String table = inward ? "import_receipts" : "export_receipts";
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE id=?", Integer.class, result.getReceiptId()));
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM receipt_idempotency WHERE idempotency_key=?", Integer.class, key));
        } finally { executor.shutdownNow(); }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void changedContentConflictsAndFailureCanBeRetried(boolean inward) {
        Product product = product();
        String key = UUID.randomUUID().toString();
        ReceiptResponse first = submit(inward, key, product, 2);
        ResponseStatusException conflict = assertThrows(ResponseStatusException.class,
                () -> submit(inward, key, product, 4));
        assertEquals(409, conflict.getStatusCode().value());
        assertEquals(first, submit(inward, key, product, 2));
        assertEquals(inward ? 102 : 98, products.findById(product.getId()).orElseThrow().getStock());
        String failedKey = UUID.randomUUID().toString();
        assertThrows(ResponseStatusException.class, () -> submit(inward, failedKey, product, 0));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM receipt_idempotency WHERE idempotency_key=?", Integer.class, failedKey));
        assertNotNull(submit(inward, failedKey, product, 1).getReceiptId());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void concurrentDifferentContentHasOneWinnerAndOneConflict(boolean inward) throws Exception {
        Product product = product();
        String key = UUID.randomUUID().toString();
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int quantity : List.of(2, 3)) futures.add(executor.submit(() -> {
                assertTrue(start.await(10, TimeUnit.SECONDS));
                try { submit(inward, key, product, quantity); return 200; }
                catch (ResponseStatusException ex) { return ex.getStatusCode().value(); }
            }));
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (var future : futures) statuses.add(future.get(30, TimeUnit.SECONDS));
            Collections.sort(statuses);
            assertEquals(List.of(200, 409), statuses);
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM stock_transactions WHERE product_id=?", Integer.class, product.getId()));
        } finally { executor.shutdownNow(); }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void expiryAllowsReuseAndScopesAreIndependent(boolean inward) {
        Product product = product();
        String key = UUID.randomUUID().toString();
        ReceiptResponse first = submit(inward, key, product, 1);
        jdbc.update("UPDATE receipt_idempotency SET expires_at=? WHERE idempotency_key=?",
                java.sql.Timestamp.from(java.time.Instant.now().minusSeconds(1)), key);
        assertNotEquals(first.getReceiptId(), submit(inward, key, product, 1).getReceiptId());
        // The same key is also independent for another authenticated user and operation.
        var request = ImportRequest.builder().supplierId(1).items(List.of(StockItemRequest.builder()
                .productId(product.getId()).quantity(1).price(java.math.BigDecimal.ZERO).build())).build();
        assertNotNull(service.importStock(request, 124, key).getReceiptId());
        assertNotNull(submit(!inward, key, product, 1).getReceiptId());
        assertEquals(3, jdbc.queryForObject("SELECT COUNT(*) FROM receipt_idempotency WHERE idempotency_key=?", Integer.class, key));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void laterItemFailureRollsBackReceiptStockHistoryAndKey(boolean inward) {
        Product product = product();
        String key = UUID.randomUUID().toString(), code = "rollback-" + UUID.randomUUID();
        var items = List.of(StockItemRequest.builder().productId(product.getId()).quantity(2).price(java.math.BigDecimal.ZERO).build(),
                StockItemRequest.builder().productId(Integer.MAX_VALUE).quantity(1).price(java.math.BigDecimal.ZERO).build());
        assertThrows(ResponseStatusException.class, () -> {
            if (inward) service.importStock(ImportRequest.builder().supplierId(1).code(code).items(items).build(), 123, key);
            else service.exportStock(ExportRequest.builder().code(code).items(items).build(), 123, key);
        });
        assertEquals(100, products.findById(product.getId()).orElseThrow().getStock());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM stock_transactions WHERE product_id=?", Integer.class, product.getId()));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM receipt_idempotency WHERE idempotency_key=?", Integer.class, key));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM " + (inward ? "import_receipts" : "export_receipts") + " WHERE code=?", Integer.class, code));
    }
}
