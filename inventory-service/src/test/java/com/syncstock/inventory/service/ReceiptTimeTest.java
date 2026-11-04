package com.syncstock.inventory.service;

import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.syncstock.common.time.BusinessTime;
import com.syncstock.inventory.dto.*;
import com.syncstock.inventory.entity.*;
import com.syncstock.inventory.event.ImportCompletedEvent;
import com.syncstock.inventory.repository.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.*;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ReceiptTimeTest {
    private static java.util.TimeZone originalZone;

    @org.junit.jupiter.api.BeforeAll
    static void useUtcJvm() {
        originalZone = java.util.TimeZone.getDefault();
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"));
    }

    @org.junit.jupiter.api.AfterAll
    static void restoreJvmZone() {
        java.util.TimeZone.setDefault(originalZone);
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-10-31T16:59:59Z", "2026-10-31T17:00:00Z"})
    void receiptHistoryResponseAndEventShareOneVietnamTimestamp(String instant) throws Exception {
        assertEquals(ZoneOffset.UTC, ZoneId.systemDefault().normalized());
        var clock = Clock.fixed(Instant.parse(instant), ZoneOffset.UTC);
        var expected = BusinessTime.now(clock);
        var products = mock(ProductRepository.class);
        var imports = mock(ImportReceiptRepository.class);
        var exports = mock(ExportReceiptRepository.class);
        var history = mock(StockTransactionRepository.class);
        var publisher = mock(ApplicationEventPublisher.class);
        var supplier = mock(com.syncstock.inventory.client.SupplierClient.class);
        when(supplier.requireActive(1)).thenReturn(new com.syncstock.inventory.client.SupplierClient.Supplier(1, "Supplier", true));
        var service = new InventoryService(products, imports, exports, history,
                mock(ImportOutbox.class), publisher, mock(PlatformTransactionManager.class), mock(ReceiptIdempotencyService.class), supplier);
        when(products.findById(1)).thenReturn(Optional.of(Product.builder().id(1).stock(20).build()));
        when(imports.save(any())).thenAnswer(i -> { ImportReceipt r = i.getArgument(0); r.setId(1); return r; });
        when(exports.save(any())).thenAnswer(i -> { ExportReceipt r = i.getArgument(0); r.setId(2); return r; });
        var item = StockItemRequest.builder().productId(1).quantity(1).price(java.math.BigDecimal.ZERO).build();
        try (var time = mockStatic(BusinessTime.class)) {
            // A second read would cross the date boundary: each receipt must only read once.
            time.when(BusinessTime::now).thenReturn(expected, expected.plusSeconds(1));
            var response = service.importStock(ImportRequest.builder().code("PN-TIME").supplierId(1)
                    .items(List.of(item, item)).build());
            assertEquals(expected, response.getDate());
            time.verify(BusinessTime::now, times(1));
            verify(imports).save(argThat(r -> expected.equals(r.getImportDate())));
            verify(history, times(2)).save(argThat(t -> expected.equals(t.getTransactionDate())));
            verify(publisher).publishEvent(argThat((ImportCompletedEvent e) -> expected.equals(e.getImportDate())));
            var mapper = JsonMapper.builder().addModule(new JavaTimeModule())
                    .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).build();
            var json = mapper.readTree(mapper.writeValueAsString(response));
            assertEquals(expected, LocalDateTime.parse(json.get("date").asText()));
            assertEquals(1, json.get("receiptId").asInt());
            assertEquals(1, json.get("ReceiptId").asInt());
            assertFalse(json.get("date").asText().endsWith("Z"));
        }
        clearInvocations(history);
        try (var time = mockStatic(BusinessTime.class)) {
            time.when(BusinessTime::now).thenReturn(expected, expected.plusSeconds(1));
            var response = service.exportStock(ExportRequest.builder().code("PX-TIME").items(List.of(item)).build());
            assertEquals(expected, response.getDate());
            time.verify(BusinessTime::now, times(1));
            verify(exports).save(argThat(r -> expected.equals(r.getExportDate())));
            verify(history).save(argThat(t -> expected.equals(t.getTransactionDate())));
        }
    }
}
