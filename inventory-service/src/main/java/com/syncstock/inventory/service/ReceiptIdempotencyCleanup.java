package com.syncstock.inventory.service;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import java.sql.Timestamp;
import java.time.Instant;

@Configuration
@EnableScheduling
@RequiredArgsConstructor
public class ReceiptIdempotencyCleanup {
    private final JdbcTemplate jdbc;

    @Scheduled(fixedDelay = 3600000, initialDelay = 3600000)
    public void deleteExpiredBatch() {
        // DELETE takes row locks, including when a replay currently holds the record.
        jdbc.update("DELETE FROM receipt_idempotency WHERE expires_at <= ? LIMIT 500",
                Timestamp.from(Instant.now()));
    }
}
