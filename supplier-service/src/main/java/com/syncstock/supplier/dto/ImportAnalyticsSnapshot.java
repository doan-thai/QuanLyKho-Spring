package com.syncstock.supplier.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record ImportAnalyticsSnapshot(LocalDateTime asOf, List<Receipt> receipts) {
    public record Receipt(Integer receiptId, Integer supplierId, BigDecimal totalImportAmount,
                          LocalDateTime importDate) {}
}
