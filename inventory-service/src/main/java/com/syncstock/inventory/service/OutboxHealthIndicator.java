package com.syncstock.inventory.service;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class OutboxHealthIndicator implements HealthIndicator {
    private final JdbcTemplate jdbc;

    @Override
    public Health health() {
        try {
            var counts = jdbc.queryForMap("""
                    SELECT COUNT(*) AS backlog,
                    COALESCE(SUM(CASE WHEN status='FAILED' THEN 1 ELSE 0 END),0) AS failed,
                    MIN(created_at) AS oldest FROM inventory_outbox WHERE status <> 'SENT'
                    """);
            return Health.up().withDetails(counts).build();
        } catch (Exception ex) {
            return Health.unknown().withDetail("outbox", "Unable to read backlog").build();
        }
    }
}
