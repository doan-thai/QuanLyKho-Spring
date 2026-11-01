package com.syncstock.supplier.service;

import com.syncstock.common.time.BusinessTime;
import com.syncstock.supplier.client.InventoryAnalyticsClient;
import com.syncstock.supplier.dto.SupplierUpsertRequest;
import com.syncstock.supplier.entity.SupplierInfo;
import com.syncstock.supplier.event.ImportCompletedEvent;
import com.syncstock.supplier.messaging.ImportEventConsumer;
import com.syncstock.supplier.repository.ProcessedEventRepository;
import com.syncstock.supplier.repository.SupplierRepository;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.*;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class SupplierTimeTest {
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
    void creationProcessingAndEventUseSameVietnamConvention(String instant) {
        assertEquals(ZoneOffset.UTC, ZoneId.systemDefault().normalized());
        var clock = Clock.fixed(Instant.parse(instant), ZoneOffset.UTC);
        var expected = BusinessTime.now(clock);
        var suppliers = mock(SupplierRepository.class);
        var processed = mock(ProcessedEventRepository.class);
        when(suppliers.save(any())).thenAnswer(i -> i.getArgument(0));
        try (var time = mockStatic(BusinessTime.class)) {
            time.when(BusinessTime::now).thenReturn(expected);
            var service = new SupplierService(suppliers, mock(InventoryAnalyticsClient.class));
            var created = service.create(SupplierUpsertRequest.builder().name("Supplier").phone("0900000000").build());
            assertEquals(expected, created.getCreatedAt());
            var entity = SupplierInfo.builder().build();
            entity.prePersist();
            assertEquals(expected, entity.getCreatedAt());
            entity.setCreatedAt(expected.minusYears(1));
            entity.prePersist();
            assertEquals(expected.minusYears(1), entity.getCreatedAt(), "Never reinterpret existing values");

            created.setId(1);
            when(suppliers.findByIdForUpdate(1)).thenReturn(Optional.of(created));
            var consumer = new ImportEventConsumer(suppliers, processed);
            var eventTime = expected.minusDays(1);
            consumer.handleImportCompleted(ImportCompletedEvent.builder().receiptId(11).supplierId(1)
                    .totalImportAmount(java.math.BigDecimal.TEN).importDate(eventTime).build());
            assertEquals(eventTime, created.getLastTransactionAt(), "An event is already local Vietnam time");
            verify(processed).insertMarker(eq(11), eq(expected));
            assertThrows(org.springframework.amqp.AmqpRejectAndDontRequeueException.class,
                    () -> consumer.handleImportCompleted(ImportCompletedEvent.builder().receiptId(12).supplierId(1)
                            .totalImportAmount(java.math.BigDecimal.TEN).build()));
            assertEquals(eventTime, created.getLastTransactionAt(), "Rejected event must preserve the last valid date");
        }
    }
}
