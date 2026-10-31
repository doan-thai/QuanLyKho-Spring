package com.syncstock.inventory.repository;

import com.syncstock.inventory.entity.StockTransaction;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.domain.PageRequest;

import java.time.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest(properties = {"spring.flyway.enabled=false", "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect", "spring.jpa.show-sql=false"}, showSql = false)
class HistoryTimeTest {
    private static java.util.TimeZone originalZone;

    @org.junit.jupiter.api.BeforeAll
    static void useUtcJvm() {
        originalZone = java.util.TimeZone.getDefault();
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"));
    }

    @org.junit.jupiter.api.AfterAll
    static void restoreJvmZone() {
        java.util.TimeZone.setDefault(originalZone);
    }

    @Autowired StockTransactionRepository history;
    @Autowired EntityManager entityManager;

    @Test
    void localDateTimeRoundTripAndInclusiveMicrosecondBoundsUnderUtcJvm() {
        assertEquals(ZoneOffset.UTC, ZoneId.systemDefault().normalized());
        var from = LocalDateTime.parse("2026-10-01T00:00:00");
        var to = LocalDateTime.parse("2026-10-31T23:59:59.999999");
        var nextDay = LocalDateTime.parse("2026-11-01T00:00:00");
        for (var date : List.of(from.minusNanos(1000), from, to.withNano(0), to, nextDay)) {
            history.save(StockTransaction.builder().productId(1).transactionType("IMPORT")
                    .quantity(1).transactionDate(date).build());
        }
        history.flush();
        entityManager.clear();
        var result = history.findFilteredHistory(from, to, null, PageRequest.of(0, 20));
        assertEquals(List.of(to, to.withNano(0), from), result.getContent().stream().map(t -> t.getDate()).toList());
        assertEquals(nextDay, history.findFilteredHistory(nextDay, nextDay, null, PageRequest.of(0, 20))
                .getContent().getFirst().getTransactionDate());
    }
}
