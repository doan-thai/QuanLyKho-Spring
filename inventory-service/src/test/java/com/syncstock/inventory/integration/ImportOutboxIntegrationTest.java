package com.syncstock.inventory.integration;

import com.syncstock.inventory.config.RabbitMQConfig;
import com.syncstock.inventory.dto.ImportRequest;
import com.syncstock.inventory.dto.StockItemRequest;
import com.syncstock.inventory.entity.Product;
import com.syncstock.inventory.repository.ProductRepository;
import com.syncstock.inventory.service.ImportOutbox;
import com.syncstock.inventory.service.ImportOutboxPublisher;
import com.syncstock.inventory.service.InventoryService;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
@SpringBootTest(properties = {"outbox.enabled=false", "outbox.batch-size=1"})
class ImportOutboxIntegrationTest {
    @Container static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.33");
    @Container static RabbitMQContainer broker = new RabbitMQContainer("rabbitmq:3.13-management");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", mysql::getJdbcUrl);
        r.add("spring.datasource.username", mysql::getUsername);
        r.add("spring.datasource.password", mysql::getPassword);
        r.add("spring.rabbitmq.host", broker::getHost);
        r.add("spring.rabbitmq.port", broker::getAmqpPort);
        r.add("spring.rabbitmq.username", broker::getAdminUsername);
        r.add("spring.rabbitmq.password", broker::getAdminPassword);
        r.add("jwt.secret", () -> UUID.randomUUID().toString());
    }

    @Autowired InventoryService inventory;
    @Autowired ProductRepository products;
    @Autowired ImportOutbox outbox;
    @Autowired ImportOutboxPublisher publisher;
    @Autowired RabbitTemplate rabbit;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;

    private ImportRequest request() {
        Product product = products.save(Product.builder().name("Outbox " + UUID.randomUUID())
                .category("Test").unit("Cái").stock(5).minStock(0).build());
        return ImportRequest.builder().code("PN-" + UUID.randomUUID()).supplierId(42)
                .items(List.of(StockItemRequest.builder().productId(product.getId())
                        .quantity(2).price(new BigDecimal("100.00")).build())).build();
    }

    @Test
    void rollbackReceiptLeavesNoOutboxOrBrokerEvent() {
        ImportRequest request = request();
        Integer productId = request.getItems().getFirst().getProductId();
        long events = jdbc.queryForObject("SELECT COUNT(*) FROM inventory_outbox", Long.class);
        long history = jdbc.queryForObject("SELECT COUNT(*) FROM stock_transactions", Long.class);
        var tx = new TransactionTemplate(transactions);
        // Force a failure at commit AFTER the BEFORE_COMMIT listener has persisted its row.
        assertThrows(IllegalStateException.class, () -> tx.execute(status -> {
            inventory.importStock(request);
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override public int getOrder() { return Integer.MAX_VALUE; }
                        @Override public void beforeCommit(boolean readOnly) {
                            assertEquals(events + 1, jdbc.queryForObject("SELECT COUNT(*) FROM inventory_outbox", Long.class));
                            throw new IllegalStateException("Injected failure after outbox insert");
                        }
                    });
            return null;
        }));
        assertEquals(events, jdbc.queryForObject("SELECT COUNT(*) FROM inventory_outbox", Long.class));
        assertEquals(history, jdbc.queryForObject("SELECT COUNT(*) FROM stock_transactions", Long.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM import_receipts WHERE code=?", Integer.class, request.getCode()));
        assertEquals(5, products.findById(productId).orElseThrow().getStock());
        assertNull(rabbit.receive(RabbitMQConfig.IMPORT_QUEUE, 300));
    }

    @Test
    void brokerFailureAndRecoveryDeliversCommittedReceipt() throws Exception {
        var admin = new RabbitAdmin(rabbit);
        admin.initialize();
        assertEquals(0, broker.execInContainer("rabbitmqctl", "stop_app").getExitCode());
        try {
            ImportRequest request = request();
            var receipt = assertDoesNotThrow(() -> inventory.importStock(request));
            assertEquals(7, products.findById(request.getItems().getFirst().getProductId()).orElseThrow().getStock());
            publisher.drain();
            var row = jdbc.queryForMap("SELECT * FROM inventory_outbox WHERE receipt_id=?", receipt.getReceiptId());
            assertEquals("PENDING", row.get("status"));
            assertEquals(1, ((Number) row.get("attempts")).intValue());
            assertNotNull(row.get("last_error"));
            publisher.drain();
            assertEquals(1, jdbc.queryForObject("SELECT attempts FROM inventory_outbox WHERE receipt_id=?", Integer.class, receipt.getReceiptId()));
            assertEquals(0, broker.execInContainer("rabbitmqctl", "start_app").getExitCode());
            admin.initialize();
            // Advance the due time explicitly; do not wait for production backoff in the test.
            jdbc.update("UPDATE inventory_outbox SET next_attempt_at=TIMESTAMPADD(SECOND,-1,CURRENT_TIMESTAMP(6)) WHERE receipt_id=?", receipt.getReceiptId());
            // Simulate a sender crash after publish/confirm, before the status update.
            var claim = outbox.claim(180, 20);
            assertNotNull(claim);
            publisher.publish(claim);
            var first = rabbit.receive(RabbitMQConfig.IMPORT_QUEUE, 5000);
            assertNotNull(first);
            assertEquals("PROCESSING", jdbc.queryForObject("SELECT status FROM inventory_outbox WHERE id=?", String.class, claim.id()));
            jdbc.update("UPDATE inventory_outbox SET lease_until=TIMESTAMPADD(SECOND,-1,CURRENT_TIMESTAMP(6)) WHERE id=?", claim.id());
            publisher.drain();
            var replay = rabbit.receive(RabbitMQConfig.IMPORT_QUEUE, 5000);
            assertNotNull(replay);
            assertArrayEquals(first.getBody(), replay.getBody());
            assertEquals("SENT", jdbc.queryForObject("SELECT status FROM inventory_outbox WHERE id=?", String.class, claim.id()));
            assertNotNull(jdbc.queryForObject("SELECT sent_at FROM inventory_outbox WHERE id=?", java.sql.Timestamp.class, claim.id()));
        } finally {
            broker.execInContainer("rabbitmqctl", "start_app");
        }
    }
}
