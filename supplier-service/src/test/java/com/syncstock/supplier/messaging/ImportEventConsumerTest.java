package com.syncstock.supplier.messaging;

import com.syncstock.supplier.entity.SupplierInfo;
import com.syncstock.supplier.event.ImportCompletedEvent;
import com.syncstock.supplier.repository.ProcessedEventRepository;
import com.syncstock.supplier.repository.SupplierRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ImportEventConsumerTest {

    @Mock
    private SupplierRepository supplierRepository;

    @Mock
    private ProcessedEventRepository processedEventRepository;

    @InjectMocks
    private ImportEventConsumer consumer;

    private SupplierInfo supplier;

    @BeforeEach
    void setUp() {
        lenient().when(processedEventRepository.existsById(anyInt())).thenReturn(false);

        supplier = SupplierInfo.builder()
                .id(1)
                .name("Công ty ABC")
                .phone("0900000001")
                .isActive(true)
                .createdAt(LocalDateTime.of(2026, 1, 1, 0, 0))
                .totalTransactions(2)
                .totalImportValue(new BigDecimal("50000000"))
                .reliabilityScore(new BigDecimal("30.00"))
                .lastTransactionAt(null)
                .build();
    }

    @Test
    @DisplayName("handleImportCompleted: Event hợp lệ -> cộng dồn transactions, value và tính lại score")
    void handleImportCompleted_ValidEvent_ShouldUpdateSupplier() {
        ImportCompletedEvent event = ImportCompletedEvent.builder()
                .receiptId(100)
                .supplierId(1)
                .totalImportAmount(new BigDecimal("50000000")) // +50M
                .importDate(LocalDateTime.now().minusDays(5))
                .build();

        when(supplierRepository.findByIdForUpdate(1)).thenReturn(Optional.of(supplier));
        when(supplierRepository.saveAndFlush(any(SupplierInfo.class))).thenAnswer(i -> i.getArgument(0));

        consumer.handleImportCompleted(event);

        ArgumentCaptor<SupplierInfo> captor = ArgumentCaptor.forClass(SupplierInfo.class);
        verify(supplierRepository).saveAndFlush(captor.capture());

        SupplierInfo saved = captor.getValue();
        assertEquals(3, saved.getTotalTransactions());   // 2 + 1
        assertEquals(new BigDecimal("100000000"), saved.getTotalImportValue()); // 50M + 50M
        assertNotNull(saved.getLastTransactionAt());
        // score phải > 0
        assertTrue(saved.getReliabilityScore().compareTo(BigDecimal.ZERO) > 0);
        verify(processedEventRepository).insertMarker(anyInt(), any());
    }

    @Test
    @DisplayName("handleImportCompleted: supplierId không tồn tại -> từ chối không requeue")
    void handleImportCompleted_SupplierNotFound_ShouldReject() {
        ImportCompletedEvent event = ImportCompletedEvent.builder()
                .receiptId(101)
                .supplierId(999)
                .totalImportAmount(BigDecimal.valueOf(10_000_000))
                .importDate(LocalDateTime.now())
                .build();

        when(supplierRepository.findByIdForUpdate(999)).thenReturn(Optional.empty());

        assertThrows(org.springframework.amqp.AmqpRejectAndDontRequeueException.class, () -> consumer.handleImportCompleted(event));

        verify(supplierRepository, never()).saveAndFlush(any());
        verify(processedEventRepository, never()).insertMarker(anyInt(), any());
    }

    @Test
    @DisplayName("handleImportCompleted: Event null hoặc supplierId null -> từ chối không requeue")
    void handleImportCompleted_NullEvent_ShouldReject() {
        assertThrows(org.springframework.amqp.AmqpRejectAndDontRequeueException.class, () -> consumer.handleImportCompleted(null));
        verify(supplierRepository, never()).findByIdForUpdate(any());
        verify(supplierRepository, never()).saveAndFlush(any());

        ImportCompletedEvent noSupplier = ImportCompletedEvent.builder()
                .receiptId(102)
                .supplierId(null)
                .build();
        assertThrows(org.springframework.amqp.AmqpRejectAndDontRequeueException.class, () -> consumer.handleImportCompleted(noSupplier));
        verify(supplierRepository, never()).findByIdForUpdate(any());
    }

    @Test
    @DisplayName("handleImportCompleted: Nhà cung cấp không hoạt động -> score bị nhân 0.5")
    void handleImportCompleted_InactiveSupplier_ShouldHalveScore() {
        supplier.setIsActive(false);
        supplier.setTotalTransactions(0);
        supplier.setTotalImportValue(BigDecimal.ZERO);

        ImportCompletedEvent event = ImportCompletedEvent.builder()
                .receiptId(103)
                .supplierId(1)
                .totalImportAmount(BigDecimal.valueOf(200_000_000)) // 200M -> valueScore = 30
                .importDate(LocalDateTime.now().minusDays(5))      // recencyScore = 20
                .build();

        when(supplierRepository.findByIdForUpdate(1)).thenReturn(Optional.of(supplier));
        when(supplierRepository.saveAndFlush(any(SupplierInfo.class))).thenAnswer(i -> i.getArgument(0));

        consumer.handleImportCompleted(event);

        ArgumentCaptor<SupplierInfo> captor = ArgumentCaptor.forClass(SupplierInfo.class);
        verify(supplierRepository).saveAndFlush(captor.capture());

        // count=1 -> activity=2, value=200M->30, recency<=30->20 => score=(2+30+20)*0.5=26.0
        BigDecimal score = captor.getValue().getReliabilityScore();
        assertEquals(new BigDecimal("26.00"), score);
        verify(processedEventRepository).insertMarker(anyInt(), any());
    }

    @Test
    @DisplayName("handleImportCompleted: Event đã xử lý trước đó (nhận trùng) -> Bỏ qua không cập nhật lại")
    void handleImportCompleted_DuplicateEvent_ShouldSkipAndNotUpdateSupplier() {
        ImportCompletedEvent event = ImportCompletedEvent.builder()
                .receiptId(999)
                .supplierId(1)
                .totalImportAmount(BigDecimal.valueOf(50_000_000))
                .importDate(LocalDateTime.now())
                .build();

        when(supplierRepository.findByIdForUpdate(1)).thenReturn(Optional.of(supplier));
        when(processedEventRepository.existsById(999)).thenReturn(true);

        consumer.handleImportCompleted(event);

        verify(supplierRepository).findByIdForUpdate(1);
        verify(supplierRepository, never()).saveAndFlush(any());
        verify(processedEventRepository, never()).insertMarker(anyInt(), any());
    }
    @Test
    void oldDateRetainsLatestDate() {
        LocalDateTime latest = LocalDateTime.now();
        supplier.setLastTransactionAt(latest);
        when(supplierRepository.findByIdForUpdate(1)).thenReturn(Optional.of(supplier));
        consumer.handleImportCompleted(ImportCompletedEvent.builder().receiptId(42).supplierId(1)
                .totalImportAmount(BigDecimal.TEN).importDate(latest.minusDays(10)).build());
        assertEquals(latest, supplier.getLastTransactionAt());
    }

    @Test
    void invalidAmountsAndDatesAreRejectedWithoutDatabaseWrites() {
        for (BigDecimal amount : new BigDecimal[]{null, new BigDecimal("-1"), new BigDecimal("0.001"),
                new BigDecimal("10000000000000000")}) {
            ImportCompletedEvent event = ImportCompletedEvent.builder().receiptId(1).supplierId(1)
                    .totalImportAmount(amount).importDate(LocalDateTime.now()).build();
            assertThrows(org.springframework.amqp.AmqpRejectAndDontRequeueException.class,
                    () -> consumer.handleImportCompleted(event));
        }
        assertThrows(org.springframework.amqp.AmqpRejectAndDontRequeueException.class,
                () -> consumer.handleImportCompleted(ImportCompletedEvent.builder().receiptId(1).supplierId(1)
                        .totalImportAmount(BigDecimal.TEN).build()));
        verifyNoInteractions(supplierRepository);
    }

    @Test
    void databaseFailureIsPropagated() {
        when(supplierRepository.findByIdForUpdate(1)).thenThrow(
                new org.springframework.dao.CannotAcquireLockException("retry"));
        assertThrows(org.springframework.dao.CannotAcquireLockException.class,
                () -> consumer.handleImportCompleted(ImportCompletedEvent.builder().receiptId(1).supplierId(1)
                        .totalImportAmount(BigDecimal.TEN).importDate(LocalDateTime.now()).build()));
    }

    @Test
    void errorHandlerRejectsDataErrorsAndPropagatesTransientErrors() throws Exception {
        var handler = new com.syncstock.supplier.config.RabbitMQConfig().importEventErrorHandler();
        var data = new org.springframework.amqp.rabbit.support.ListenerExecutionFailedException("failed",
                new org.springframework.dao.DataIntegrityViolationException("constraint"));
        assertThrows(org.springframework.amqp.AmqpRejectAndDontRequeueException.class,
                () -> handler.handleError(null, null, data));
        var transientError = new org.springframework.amqp.rabbit.support.ListenerExecutionFailedException("failed",
                new org.springframework.dao.CannotAcquireLockException("retry"));
        assertSame(transientError, assertThrows(
                org.springframework.amqp.rabbit.support.ListenerExecutionFailedException.class,
                () -> handler.handleError(null, null, transientError)));
    }
}
