package com.syncstock.inventory.messaging;

import com.syncstock.inventory.config.RabbitMQConfig;
import com.syncstock.inventory.event.ImportCompletedEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.net.ConnectException;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ImportEventPublisherTest {

    @Mock
    private RabbitTemplate rabbitTemplate;

    @InjectMocks
    private ImportEventPublisher publisher;

    @Test
    @DisplayName("handleImportCompleted: Event hợp lệ -> gọi RabbitTemplate.convertAndSend đúng exchange & routing key")
    void handleImportCompleted_ValidEvent_ShouldSendToRabbitMQ() {
        ImportCompletedEvent event = ImportCompletedEvent.builder()
                .receiptId(101)
                .supplierId(1)
                .totalImportAmount(BigDecimal.valueOf(50_000_000))
                .importDate(LocalDateTime.now())
                .build();

        publisher.handleImportCompleted(event);

        verify(rabbitTemplate).convertAndSend(
                eq(RabbitMQConfig.EXCHANGE_NAME),
                eq(RabbitMQConfig.IMPORT_ROUTING_KEY),
                eq(event)
        );
    }

    @Test
    @DisplayName("handleImportCompleted: RabbitMQ lỗi -> bắt exception an toàn, không ném ra ngoài")
    void handleImportCompleted_RabbitMQFails_ShouldCatchAndNotRethrow() {
        ImportCompletedEvent event = ImportCompletedEvent.builder()
                .receiptId(102)
                .supplierId(1)
                .totalImportAmount(BigDecimal.valueOf(10_000_000))
                .importDate(LocalDateTime.now())
                .build();

        doThrow(new AmqpConnectException(new ConnectException("RabbitMQ unavailable")))
                .when(rabbitTemplate).convertAndSend(any(String.class), any(String.class), any(Object.class));

        assertDoesNotThrow(() -> publisher.handleImportCompleted(event));
    }

    @Test
    @DisplayName("handleImportCompleted: Event null hoặc thiếu supplierId -> bỏ qua không gọi RabbitTemplate")
    void handleImportCompleted_NullOrMissingSupplier_ShouldSkip() {
        publisher.handleImportCompleted(null);
        publisher.handleImportCompleted(ImportCompletedEvent.builder().receiptId(103).supplierId(null).build());

        verify(rabbitTemplate, never()).convertAndSend(any(String.class), any(String.class), any(Object.class));
    }

    @Test
    @DisplayName("C-06: handleImportCompleted phải dùng @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)")
    void handleImportCompleted_ShouldBeAnnotatedWithAfterCommit() throws NoSuchMethodException {
        Method method = ImportEventPublisher.class.getMethod("handleImportCompleted", ImportCompletedEvent.class);
        TransactionalEventListener annotation = method.getAnnotation(TransactionalEventListener.class);

        assertNotNull(annotation);
        assertEquals(TransactionPhase.AFTER_COMMIT, annotation.phase());
    }
}
