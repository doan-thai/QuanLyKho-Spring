package com.syncstock.inventory.service;

import com.syncstock.inventory.dto.ImportRequest;
import com.syncstock.inventory.dto.StockItemRequest;
import com.syncstock.inventory.repository.*;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;

import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ReceiptRetryTest {
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"uk_import_receipts_code", "PUBLIC.UK_IMPORT_RECEIPTS_CODE_INDEX_A"})
    void idempotentCreationRetriesGeneratedCodeCollisionInANewTransaction(String constraint) {
        var supplier = mock(com.syncstock.inventory.client.SupplierClient.class);
        when(supplier.requireActive(1)).thenReturn(new com.syncstock.inventory.client.SupplierClient.Supplier(1, "Supplier", true));
        ReceiptIdempotencyService idempotency = mock(ReceiptIdempotencyService.class);
        var service = spy(new InventoryService(mock(ProductRepository.class), mock(ImportReceiptRepository.class),
                mock(ExportReceiptRepository.class), mock(StockTransactionRepository.class),
                mock(ImportOutbox.class),
                mock(org.springframework.context.ApplicationEventPublisher.class), mock(PlatformTransactionManager.class), idempotency, supplier));
        var failure = new DataIntegrityViolationException("duplicate receipt code",
                new ConstraintViolationException("duplicate receipt code", new SQLException("duplicate", "23505"), constraint));
        var expected = com.syncstock.inventory.dto.ReceiptResponse.builder().receiptId(9).build();
        when(idempotency.execute(any(), any(), any(), any(), any())).thenThrow(failure).thenReturn(expected);
        var request = ImportRequest.builder().supplierId(1).items(List.of(StockItemRequest.builder().productId(1).quantity(1).price(java.math.BigDecimal.ZERO).build())).build();
        String key = java.util.UUID.randomUUID().toString();
        assertSame(expected, service.importStock(request, 1, key));
        verify(idempotency, times(2)).execute(eq(1), eq("IMPORT"), eq(key), same(request), any());
        verify(service, times(2)).generateReceiptCode("PN");
    }

    @Test
    void unrelatedConstraintIsNotRetriedOrTranslatedToCodeCollision() {
        var supplier = mock(com.syncstock.inventory.client.SupplierClient.class);
        when(supplier.requireActive(1)).thenReturn(new com.syncstock.inventory.client.SupplierClient.Supplier(1, "Supplier", true));
        ImportReceiptRepository receipts = mock(ImportReceiptRepository.class);
        PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
        TransactionStatus status = mock(TransactionStatus.class);
        when(manager.getTransaction(any(TransactionDefinition.class))).thenReturn(status);
        InventoryService service = spy(new InventoryService(mock(ProductRepository.class), receipts,
                mock(ExportReceiptRepository.class), mock(StockTransactionRepository.class),
                mock(ImportOutbox.class),
                mock(org.springframework.context.ApplicationEventPublisher.class), manager, mock(ReceiptIdempotencyService.class), supplier));
        DataIntegrityViolationException failure = new DataIntegrityViolationException("check failed",
                new ConstraintViolationException("check failed", new SQLException("check failed"), "another_constraint"));
        when(receipts.save(any())).thenThrow(failure);
        ImportRequest request = ImportRequest.builder().supplierId(1).items(List.of(
                StockItemRequest.builder().productId(1).quantity(1).price(java.math.BigDecimal.ZERO).build())).build();
        assertSame(failure, assertThrows(DataIntegrityViolationException.class, () -> service.importStock(request)));
        verify(service, times(1)).generateReceiptCode("PN");
        verify(manager).rollback(status);
        verify(manager, never()).commit(any());
    }
}
