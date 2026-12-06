package com.syncstock.supplier.service;

import com.syncstock.supplier.dto.InventoryHistoryDto;
import com.syncstock.supplier.entity.SupplierInfo;
import com.syncstock.supplier.repository.SupplierRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Component chuyên trách cập nhật thống kê nhà cung cấp trong {@code supplier_db}
 * trong phạm vi transaction ngắn, tách biệt hoàn toàn khỏi lời gọi HTTP sang
 * {@code inventory-service}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SupplierAnalyticsUpdater {

    private final SupplierRepository supplierRepository;

    @Transactional
    public List<SupplierInfo> recomputeAndPersist(List<InventoryHistoryDto> importTransactions) {
        Map<Integer, List<InventoryHistoryDto>> grouped = importTransactions.stream()
                .collect(Collectors.groupingBy(InventoryHistoryDto::getSupplierId));

        List<SupplierInfo> suppliers = supplierRepository.findAllByOrderByNameAsc();

        for (SupplierInfo supplier : suppliers) {
            List<InventoryHistoryDto> supplierTxs = grouped.get(supplier.getId());

            if (supplierTxs == null || supplierTxs.isEmpty()) {
                supplier.setTotalTransactions(0);
                supplier.setTotalImportValue(BigDecimal.ZERO);
                supplier.setReliabilityScore(Boolean.TRUE.equals(supplier.getIsActive())
                        ? new BigDecimal("50.00")
                        : new BigDecimal("25.00"));
                supplier.setLastTransactionAt(null);
                continue;
            }

            int count = supplierTxs.size();
            BigDecimal totalValue = supplierTxs.stream()
                    .map(this::resolveAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            LocalDateTime lastDate = supplierTxs.stream()
                    .map(this::resolveDate)
                    .filter(Objects::nonNull)
                    .max(LocalDateTime::compareTo)
                    .orElse(null);

            BigDecimal reliabilityScore = calculateReliabilityScore(supplier, count, totalValue, lastDate);

            supplier.setTotalTransactions(count);
            supplier.setTotalImportValue(totalValue);
            supplier.setLastTransactionAt(lastDate);
            supplier.setReliabilityScore(reliabilityScore);
        }

        List<SupplierInfo> savedSuppliers = supplierRepository.saveAll(suppliers);
        log.info("Computed analytics for {} suppliers based on {} import transactions.",
                savedSuppliers.size(), importTransactions.size());
        return savedSuppliers;
    }

    private BigDecimal calculateReliabilityScore(SupplierInfo supplier, int count, BigDecimal totalValue, LocalDateTime lastDate) {
        double ageDays = 0.0;
        if (lastDate != null) {
            long seconds = Duration.between(lastDate, LocalDateTime.now()).getSeconds();
            ageDays = Math.max(0.0, seconds / 86400.0);
        }

        double activityScore = Math.min(50.0, count * 2.0);
        double totalValDouble = totalValue != null ? totalValue.doubleValue() : 0.0;
        double valueScore = Math.min(30.0, (totalValDouble / 100_000_000.0) * 30.0);
        double recencyScore = ageDays <= 30.0 ? 20.0 : (ageDays <= 90.0 ? 12.0 : 6.0);

        double score = activityScore + valueScore + recencyScore;
        if (Boolean.FALSE.equals(supplier.getIsActive())) {
            score *= 0.5;
        }

        double clampedScore = Math.clamp(score, 0.0, 100.0);
        return BigDecimal.valueOf(clampedScore).setScale(2, RoundingMode.HALF_UP);
    }

    private LocalDateTime resolveDate(InventoryHistoryDto item) {
        if (item.getDate() != null) {
            return item.getDate();
        }
        return item.getTransactionDate();
    }

    private BigDecimal resolveAmount(InventoryHistoryDto item) {
        if (item.getTotalAmount() != null && item.getTotalAmount().compareTo(BigDecimal.ZERO) > 0) {
            return item.getTotalAmount();
        }

        if (item.getUnitPrice() != null && item.getQuantity() != null
                && item.getUnitPrice().compareTo(BigDecimal.ZERO) > 0 && item.getQuantity() > 0) {
            return item.getUnitPrice().multiply(BigDecimal.valueOf(item.getQuantity()));
        }

        return BigDecimal.ZERO;
    }
}
