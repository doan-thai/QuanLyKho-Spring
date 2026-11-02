package com.syncstock.supplier.integration;

import com.syncstock.supplier.config.RabbitMQConfig;
import com.syncstock.supplier.entity.SupplierInfo;
import com.syncstock.supplier.repository.SupplierRepository;
import com.syncstock.supplier.repository.ProcessedEventRepository;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
@SpringBootTest
class OutboxReplayIntegrationTest {
    @Container static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.33");
    @Container static RabbitMQContainer broker = new RabbitMQContainer("rabbitmq:3.13.7-management");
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
    @Autowired SupplierRepository suppliers;
    @Autowired ProcessedEventRepository processed;
    @org.springframework.boot.test.mock.mockito.SpyBean
    com.syncstock.supplier.messaging.ImportEventConsumer consumer;

    @Test
    void crashAfterConfirmedSendBeforeMarkingSentReplaysWithoutDoubleCounting() throws Exception {
        var supplier = suppliers.save(SupplierInfo.builder().name("Outbox replay").phone("0901234567").build());
        int receiptId = 913742;
        // Exact inventory wire format/type header: consumer must accept the publisher's class name.
        byte[] body = ("{\"receiptId\":" + receiptId + ",\"supplierId\":" + supplier.getId()
                + ",\"totalImportAmount\":200.00,\"importDate\":\"2026-11-01T10:00:00\"}").getBytes(StandardCharsets.UTF_8);
        sendFromNewPublisher(body);
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> {
            assertTrue(processed.existsById(receiptId));
            assertEquals(1, suppliers.findById(supplier.getId()).orElseThrow().getTotalTransactions());
        });
        // First publisher connection is gone without recording SENT. A new sender replays the same payload.
        sendFromNewPublisher(body);
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() ->
                org.mockito.Mockito.verify(consumer, org.mockito.Mockito.times(2)).handleImportCompleted(
                        org.mockito.ArgumentMatchers.argThat(event -> event != null && event.getReceiptId() == receiptId)));
        await().during(2, TimeUnit.SECONDS).atMost(10, TimeUnit.SECONDS).untilAsserted(() -> {
            var current = suppliers.findById(supplier.getId()).orElseThrow();
            assertEquals(1, current.getTotalTransactions());
            assertEquals(new BigDecimal("200.00"), current.getTotalImportValue());
            assertTrue(processed.existsById(receiptId));
        });
    }

    private void sendFromNewPublisher(byte[] body) throws Exception {
        var connection = new CachingConnectionFactory(broker.getHost(), broker.getAmqpPort());
        connection.setUsername(broker.getAdminUsername());
        connection.setPassword(broker.getAdminPassword());
        connection.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.CORRELATED);
        connection.setPublisherReturns(true);
        try {
            var rabbit = new RabbitTemplate(connection);
            rabbit.setMandatory(true);
            var properties = new MessageProperties();
            properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
            properties.setHeader("__TypeId__", "com.syncstock.inventory.event.ImportCompletedEvent");
            var correlation = new CorrelationData(UUID.randomUUID().toString());
            rabbit.send(RabbitMQConfig.EXCHANGE_NAME, RabbitMQConfig.IMPORT_ROUTING_KEY,
                    new Message(body, properties), correlation);
            assertTrue(correlation.getFuture().get(5, TimeUnit.SECONDS).isAck());
            assertNull(correlation.getReturned());
        } finally { connection.destroy(); }
    }
}
