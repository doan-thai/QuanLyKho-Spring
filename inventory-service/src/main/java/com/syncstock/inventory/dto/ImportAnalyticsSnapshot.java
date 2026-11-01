package com.syncstock.inventory.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** Complete, consistent source for offline supplier analytics rebuilds. */
public record ImportAnalyticsSnapshot(LocalDateTime asOf, List<Receipt> receipts) {
    public record Receipt(Integer receiptId, Integer supplierId, BigDecimal totalImportAmount,
                          LocalDateTime importDate) {}
}
