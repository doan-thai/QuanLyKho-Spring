package com.syncstock.inventory.repository;

import com.syncstock.inventory.dto.StockTransactionResponse;
import com.syncstock.inventory.entity.StockTransaction;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;
import org.springframework.data.repository.query.Param;
import java.time.LocalDateTime;

import java.util.List;

@Repository
public interface StockTransactionRepository extends JpaRepository<StockTransaction, Integer> {

    @Query("SELECT new com.syncstock.inventory.dto.StockTransactionResponse(" +
           "t.id, t.productId, p.name, p.sku, t.quantity, t.unitPrice, t.supplierId, " +
           "t.transactionType, t.transactionDate, t.note) " +
           "FROM StockTransaction t LEFT JOIN Product p ON t.productId = p.id " +
           "ORDER BY t.transactionDate DESC, t.id DESC")
    List<StockTransactionResponse> findTransactionHistory(Pageable pageable);

    @Query(value = "SELECT new com.syncstock.inventory.dto.StockTransactionResponse(" +
           "t.id, t.productId, p.name, p.sku, t.quantity, t.unitPrice, t.supplierId, " +
           "t.transactionType, t.transactionDate, t.note) " +
           "FROM StockTransaction t LEFT JOIN Product p ON t.productId = p.id " +
           "ORDER BY t.transactionDate DESC, t.id DESC",
           countQuery = "SELECT count(t) FROM StockTransaction t")
    Page<StockTransactionResponse> findTransactionHistoryPage(Pageable pageable);

    @Query(value = "SELECT new com.syncstock.inventory.dto.StockTransactionResponse(" +
           "t.id, t.productId, p.name, p.sku, t.quantity, t.unitPrice, t.supplierId, " +
           "t.transactionType, t.transactionDate, t.note) " +
           "FROM StockTransaction t LEFT JOIN Product p ON t.productId = p.id " +
           "WHERE (:fromDate IS NULL OR t.transactionDate >= :fromDate) " +
           "AND (:toDate IS NULL OR t.transactionDate <= :toDate) " +
           "AND (:type IS NULL OR UPPER(t.transactionType) = :type) ORDER BY t.transactionDate DESC, t.id DESC",
           countQuery = "SELECT count(t) FROM StockTransaction t WHERE (:fromDate IS NULL OR t.transactionDate >= :fromDate) " +
           "AND (:toDate IS NULL OR t.transactionDate <= :toDate) " +
           "AND (:type IS NULL OR UPPER(t.transactionType) = :type) ")
    Page<StockTransactionResponse> findFilteredHistory(
            @Param("fromDate") LocalDateTime fromDate,
            @Param("toDate") LocalDateTime toDate,
            @Param("type") String type, Pageable pageable);

    List<StockTransaction> findByProductIdOrderByTransactionDateDesc(Integer productId);

    boolean existsByProductId(Integer productId);
}
