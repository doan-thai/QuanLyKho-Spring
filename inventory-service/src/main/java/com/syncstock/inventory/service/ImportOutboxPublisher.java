package com.syncstock.inventory.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.syncstock.inventory.event.ImportCompletedEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
public class ImportOutboxPublisher {
    private final ImportOutbox outbox;
    private final RabbitTemplate rabbit;
    private final ObjectMapper mapper;
    private final int batchSize, rate, timeoutMs, leaseSeconds, maxAttempts, retentionDays;
    private final boolean enabled;
    private long nextSendNanos;

    public ImportOutboxPublisher(ImportOutbox outbox, RabbitTemplate rabbit, ObjectMapper mapper,
            @Value("${outbox.batch-size:20}") int batchSize,
            @Value("${outbox.sends-per-second:10}") int rate,
            @Value("${outbox.confirm-timeout-ms:5000}") int timeoutMs,
            @Value("${outbox.lease-seconds:180}") int leaseSeconds,
            @Value("${outbox.max-attempts:20}") int maxAttempts,
            @Value("${outbox.retention-days:30}") int retentionDays,
            @Value("${outbox.enabled:true}") boolean enabled) {
        if (batchSize < 1 || rate < 1 || timeoutMs < 1 || leaseSeconds < 1 || maxAttempts < 1 || retentionDays < 1)
            throw new IllegalArgumentException("Outbox settings must be positive");
        this.outbox = outbox; this.rabbit = rabbit; this.mapper = mapper;
        this.batchSize = batchSize; this.rate = rate; this.timeoutMs = timeoutMs;
        this.leaseSeconds = leaseSeconds; this.maxAttempts = maxAttempts;
        this.retentionDays = retentionDays; this.enabled = enabled;
    }

    @Scheduled(fixedDelayString = "${outbox.poll-ms:1000}")
    public void poll() {
        if (!enabled) return;
        try { drain(); }
        catch (Exception ex) { log.warn("Outbox polling failed ({})", ex.getClass().getSimpleName()); }
    }

    public synchronized void drain() {
        for (int i = 0; i < batchSize; i++) {
            try {
                long wait = nextSendNanos - System.nanoTime();
                if (wait > 0) TimeUnit.NANOSECONDS.sleep(wait);
            } catch (InterruptedException ex) { Thread.currentThread().interrupt(); return; }
            ImportOutbox.Claim row = outbox.claim(leaseSeconds, maxAttempts);
            if (row == null) return;
            nextSendNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(1) / rate;
            try {
                publish(row);
                outbox.sent(row);
            } catch (Exception ex) {
                int cap = (int) Math.min(900L, 5L << Math.min(row.attempts() - 1, 8));
                int delay = ThreadLocalRandom.current().nextInt(Math.max(5, cap / 2), cap + 1);
                // Persist only a bounded category, never connection details or payloads.
                String reason = ex instanceof BrokerRejection rejection ? rejection.reason : ex.getClass().getSimpleName();
                outbox.failed(row, maxAttempts, delay, reason);
                log.warn("Outbox event {} attempt {}: {} ({})", row.id(), row.attempts(),
                        row.attempts() >= maxAttempts ? "FAILED" : "retry scheduled", reason);
                if (ex instanceof InterruptedException) { Thread.currentThread().interrupt(); return; }
            }
        }
    }

    public void publish(ImportOutbox.Claim row) throws Exception {
        ImportCompletedEvent event = mapper.readValue(row.payload(), ImportCompletedEvent.class);
        CorrelationData correlation = new CorrelationData(row.token());
        rabbit.convertAndSend(row.exchange(), row.routingKey(), event, message -> {
            message.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);
            message.getMessageProperties().setMessageId(Long.toString(row.id()));
            return message;
        }, correlation);
        var confirm = correlation.getFuture().get(timeoutMs, TimeUnit.MILLISECONDS);
        // Spring AMQP populates the returned message before completing the confirm future.
        if (correlation.getReturned() != null) throw new BrokerRejection("UNROUTABLE");
        if (!confirm.isAck()) throw new BrokerRejection("BROKER_NACK");
    }

    private static class BrokerRejection extends Exception {
        private final String reason;
        BrokerRejection(String reason) { super(reason); this.reason = reason; }
    }

    @Scheduled(fixedDelay = 3600000, initialDelay = 3600000)
    public void cleanup() {
        if (!enabled) return;
        try { outbox.cleanup(retentionDays); }
        catch (Exception ex) { log.warn("Outbox cleanup failed ({})", ex.getClass().getSimpleName()); }
    }
}
