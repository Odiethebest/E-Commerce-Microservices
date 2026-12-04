package com.example.shoppingcart;

import org.springframework.amqp.core.Queue;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitMQConfig {

    /**
     * The order queue, declared by Spring Boot's RabbitAdmin when the first
     * connection opens. warehouse-consumer declares the same queue; without
     * this, an order published before the consumer first ran had no queue to
     * go to and was lost. The settings must match the consumer's
     * (durable, not exclusive, not auto-deleted, no arguments), or RabbitMQ
     * refuses the second declaration.
     */
    @Bean
    public Queue orderQueue(@Value("${app.rabbitmq.queue:${rabbitmq.queue:warehouse_queue}}") String queueName) {
        return new Queue(queueName, true, false, false);
    }
}
