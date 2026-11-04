package com.syncstock.inventory.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.syncstock.inventory.config.RabbitMQConfig;
import com.syncstock.inventory.event.ImportCompletedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ImportOutbox {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public record Claim(long id, String token, String payload, String exchange, String routingKey, int attempts) {}

    @Transactional(propagation = Propagation.MANDATORY)
    public void append(ImportCompletedEvent event) {
        try {
            jdbc.update("""
                    INSERT INTO inventory_outbox
                    (event_type,receipt_id,payload,exchange_name,routing_key,status,next_attempt_at,created_at)
                    VALUES ('IMPORT_COMPLETED',?,?,?,?, 'PENDING',CURRENT_TIMESTAMP(6),CURRENT_TIMESTAMP(6))
                    """, event.getReceiptId(), mapper.writeValueAsString(event),
                    RabbitMQConfig.EXCHANGE_NAME, RabbitMQConfig.IMPORT_ROUTING_KEY);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Cannot serialize import event", ex);
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Claim claim(int leaseSeconds, int maxAttempts) {
        // A worker that crashed on its final attempt must not leave an immortal lease.
        jdbc.update("""
                UPDATE inventory_outbox SET status='FAILED',claim_token=NULL,lease_until=NULL,
                last_error='LEASE_EXPIRED_AT_LIMIT'
                WHERE status='PROCESSING' AND lease_until <= CURRENT_TIMESTAMP(6) AND attempts >= ?
                """, maxAttempts);
        List<Claim> rows = jdbc.query("""
                SELECT id,payload,exchange_name,routing_key,attempts FROM inventory_outbox
                WHERE (status='PENDING' AND next_attempt_at <= CURRENT_TIMESTAMP(6))
                   OR (status='PROCESSING' AND lease_until <= CURRENT_TIMESTAMP(6) AND attempts < ?)
                ORDER BY id LIMIT 1 FOR UPDATE SKIP LOCKED
                """, (rs, n) -> new Claim(rs.getLong(1), UUID.randomUUID().toString(), rs.getString(2),
                rs.getString(3), rs.getString(4), rs.getInt(5) + 1), maxAttempts);
        if (rows.isEmpty()) return null;
        Claim row = rows.getFirst();
        jdbc.update("""
                UPDATE inventory_outbox SET status='PROCESSING',attempts=?,claim_token=?,
                lease_until=TIMESTAMPADD(SECOND,?,CURRENT_TIMESTAMP(6)) WHERE id=?
                """, row.attempts(), row.token(), leaseSeconds, row.id());
        return row;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void sent(Claim row) {
        jdbc.update("""
                UPDATE inventory_outbox SET status='SENT',sent_at=CURRENT_TIMESTAMP(6),
                claim_token=NULL,lease_until=NULL,last_error=NULL
                WHERE id=? AND status='PROCESSING' AND claim_token=?
                """, row.id(), row.token());
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void failed(Claim row, int maxAttempts, int retrySeconds, String reason) {
        jdbc.update("""
                UPDATE inventory_outbox SET status=?,next_attempt_at=TIMESTAMPADD(SECOND,?,CURRENT_TIMESTAMP(6)),
                last_error=?,claim_token=NULL,lease_until=NULL
                WHERE id=? AND status='PROCESSING' AND claim_token=?
                """, row.attempts() >= maxAttempts ? "FAILED" : "PENDING", retrySeconds,
                reason, row.id(), row.token());
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void cleanup(int retentionDays) {
        jdbc.update("""
                DELETE FROM inventory_outbox WHERE status='SENT'
                AND sent_at < TIMESTAMPADD(DAY,?,CURRENT_TIMESTAMP(6)) LIMIT 500
                """, -retentionDays);
    }
}
