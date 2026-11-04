package com.syncstock.supplier.service;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import static org.junit.jupiter.api.Assertions.*;

class ReliabilityScoreTest {
    @Test
    void scoreAgesWithoutEventsAndUsesCurrentActivityStatus() {
        var last = LocalDateTime.of(2026, 1, 1, 0, 0);
        assertEquals(new BigDecimal("52.00"), ReliabilityScore.calculate(true, 1, new BigDecimal("100000000"), last, last.plusDays(30)));
        assertEquals(new BigDecimal("44.00"), ReliabilityScore.calculate(true, 1, new BigDecimal("100000000"), last, last.plusDays(30).plusSeconds(1)));
        assertEquals(new BigDecimal("44.00"), ReliabilityScore.calculate(true, 1, new BigDecimal("100000000"), last, last.plusDays(90)));
        assertEquals(new BigDecimal("38.00"), ReliabilityScore.calculate(true, 1, new BigDecimal("100000000"), last, last.plusDays(90).plusSeconds(1)));
        assertEquals(new BigDecimal("19.00"), ReliabilityScore.calculate(false, 1, new BigDecimal("100000000"), last, last.plusDays(91)));
        assertEquals(new BigDecimal("52.00"), ReliabilityScore.calculate(true, 1, new BigDecimal("100000000"), last, last.minusDays(1)));
    }

    @Test
    void emptyAndClampedScoresKeepExistingRules() {
        var now = LocalDateTime.of(2026, 1, 1, 0, 0);
        assertEquals(new BigDecimal("50.00"), ReliabilityScore.calculate(true, 0, BigDecimal.ZERO, null, now));
        assertEquals(new BigDecimal("25.00"), ReliabilityScore.calculate(false, 0, BigDecimal.ZERO, null, now));
        assertEquals(new BigDecimal("100.00"), ReliabilityScore.calculate(true, 100, new BigDecimal("1000000000"), now, now));
    }
}
