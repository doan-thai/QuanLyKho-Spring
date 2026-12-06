package com.syncstock.inventory.messaging;

import com.syncstock.inventory.config.RabbitMQConfig;
import com.syncstock.inventory.event.ImportCompletedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Lắng nghe sự kiện nội bộ {@link ImportCompletedEvent} sau khi transaction
 * nhập kho trên {@code warehouse_db} đã COMMIT thành công, rồi mới gửi message
 * sang RabbitMQ để tránh giữ DB connection trong lúc I/O mạng và tránh phát sự
 * kiện cho giao dịch bị rollback.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ImportEventPublisher {

    private final RabbitTemplate rabbitTemplate;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handleImportCompleted(ImportCompletedEvent event) {
        if (event == null || event.getSupplierId() == null) {
            return;
        }
        try {
            rabbitTemplate.convertAndSend(
                    RabbitMQConfig.EXCHANGE_NAME,
                    RabbitMQConfig.IMPORT_ROUTING_KEY,
                    event
            );
            log.info("Published ImportCompletedEvent for receipt #{} -> supplierId={}, amount={}",
                    event.getReceiptId(), event.getSupplierId(), event.getTotalImportAmount());
        } catch (Exception ex) {
            log.warn("[RabbitMQ] Failed to publish ImportCompletedEvent for receipt #{}: {}",
                    event.getReceiptId(), ex.getMessage());
        }
    }
}
