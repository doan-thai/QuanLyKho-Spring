package com.syncstock.inventory.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;

import static org.junit.jupiter.api.Assertions.*;

class RabbitMQConfigTest {

    private final RabbitMQConfig config = new RabbitMQConfig();

    @Test
    @DisplayName("H-09: importCompletedQueue khai báo durable với x-dead-letter-exchange và x-dead-letter-routing-key")
    void importCompletedQueue_ShouldConfigureDeadLetterArguments() {
        Queue queue = config.importCompletedQueue();

        assertTrue(queue.isDurable());
        assertEquals(RabbitMQConfig.IMPORT_QUEUE, queue.getName());
        assertEquals(RabbitMQConfig.DLX_EXCHANGE, queue.getArguments().get("x-dead-letter-exchange"));
        assertEquals(RabbitMQConfig.IMPORT_DLQ_ROUTING_KEY, queue.getArguments().get("x-dead-letter-routing-key"));
    }

    @Test
    @DisplayName("H-09: Khai báo đầy đủ DLX exchange, DLQ durable và binding tương ứng")
    void deadLetterTopology_ShouldBeProperlyConfigured() {
        DirectExchange dlx = config.deadLetterExchange();
        Queue dlq = config.importDeadLetterQueue();
        Binding binding = config.importDeadLetterBinding(dlq, dlx);

        assertEquals(RabbitMQConfig.DLX_EXCHANGE, dlx.getName());
        assertTrue(dlx.isDurable());

        assertEquals(RabbitMQConfig.IMPORT_DLQ, dlq.getName());
        assertTrue(dlq.isDurable());

        assertEquals(RabbitMQConfig.IMPORT_DLQ, binding.getDestination());
        assertEquals(RabbitMQConfig.DLX_EXCHANGE, binding.getExchange());
        assertEquals(RabbitMQConfig.IMPORT_DLQ_ROUTING_KEY, binding.getRoutingKey());
    }
}
