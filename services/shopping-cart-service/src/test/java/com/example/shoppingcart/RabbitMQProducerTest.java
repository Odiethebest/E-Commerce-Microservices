package com.example.shoppingcart;

import com.example.shoppingcart.api.ServiceException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.http.HttpStatus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RabbitMQProducerTest {

    private RecordingRabbitTemplate rabbitTemplate;
    private RabbitMQProducer producer;

    @BeforeEach
    void setUp() {
        rabbitTemplate = new RecordingRabbitTemplate();
        producer = new RabbitMQProducer(rabbitTemplate, "warehouse_queue");
    }

    @Test
    void initRegistersConfirmAndReturnsCallbacks() {
        producer.init();

        assertTrue(rabbitTemplate.confirmCallbackSet);
        assertTrue(rabbitTemplate.returnsCallbackSet);
        assertTrue(rabbitTemplate.mandatory, "without mandatory, the broker drops unroutable orders silently");
    }

    @Test
    void sendOrderFailsWhenTheBrokerReturnsTheMessage() {
        // No queue is bound to the routing key: the broker returns the message
        // and still acks it, so an ack alone doesn't mean the order was queued.
        rabbitTemplate.nextReturned = true;

        ServiceException ex = assertThrows(ServiceException.class,
                () -> producer.sendOrder("{\"order_id\":\"abc-123\"}"));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatus());
        assertEquals("ORDER_PUBLISH_FAILED", ex.getCode());
    }

    @Test
    void sendOrderKeepsTheInterruptFlagWhenInterruptedWhileWaitingForTheBroker() {
        rabbitTemplate.neverConfirm = true;
        Thread.currentThread().interrupt();
        try {
            ServiceException ex = assertThrows(ServiceException.class,
                    () -> producer.sendOrder("{\"order_id\":\"abc-123\"}"));

            assertEquals("ORDER_PUBLISH_FAILED", ex.getCode());
            assertTrue(Thread.currentThread().isInterrupted(), "the interrupt was swallowed");
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void sendOrderPublishesToConfiguredQueueWithCorrelationId() {
        String payload = "{\"order_id\":\"abc-123\"}";

        producer.sendOrder(payload);

        assertEquals("", rabbitTemplate.exchange);
        assertEquals("warehouse_queue", rabbitTemplate.routingKey);
        assertEquals(payload, rabbitTemplate.message);
        assertNotNull(rabbitTemplate.correlationData);
        assertNotNull(rabbitTemplate.correlationData.getId());
        assertFalse(rabbitTemplate.correlationData.getId().isBlank());
    }

    @Test
    void sendOrderMapsBrokerNackToServiceException() {
        rabbitTemplate.nextAck = false;

        ServiceException ex = assertThrows(ServiceException.class,
                () -> producer.sendOrder("{\"order_id\":\"abc-123\"}"));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatus());
        assertEquals("ORDER_PUBLISH_FAILED", ex.getCode());
    }

    private static class RecordingRabbitTemplate extends RabbitTemplate {
        private boolean confirmCallbackSet;
        private boolean returnsCallbackSet;
        private String exchange;
        private String routingKey;
        private Object message;
        private CorrelationData correlationData;
        private boolean nextAck = true;
        private boolean nextReturned;
        private boolean neverConfirm;
        private boolean mandatory;

        @Override
        public void setMandatory(boolean mandatory) {
            this.mandatory = mandatory;
            super.setMandatory(mandatory);
        }

        @Override
        public void setConfirmCallback(ConfirmCallback confirmCallback) {
            this.confirmCallbackSet = confirmCallback != null;
        }

        @Override
        public void setReturnsCallback(ReturnsCallback returnCallback) {
            this.returnsCallbackSet = returnCallback != null;
        }

        @Override
        public void convertAndSend(
                String exchange,
                String routingKey,
                Object object,
                CorrelationData correlationData) {
            this.exchange = exchange;
            this.routingKey = routingKey;
            this.message = object;
            this.correlationData = correlationData;
            if (neverConfirm) {
                return;
            }
            if (nextReturned) {
                // The broker sends basic.return before the ack.
                correlationData.setReturned(new ReturnedMessage(
                        new Message(String.valueOf(object).getBytes()), 312, "NO_ROUTE", exchange, routingKey));
            }
            correlationData.getFuture().complete(new CorrelationData.Confirm(nextAck, nextAck ? null : "nack"));
            nextAck = true;
            nextReturned = false;
        }
    }
}
