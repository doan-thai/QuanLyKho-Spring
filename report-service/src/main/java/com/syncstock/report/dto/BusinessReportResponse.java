package com.syncstock.report.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BusinessReportResponse {
    private String from;
    private String to;
    // Legacy JSON names: export value, import value, and export minus import value.
    // These metrics do not represent sales revenue, cost of goods sold, or profit.
    private BigDecimal totalRevenue;
    private BigDecimal totalCost;
    private BigDecimal grossProfit;
    // Counts of transaction rows, not receipts or distinct products.
    private int totalImportCount;
    private int totalExportCount;
    private long totalQuantityImported;
    private long totalQuantityExported;
    // All exports ranked by quantity, then export value; not necessarily sales.
    private List<TopSellingProductDto> topSellingProducts;
}
