package com.example.shoppingcart;

import com.example.shoppingcart.api.ServiceException;
import com.example.shoppingcart.external.OrderPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import java.util.concurrent.TimeUnit;
import java.util.UUID;

@Component
public class RabbitMQProducer implements OrderPublisher {

    private static final Logger log = LoggerFactory.getLogger(RabbitMQProducer.class);

    private final RabbitTemplate rabbitTemplate;
    private final String queueName;

    public RabbitMQProducer(
            RabbitTemplate rabbitTemplate,
            @Value("${app.rabbitmq.queue:${rabbitmq.queue:warehouse_queue}}") String queueName) {
        this.rabbitTemplate = rabbitTemplate;
        this.queueName = queueName;
    }

    @PostConstruct
    public void init() {
        // Without mandatory, the broker silently drops a message no queue is
        // bound to. Spring Boot already sets it because publisher-returns is
        // on; set it here too so publish safety doesn't hang on that property.
        rabbitTemplate.setMandatory(true);
        rabbitTemplate.setConfirmCallback((correlationData, ack, cause) -> {
            if (ack) {
                log.info("Message confirmed by broker. ID={}",
                        correlationData != null ? correlationData.getId() : "");
            } else {
                log.error("Message not delivered. Cause={}", cause);
            }
        });

        rabbitTemplate.setReturnsCallback(returned -> {
            log.error("Message returned. ReplyCode={}, ReplyText={}, RoutingKey={}, Message={}",
                    returned.getReplyCode(),
                    returned.getReplyText(),
                    returned.getRoutingKey(),
                    new String(returned.getMessage().getBody()));
        });
    }

    @Override
    public void publish(String message) {
        sendOrder(message);
    }

    public void sendOrder(String message) {

        CorrelationData correlationData =
                new CorrelationData(UUID.randomUUID().toString());

        rabbitTemplate.convertAndSend(
                "",
                queueName,
                message,
                correlationData
        );

        try {
            CorrelationData.Confirm confirm = correlationData.getFuture().get(5, TimeUnit.SECONDS);
            if (!confirm.isAck()) {
                throw new ServiceException(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "ORDER_PUBLISH_FAILED",
                        "RabbitMQ did not acknowledge message"
                );
            }
            // The broker acks a message it could not route, after returning it.
            // Spring AMQP records the return before completing the confirm.
            if (correlationData.getReturned() != null) {
                throw new ServiceException(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "ORDER_PUBLISH_FAILED",
                        "RabbitMQ could not route the order to queue '" + queueName + "'"
                );
            }
        } catch (ServiceException ex) {
            throw ex;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ServiceException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "ORDER_PUBLISH_FAILED",
                    "Interrupted while waiting for RabbitMQ to confirm the order"
            );
        } catch (Exception ex) {
            throw new ServiceException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "ORDER_PUBLISH_FAILED",
                    "Failed to publish order message"
            );
        }

        log.info("Sent message to queue '{}': {}", queueName, message);
    }
}
