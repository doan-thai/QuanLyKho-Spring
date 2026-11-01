package com.syncstock.supplier.repository;

import com.syncstock.supplier.entity.ProcessedEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDateTime;
import org.springframework.stereotype.Repository;

@Repository
public interface ProcessedEventRepository extends JpaRepository<ProcessedEvent, Integer> {
    @Query(value = "SELECT id FROM supplier_analytics_control WHERE id=1 FOR SHARE", nativeQuery = true)
    Integer lockAnalytics();

    @Query(value = "SELECT id FROM supplier_analytics_control WHERE id=1 FOR UPDATE", nativeQuery = true)
    Integer lockAnalyticsForRebuild();

    interface Contribution {
        Integer getSupplierId();
        java.math.BigDecimal getTotalImportAmount();
        LocalDateTime getImportDate();
    }

    @Query(value = "SELECT supplier_id AS supplierId,total_import_amount AS totalImportAmount,import_date AS importDate " +
            "FROM supplier_import_contributions WHERE receipt_id=:receiptId", nativeQuery = true)
    java.util.Optional<Contribution> findContribution(@Param("receiptId") Integer receiptId);

    @Modifying
    @Query(value = "INSERT INTO supplier_import_contributions " +
            "(receipt_id,supplier_id,total_import_amount,import_date) VALUES (:receiptId,:supplierId,:amount,:date)", nativeQuery = true)
    void insertContribution(@Param("receiptId") Integer receiptId, @Param("supplierId") Integer supplierId,
                            @Param("amount") java.math.BigDecimal amount, @Param("date") LocalDateTime date);

    boolean existsByReceiptId(Integer receiptId);

    // Never merge a marker: a conflicting receipt must fail the entire transaction.
    @Modifying
    @Query(value =
            "INSERT INTO processed_events (receipt_id, processed_at) VALUES (:receiptId, :processedAt)",
            nativeQuery = true)
    void insertMarker(@Param("receiptId") Integer receiptId,
                      @Param("processedAt") LocalDateTime processedAt);
}

