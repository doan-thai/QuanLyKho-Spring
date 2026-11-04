package com.syncstock.supplier.messaging;

import com.syncstock.common.time.BusinessTime;
import com.syncstock.supplier.config.RabbitMQConfig;
import com.syncstock.supplier.entity.SupplierInfo;
import com.syncstock.supplier.event.ImportCompletedEvent;
import com.syncstock.supplier.repository.ProcessedEventRepository;
import com.syncstock.supplier.repository.SupplierRepository;
import com.syncstock.supplier.service.ReliabilityScore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * Consumer nhận sự kiện ImportCompletedEvent từ inventory-service qua RabbitMQ.
 * Cập nhật analytics của nhà cung cấp trong supplier_db một cách bất đồng bộ,
 * không cần người dùng phải gọi API /api/supplier/analytics.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ImportEventConsumer {

    private final SupplierRepository supplierRepository;
    private final ProcessedEventRepository processedEventRepository;

    @RabbitListener(queues = RabbitMQConfig.IMPORT_QUEUE, errorHandler = "importEventErrorHandler")
    @Transactional
    public void handleImportCompleted(ImportCompletedEvent event) {
        if (event == null || event.getSupplierId() == null || event.getSupplierId() <= 0
                || event.getReceiptId() == null || event.getReceiptId() <= 0
                || event.getTotalImportAmount() == null || event.getTotalImportAmount().signum() < 0
                || event.getTotalImportAmount().stripTrailingZeros().scale() > 2
                || event.getTotalImportAmount().compareTo(new BigDecimal("9999999999999999.99")) > 0
                || event.getImportDate() == null) {
            throw new AmqpRejectAndDontRequeueException("Invalid import event");
        }
        processedEventRepository.lockAnalytics();
        // Serialize aggregation across replicas before reading the idempotency marker.
        Optional<SupplierInfo> optSupplier = supplierRepository.findByIdForUpdate(event.getSupplierId());
        if (optSupplier.isEmpty()) {
            throw new AmqpRejectAndDontRequeueException("Supplier does not exist");
        }
        if (processedEventRepository.existsById(event.getReceiptId())) {
            processedEventRepository.findContribution(event.getReceiptId()).ifPresent(previous -> {
                if (!previous.getSupplierId().equals(event.getSupplierId())
                        || previous.getTotalImportAmount().compareTo(event.getTotalImportAmount()) != 0
                        || !previous.getImportDate().equals(event.getImportDate())) {
                    throw new AmqpRejectAndDontRequeueException("Conflicting receipt; reconcile inventory source");
                }
            });
            return;
        }
        SupplierInfo supplier = optSupplier.get();

        // Cộng dồn số giao dịch
        int newCount = Math.addExact(supplier.getTotalTransactions(), 1);

        // Cộng dồn tổng giá trị nhập
        BigDecimal newTotalValue = supplier.getTotalImportValue().add(event.getTotalImportAmount());
        LocalDateTime lastTx = supplier.getLastTransactionAt();
        if (lastTx == null || event.getImportDate().isAfter(lastTx)) {
            lastTx = event.getImportDate();
        }
        // Tính lại reliabilityScore
        BigDecimal newScore = ReliabilityScore.calculate(supplier.getIsActive(), newCount, newTotalValue, lastTx, BusinessTime.now());

        supplier.setTotalTransactions(newCount);
        supplier.setTotalImportValue(newTotalValue);
        supplier.setLastTransactionAt(lastTx);
        supplier.setReliabilityScore(newScore);

        supplierRepository.saveAndFlush(supplier);

        // Lưu vết event đã xử lý thành công để đảm bảo Idempotency
        processedEventRepository.insertContribution(event.getReceiptId(), event.getSupplierId(),
                event.getTotalImportAmount(), event.getImportDate());
        processedEventRepository.insertMarker(event.getReceiptId(), BusinessTime.now());

        log.info("[RabbitMQ] Updated supplier #{} ({}): transactions={}, totalValue={}, score={}",
                supplier.getId(), supplier.getName(), newCount, newTotalValue, newScore);
    }

}
