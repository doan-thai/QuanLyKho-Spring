package com.syncstock.supplier.messaging;

import com.syncstock.supplier.entity.SupplierInfo;
import com.syncstock.supplier.event.ImportCompletedEvent;
import com.syncstock.supplier.repository.ProcessedEventRepository;
import com.syncstock.supplier.repository.SupplierRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest
@Import(ImportEventConsumer.class)
@TestPropertySource(properties = {
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
class ImportEventConsumerIdempotencyTest {

    @Autowired
    private ImportEventConsumer importEventConsumer;

    @Autowired
    private SupplierRepository supplierRepository;

    @Autowired
    private ProcessedEventRepository processedEventRepository;

    @Test
    @DisplayName("H-08 (H2 JPA): Giao trùng cùng receiptId 2 lần -> chỉ cộng dồn 1 lần và lưu 1 bản ghi processed_events")
    void handleImportCompleted_DuplicateDeliveryInDb_ShouldBeIdempotent() {
        SupplierInfo supplier = supplierRepository.saveAndFlush(SupplierInfo.builder()
                .name("NCC Idempotent")
                .phone("0901234567")
                .isActive(true)
                .totalTransactions(0)
                .totalImportValue(BigDecimal.ZERO)
                .reliabilityScore(new BigDecimal("50.00"))
                .build());

        ImportCompletedEvent duplicateEvent = ImportCompletedEvent.builder()
                .receiptId(5001)
                .supplierId(supplier.getId())
                .totalImportAmount(new BigDecimal("50000000"))
                .importDate(LocalDateTime.now().minusDays(1))
                .build();

        importEventConsumer.handleImportCompleted(duplicateEvent);
        importEventConsumer.handleImportCompleted(duplicateEvent);

        SupplierInfo reloaded = supplierRepository.findById(supplier.getId()).orElseThrow();
        assertEquals(1, reloaded.getTotalTransactions());
        assertEquals(0, new BigDecimal("50000000").compareTo(reloaded.getTotalImportValue()));
        assertEquals(1L, processedEventRepository.count());
        assertTrue(processedEventRepository.existsByReceiptId(5001));
    }

    @Test
    @DisplayName("H-08 (H2 JPA): 2 receiptId khác nhau -> xử lý đầy đủ cả 2 và lưu 2 bản ghi processed_events")
    void handleImportCompleted_DistinctReceipts_ShouldAccumulateBoth() {
        SupplierInfo supplier = supplierRepository.saveAndFlush(SupplierInfo.builder()
                .name("NCC Distinct")
                .phone("0907654321")
                .isActive(true)
                .totalTransactions(0)
                .totalImportValue(BigDecimal.ZERO)
                .reliabilityScore(new BigDecimal("50.00"))
                .build());

        ImportCompletedEvent first = ImportCompletedEvent.builder()
                .receiptId(5002)
                .supplierId(supplier.getId())
                .totalImportAmount(new BigDecimal("20000000"))
                .importDate(LocalDateTime.now().minusDays(2))
                .build();

        ImportCompletedEvent second = ImportCompletedEvent.builder()
                .receiptId(5003)
                .supplierId(supplier.getId())
                .totalImportAmount(new BigDecimal("30000000"))
                .importDate(LocalDateTime.now().minusDays(1))
                .build();

        importEventConsumer.handleImportCompleted(first);
        importEventConsumer.handleImportCompleted(second);

        SupplierInfo reloaded = supplierRepository.findById(supplier.getId()).orElseThrow();
        assertEquals(2, reloaded.getTotalTransactions());
        assertEquals(0, new BigDecimal("50000000").compareTo(reloaded.getTotalImportValue()));
        assertEquals(2L, processedEventRepository.count());
    }
}
