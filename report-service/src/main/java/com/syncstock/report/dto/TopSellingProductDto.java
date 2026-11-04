package com.syncstock.report.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TopSellingProductDto {
    private Integer productId;
    private String sku;
    private String productName;
    private Long quantitySold;
    private BigDecimal totalRevenue;
}
