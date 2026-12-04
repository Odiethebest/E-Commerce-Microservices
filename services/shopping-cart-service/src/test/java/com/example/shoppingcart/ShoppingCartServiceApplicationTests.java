package com.example.shoppingcart;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Queue;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
class ShoppingCartServiceApplicationTests {

    @Autowired
    private ApplicationContext context;

    @Test
    void contextLoads() {
    }

    @Test
    void declaresTheOrderQueueExactlyAsWarehouseConsumerDoes() {
        // warehouse-consumer's WorkerThread declares warehouse_queue durable,
        // non-exclusive, not auto-deleted, with no arguments. Declaring it here
        // too means an order published before the consumer first runs is queued,
        // not dropped; declaring it differently would make RabbitMQ refuse both.
        List<Queue> queues = List.copyOf(context.getBeansOfType(Queue.class).values());

        assertEquals(1, queues.size(), "expected the order queue to be declared");
        Queue queue = queues.get(0);
        assertEquals("warehouse_queue", queue.getName());
        assertTrue(queue.isDurable());
        assertFalse(queue.isExclusive());
        assertFalse(queue.isAutoDelete());
        assertTrue(queue.getArguments().isEmpty());
    }
}
