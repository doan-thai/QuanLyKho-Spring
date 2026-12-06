package com.syncstock.inventory.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Khai báo Exchange, Queue và Binding cho luồng sự kiện nhập kho.
 * - Exchange: syncstock.inventory.exchange (TopicExchange, durable)
 * - Queue:    syncstock.supplier.import.queue (durable)
 * - Routing:  inventory.import.completed
 */
@Configuration
public class RabbitMQConfig {

    public static final String EXCHANGE_NAME          = "syncstock.inventory.exchange";
    public static final String IMPORT_QUEUE           = "syncstock.supplier.import.queue";
    public static final String IMPORT_ROUTING_KEY     = "inventory.import.completed";

    public static final String DLX_EXCHANGE           = "syncstock.inventory.dlx";
    public static final String IMPORT_DLQ             = "syncstock.supplier.import.dlq";
    public static final String IMPORT_DLQ_ROUTING_KEY = "dead.inventory.import";

    @Bean
    public TopicExchange inventoryExchange() {
        return new TopicExchange(EXCHANGE_NAME, true, false);
    }

    @Bean
    public DirectExchange deadLetterExchange() {
        return new DirectExchange(DLX_EXCHANGE, true, false);
    }

    @Bean
    public Queue importCompletedQueue() {
        return QueueBuilder.durable(IMPORT_QUEUE)
                .withArgument("x-dead-letter-exchange", DLX_EXCHANGE)
                .withArgument("x-dead-letter-routing-key", IMPORT_DLQ_ROUTING_KEY)
                .build();
    }

    @Bean
    public Queue importDeadLetterQueue() {
        return QueueBuilder.durable(IMPORT_DLQ).build();
    }

    @Bean
    public Binding importBinding(Queue importCompletedQueue, TopicExchange inventoryExchange) {
        return BindingBuilder.bind(importCompletedQueue)
                .to(inventoryExchange)
                .with(IMPORT_ROUTING_KEY);
    }

    @Bean
    public Binding importDeadLetterBinding(Queue importDeadLetterQueue, DirectExchange deadLetterExchange) {
        return BindingBuilder.bind(importDeadLetterQueue)
                .to(deadLetterExchange)
                .with(IMPORT_DLQ_ROUTING_KEY);
    }

    /** Sử dụng Jackson để serialize/deserialize message sang JSON */
    @Bean
    public MessageConverter jsonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory,
                                         MessageConverter jsonMessageConverter) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(jsonMessageConverter);
        return template;
    }
}
