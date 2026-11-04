package com.syncstock.supplier.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;

public final class ReliabilityScore {
    private ReliabilityScore() {}

    public static BigDecimal calculate(Boolean active, int count, BigDecimal value,
                                       LocalDateTime lastDate, LocalDateTime asOf) {
        if (count == 0) return Boolean.FALSE.equals(active) ? new BigDecimal("25.00") : new BigDecimal("50.00");
        if (lastDate == null) throw new IllegalStateException("Transactions without last date; rebuild required");
        double ageDays = Math.max(0, Duration.between(lastDate, asOf).getSeconds() / 86400.0);
        double score = Math.min(50.0, count * 2.0)
                + Math.min(30.0, value.doubleValue() / 100_000_000.0 * 30.0)
                + (ageDays <= 30 ? 20 : ageDays <= 90 ? 12 : 6);
        if (Boolean.FALSE.equals(active)) score *= 0.5;
        return BigDecimal.valueOf(Math.clamp(score, 0, 100)).setScale(2, RoundingMode.HALF_UP);
    }
}
