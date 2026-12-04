package com.example.shoppingcart.service;

import com.example.shoppingcart.InMemoryKvClient;
import com.example.shoppingcart.KvCartSnapshotStore;
import com.example.shoppingcart.KvIdSequence;
import com.example.shoppingcart.api.ServiceException;
import com.example.shoppingcart.external.IdSequence;
import com.example.shoppingcart.external.OrderPublisher;
import com.example.shoppingcart.external.PaymentAuthorizer;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
        PaymentAuthorizer authorizer = (card, idempotencyKey) -> {
            authorizations.incrementAndGet();
            return PaymentAuthorizer.Result.APPROVED;
        };
        OrderPublisher publisher = published::add;
        return new ShoppingCartService(
                authorizer,
                publisher,
                new KvCartSnapshotStore(kv, objectMapper),
                new KvIdSequence("cart", kv, 100, 0, KvCartSnapshotStore.KEY_PREFIX),
                new KvIdSequence("order", kv, 100, 0, null),
                objectMapper);
    }

    @Test
    void aRestartedServiceDoesNotHandOutACartIdThatIsAlreadyInKv() {
        ShoppingCartService before = start();
        int alice = before.createCart(1001);
        before.addItem(alice, 10, 1);

        ShoppingCartService after = start();
        int bob = after.createCart(2002);

        assertNotEquals(alice, bob, "Bob got Alice's cart ID");
        assertEquals(1001, after.getCart(alice).getCustomerId(), "Alice's cart in KV was overwritten");
        assertEquals(Map.of(10, 1), after.getCart(alice).getItems());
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
    void aRestartedServiceDoesNotReuseOrderIds() {
        ShoppingCartService before = start();
        int first = before.createCart(1001);
        before.addItem(first, 10, 1);
        int firstOrder = before.checkout(first, CARD);

        ShoppingCartService after = start();
        int second = after.createCart(2002);
        after.addItem(second, 10, 1);

        assertNotEquals(firstOrder, after.checkout(second, CARD));
    }

    @Test
    void aCartSavedByAReleaseWithoutIdReservationIsNotOverwritten() throws Exception {
        // What earlier releases wrote: the Cart JSON, IDs from 1, and no high-water mark.
        kv.data.put("cart:1", "{\"cartId\":1,\"customerId\":1001,\"items\":{\"10\":2}}");
        kv.data.put("cart:2", "{\"cartId\":2,\"customerId\":1002,\"items\":{}}");

        ShoppingCartService service = start();
        int cart = service.createCart(2002);

        assertEquals(3, cart);
        assertEquals(1001, service.getCart(1).getCustomerId());
        assertEquals(Map.of(10, 2), service.getCart(1).getItems());
    }

    @Test
    void aCartCreatedWhileKvIsUnreachableLivesInMemoryAndNeverTouchesKv() {
        ShoppingCartService before = start();
        int alice = before.createCart(1001);
        before.addItem(alice, 10, 1);

        ShoppingCartService after = start();
        kv.unreachable = true;
        int bob = after.createCart(2002);
        kv.unreachable = false;
        after.addItem(bob, 20, 1);

        assertTrue(bob >= IdSequence.FIRST_MEMORY_ONLY_ID, "cart " + bob + " could be the key of a KV cart");
        assertEquals(2002, after.getCart(bob).getCustomerId());
        assertFalse(kv.data.containsKey("cart:" + bob), "a memory-only cart was saved to KV");

        ShoppingCartService restarted = start();
        kv.reads.clear();
        ServiceException gone = assertThrows(ServiceException.class, () -> restarted.getCart(bob));
        assertEquals(HttpStatus.NOT_FOUND, gone.getStatus());
        assertTrue(kv.reads.isEmpty(), "looked up a memory-only cart in KV: " + kv.reads);
        assertEquals(1001, restarted.getCart(alice).getCustomerId());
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
