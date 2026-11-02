package com.syncstock.inventory.integration;

import com.syncstock.inventory.client.SupplierClient;
import com.syncstock.inventory.dto.*;
import com.syncstock.inventory.entity.Product;
import com.syncstock.inventory.repository.ProductRepository;
import com.syncstock.inventory.service.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

abstract class ImportValidationContract {
    @Autowired InventoryService inventory;
    @Autowired ProductRepository products;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @MockBean SupplierClient suppliers;
    @SpyBean ImportOutbox outbox;
    Product product;
    String key;
    long receipts, history, events, keys;

    @BeforeEach
    void prepare() {
        product = products.save(Product.builder().sku("TEST-" + java.util.UUID.randomUUID().toString().toUpperCase(java.util.Locale.ROOT)).name("validation-" + UUID.randomUUID()).category("test")
                .unit("item").stock(10).minStock(0).build());
        key = UUID.randomUUID().toString();
        receipts = count("import_receipts"); history = count("stock_transactions");
        events = count("inventory_outbox"); keys = count("receipt_idempotency");
        when(suppliers.requireActive(7)).thenAnswer(invocation -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive(), "HTTP preflight outside transaction");
            return new SupplierClient.Supplier(7, "Original supplier", true);
        });
    }

    StockItemRequest item(String price) {
        return StockItemRequest.builder().productId(product.getId()).quantity(1)
                .price(price == null ? null : new BigDecimal(price)).build();
    }

    ImportRequest request(String price) {
        return ImportRequest.builder().supplierId(7).code("PN-" + UUID.randomUUID())
                .items(List.of(item("1.00"), item(price))).build();
    }

    ReceiptResponse submit(ImportRequest request) { return inventory.importStock(request, 123, key); }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"-0.01", "-1", "1.001", "1.000", "10000000000000000", "1E+16"})
    void invalidSecondPriceLeavesEntireReceiptUnchanged(String price) {
        assertStatus(400, () -> submit(request(price)));
        verifyNoInteractions(suppliers);
        assertUnchanged();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "0.00", "12.34", "9999999999999999.99"})
    void validPricesPersistExactlyAndSnapshotSurvivesSupplierChanges(String price) {
        var request = request(price);
        request.setItems(List.of(item(price)));
        var response = submit(request);
        var stored = jdbc.queryForObject("SELECT unit_price FROM stock_transactions WHERE product_id=?",
                BigDecimal.class, product.getId());
        assertEquals(0, new BigDecimal(price).compareTo(stored));
        assertEquals(11, products.findById(product.getId()).orElseThrow().getStock());
        assertEquals(events + 1, count("inventory_outbox"));
        assertEquals("Original supplier", jdbc.queryForObject(
                "SELECT supplier_name_snapshot FROM import_receipts WHERE id=?", String.class, response.getReceiptId()));
        doThrow(new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY)).when(suppliers).requireActive(7);
        clearInvocations(suppliers);
        assertEquals(response, submit(request));
        doThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE)).when(suppliers).requireActive(7);
        assertEquals(response, submit(request));
        verifyNoInteractions(suppliers);
        assertEquals("Original supplier", jdbc.queryForObject(
                "SELECT supplier_name_snapshot FROM import_receipts WHERE id=?", String.class, response.getReceiptId()));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(ints = {0, -1})
    void missingOrInvalidSupplierLeavesEntireReceiptUnchanged(Integer supplierId) {
        var request = request("1.00"); request.setSupplierId(supplierId);
        assertStatus(400, () -> submit(request));
        verifyNoInteractions(suppliers);
        assertUnchanged();
    }

    @ParameterizedTest
    @ValueSource(ints = {404, 422, 503})
    void unavailableMissingOrInactiveSupplierDoesNotConsumeKeyAndCanBeRetried(int status) {
        when(suppliers.requireActive(7)).thenThrow(new ResponseStatusException(HttpStatus.valueOf(status)));
        var request = request("0");
        assertStatus(status, () -> submit(request));
        assertUnchanged();
        doReturn(new SupplierClient.Supplier(7, "Recovered supplier", true)).when(suppliers).requireActive(7);
        assertNotNull(submit(request).getReceiptId());
        assertEquals(12, products.findById(product.getId()).orElseThrow().getStock());
    }

    @Test
    void rejectsTotalOverflowBeforeAnyWrites() {
        assertStatus(400, () -> submit(request("9999999999999999.99")));
        verifyNoInteractions(suppliers);
        assertUnchanged();
    }

    @Test
    void missingProductOnSecondLineRollsBackFirstLineReceiptHistoryAndKey() {
        var request = request("1.00"); request.getItems().getLast().setProductId(Integer.MAX_VALUE);
        assertStatus(404, () -> submit(request));
        verify(suppliers).requireActive(7);
        assertUnchanged();
    }

    @Test
    void failureAfterOutboxInsertRollsBackAllReceiptWrites() {
        doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new IllegalStateException("simulated commit failure");
        }).when(org.springframework.test.util.AopTestUtils.<ImportOutbox>getUltimateTargetObject(outbox)).append(any());
        assertThrows(IllegalStateException.class, () -> submit(request("1.00")));
        assertUnchanged();
    }

    @Test
    void deactivationAfterCheckDoesNotCancelInFlightReceipt() {
        when(suppliers.requireActive(7)).thenAnswer(invocation -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            // The supplier becomes inactive immediately after this response was produced.
            doThrow(new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY)).when(suppliers).requireActive(7);
            return new SupplierClient.Supplier(7, "Name at check", true);
        });
        var response = submit(request("1.00"));
        assertEquals("Name at check", jdbc.queryForObject(
                "SELECT supplier_name_snapshot FROM import_receipts WHERE id=?", String.class, response.getReceiptId()));
        assertEquals(12, products.findById(product.getId()).orElseThrow().getStock());
        verify(suppliers, times(1)).requireActive(7);
    }

    @Test
    void rejectsCallerTransactionWithoutCallingSupplier() {
        assertThrows(IllegalStateException.class, () -> new TransactionTemplate(transactions)
                .execute(status -> submit(request("1.00"))));
        verifyNoInteractions(suppliers);
        assertUnchanged();
    }

    @Test
    void completedKeyWithDifferentContentConflictsBeforeSupplierLookup() {
        var request = request("1.00"); submit(request);
        clearInvocations(suppliers);
        request.getItems().getLast().setPrice(new BigDecimal("2.00"));
        assertStatus(409, () -> submit(request));
        verifyNoInteractions(suppliers);
        assertEquals(12, products.findById(product.getId()).orElseThrow().getStock());
    }

    private long count(String table) { return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class); }

    private void assertUnchanged() {
        assertEquals(10, products.findById(product.getId()).orElseThrow().getStock());
        assertEquals(receipts, count("import_receipts")); assertEquals(history, count("stock_transactions"));
        assertEquals(events, count("inventory_outbox")); assertEquals(keys, count("receipt_idempotency"));
    }

    private void assertStatus(int expected, org.junit.jupiter.api.function.Executable action) {
        assertEquals(expected, assertThrows(ResponseStatusException.class, action).getStatusCode().value());
    }
}
