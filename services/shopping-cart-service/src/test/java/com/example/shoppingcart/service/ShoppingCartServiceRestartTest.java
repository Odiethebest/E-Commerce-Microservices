package com.example.shoppingcart.service;

import com.example.shoppingcart.InMemoryKvClient;
import com.example.shoppingcart.KvCartSnapshotStore;
import com.example.shoppingcart.api.ServiceException;
import com.example.shoppingcart.external.OrderPublisher;
import com.example.shoppingcart.external.PaymentAuthorizer;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * With KV enabled, carts outlive a restart of the service. Two services sharing one KV model
 * the service before and after a restart.
 */
class ShoppingCartServiceRestartTest {

    private static final String CARD = "1234-5678-9012-3456";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final InMemoryKvClient kv = new InMemoryKvClient();
    private final AtomicInteger authorizations = new AtomicInteger();
    private final List<String> published = new ArrayList<>();

    private ShoppingCartService start() {
        PaymentAuthorizer authorizer = card -> {
            authorizations.incrementAndGet();
            return PaymentAuthorizer.Result.APPROVED;
        };
        OrderPublisher publisher = published::add;
        return new ShoppingCartService(
                authorizer,
                publisher,
                new KvCartSnapshotStore(kv, objectMapper),
                objectMapper);
    }

    @Test
    void aCartCheckedOutBeforeARestartIsNotChargedOrOrderedAgain() {
        ShoppingCartService before = start();
        int cart = before.createCart(1001);
        before.addItem(cart, 10, 1);
        int orderId = before.checkout(cart, CARD);

        ShoppingCartService after = start();

        assertEquals(orderId, after.checkout(cart, CARD));
        assertEquals(1, authorizations.get(), "the cart was charged again after the restart");
        assertEquals(1, published.size(), "the cart was ordered again after the restart");
        ServiceException ex = assertThrows(ServiceException.class, () -> after.addItem(cart, 11, 1));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
    }

    @Test
    void checkoutStillSucceedsWhenKvIsUnreachable() {
        ShoppingCartService service = start();
        int cart = service.createCart(1001);
        service.addItem(cart, 10, 1);
        kv.unreachable = true;

        int orderId = service.checkout(cart, CARD);

        assertEquals(1, published.size());
        assertEquals(orderId, service.checkout(cart, CARD));
    }
}
