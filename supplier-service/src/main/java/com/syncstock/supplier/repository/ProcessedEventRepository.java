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
    boolean existsByReceiptId(Integer receiptId);

    // Never merge a marker: a conflicting receipt must fail the entire transaction.
    @Modifying
    @Query(value =
            "INSERT INTO processed_events (receipt_id, processed_at) VALUES (:receiptId, :processedAt)",
            nativeQuery = true)
    void insertMarker(@Param("receiptId") Integer receiptId,
                      @Param("processedAt") LocalDateTime processedAt);
}

