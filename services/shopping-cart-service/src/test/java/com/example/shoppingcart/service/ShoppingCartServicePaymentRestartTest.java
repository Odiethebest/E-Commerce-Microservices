package com.example.shoppingcart.service;

import com.example.shoppingcart.InMemoryKvClient;
import com.example.shoppingcart.KvCartSnapshotStore;
import com.example.shoppingcart.KvIdSequence;
import com.example.shoppingcart.api.ServiceException;
import com.example.shoppingcart.external.CartSnapshot;
import com.example.shoppingcart.external.CartSnapshotStore;
import com.example.shoppingcart.external.PaymentAuthorizer;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * With KV enabled, a payment whose outcome is unknown keeps its idempotency key across a restart
 * of the service, so the authorizer answers the next checkout with its earlier decision instead
 * of charging again. Two services sharing one KV model the service before and after a restart.
 */
class ShoppingCartServicePaymentRestartTest {

    private static final String CARD = "1234-5678-9012-3456";
    private static final String OTHER_CARD = "9999-8888-7777-6666";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final InMemoryKvClient kv = new InMemoryKvClient();
    private final KvCartSnapshotStore snapshots = new KvCartSnapshotStore(kv, objectMapper);
    private final StallingSnapshots stallingSnapshots = new StallingSnapshots(snapshots);
    private final Authorizer authorizer = new Authorizer();
    private final List<String> published = new ArrayList<>();

    private ShoppingCartService start() {
        return new ShoppingCartService(
                authorizer,
                published::add,
                stallingSnapshots,
                new KvIdSequence("cart", kv, 100, 0, KvCartSnapshotStore.KEY_PREFIX),
                new KvIdSequence("order", kv, 100, 0, null),
                objectMapper);
    }

    @Test
    void aPaymentWhoseAnswerWasLostIsNotChargedAgainAfterARestart() {
        ShoppingCartService before = start();
        int cart = cartWithItem(before);
        authorizer.next(Authorizer.Mode.LOSE_ANSWER);
        assertCheckoutFails(before, cart, CARD, HttpStatus.SERVICE_UNAVAILABLE);

        ShoppingCartService after = start();
        after.checkout(cart, CARD);

        assertEquals(1, authorizer.decisions, "the payment was authorized again after the restart");
        assertEquals(1, authorizer.replays);
        assertEquals(1, published.size());
    }

    @Test
    void theKeyIsInKvBeforeTheAuthorizerHearsOfIt() {
        ShoppingCartService service = start();
        int cart = cartWithItem(service);
        List<String> keysInKv = new ArrayList<>();
        authorizer.beforeDeciding = () -> keysInKv.add(snapshot(cart).paymentIdempotencyKey());

        service.checkout(cart, CARD);

        assertEquals(List.of(authorizer.keys.get(0)), keysInKv);
    }

    @Test
    void addingAnItemWhileAPaymentIsOpenKeepsItsKey() {
        ShoppingCartService before = start();
        int cart = cartWithItem(before);
        authorizer.next(Authorizer.Mode.LOSE_ANSWER);
        assertCheckoutFails(before, cart, CARD, HttpStatus.SERVICE_UNAVAILABLE);
        before.addItem(cart, 11, 1);

        start().checkout(cart, CARD);

        assertEquals(1, authorizer.decisions);
    }

    @Test
    void aCheckoutWithAnotherCardAfterARestartIsANewPayment() {
        ShoppingCartService before = start();
        int cart = cartWithItem(before);
        authorizer.next(Authorizer.Mode.LOSE_ANSWER);
        assertCheckoutFails(before, cart, CARD, HttpStatus.SERVICE_UNAVAILABLE);

        start().checkout(cart, OTHER_CARD);

        assertEquals(3, authorizer.keys.size());
        assertEquals(authorizer.keys.get(0), authorizer.keys.get(1), "the restored key was not tried first");
        assertNotEquals(authorizer.keys.get(1), authorizer.keys.get(2), "no new key after the authorizer said the key was another card's");
        assertEquals(2, authorizer.decisions);
        assertEquals(1, published.size());
    }

    @Test
    void afterARestartTheCardOfARestoredKeyIsLearnedOnlyFromAnAnswer() {
        ShoppingCartService before = start();
        int cart = cartWithItem(before);
        authorizer.next(Authorizer.Mode.LOSE_ANSWER);
        assertCheckoutFails(before, cart, CARD, HttpStatus.SERVICE_UNAVAILABLE);

        ShoppingCartService after = start();
        authorizer.next(Authorizer.Mode.UNREACHABLE);
        assertCheckoutFails(after, cart, OTHER_CARD, HttpStatus.SERVICE_UNAVAILABLE);
        after.checkout(cart, CARD);

        assertEquals(1, authorizer.decisions, "the first card was charged again");
    }

    @Test
    void aDeclinedPaymentIsNotReplayedAfterARestart() {
        ShoppingCartService before = start();
        int cart = cartWithItem(before);
        authorizer.next(Authorizer.Mode.DECLINE);
        assertCheckoutFails(before, cart, CARD, HttpStatus.PAYMENT_REQUIRED);
        assertNull(snapshot(cart).paymentIdempotencyKey());

        start().checkout(cart, CARD);

        assertEquals(2, authorizer.decisions);
        assertEquals(0, authorizer.replays);
        assertNotEquals(authorizer.keys.get(0), authorizer.keys.get(1));
    }

    @Test
    void aSnapshotReadBeforeACheckoutDoesNotBringBackTheKeyThatCheckoutClosed() throws Exception {
        ShoppingCartService before = start();
        int cart = cartWithItem(before);
        authorizer.next(Authorizer.Mode.DECLINE_AND_LOSE_ANSWER);
        assertCheckoutFails(before, cart, CARD, HttpStatus.SERVICE_UNAVAILABLE);

        ShoppingCartService after = start();
        // A request reads the snapshot, open key and all, then stalls before using it.
        CountDownLatch read = stallingSnapshots.stallNextLoad();
        Thread stalled = new Thread(() -> after.getCart(cart));
        stalled.start();
        assertTrue(read.await(5, TimeUnit.SECONDS));
        // Meanwhile the payment gets its final answer, the decline, and its key is closed.
        assertCheckoutFails(after, cart, CARD, HttpStatus.PAYMENT_REQUIRED);
        stallingSnapshots.resume();
        stalled.join(5_000);

        after.checkout(cart, CARD);

        assertEquals(2, authorizer.decisions, "the closed key was used again, so the decline was replayed");
    }

    @Test
    void aCheckedOutCartKeepsItsOrderIdButNoPaymentKey() {
        ShoppingCartService service = start();
        int cart = cartWithItem(service);

        int orderId = service.checkout(cart, CARD);

        CartSnapshot saved = snapshot(cart);
        assertEquals(orderId, saved.orderId());
        assertNull(saved.paymentIdempotencyKey());
    }

    @Test
    void anOpenCartWithNoPaymentHasNoPaymentKey() {
        ShoppingCartService service = start();
        int cart = cartWithItem(service);

        assertNull(snapshot(cart).paymentIdempotencyKey());
    }

    private CartSnapshot snapshot(int cart) {
        CartSnapshot saved = snapshots.load(cart).orElse(null);
        assertNotNull(saved, "no snapshot of cart " + cart + " in KV");
        return saved;
    }

    private static int cartWithItem(ShoppingCartService service) {
        int cart = service.createCart(1001);
        service.addItem(cart, 10, 1);
        return cart;
    }

    private static void assertCheckoutFails(ShoppingCartService service, int cart, String card, HttpStatus status) {
        ServiceException ex = assertThrows(ServiceException.class, () -> service.checkout(cart, card));
        assertEquals(status, ex.getStatus());
    }

    /**
     * Behaves as credit-card-authorizer does with an Idempotency-Key: decides a key once, answers
     * a repeat with the same card with that decision, and a repeat with another card with
     * KEY_REUSED. It keeps its keys across the cart service's restarts.
     */
    private static final class Authorizer implements PaymentAuthorizer {

        enum Mode {
            /** Decline the next new payment. */
            DECLINE,
            /** Decide as usual, but the answer never reaches the cart service. */
            LOSE_ANSWER,
            /** Decline the next new payment, and the answer never reaches the cart service. */
            DECLINE_AND_LOSE_ANSWER,
            /** The request never reaches the authorizer. */
            UNREACHABLE
        }

        private final Map<String, String> cardByKey = new HashMap<>();
        private final Map<String, Result> decisionByKey = new HashMap<>();
        private final Deque<Mode> modes = new ArrayDeque<>();
        final List<String> keys = new ArrayList<>();
        Runnable beforeDeciding = () -> {
        };
        int decisions;
        int replays;

        void next(Mode mode) {
            modes.add(mode);
        }

        @Override
        public Result authorize(String creditCardNumber, String idempotencyKey) {
            keys.add(idempotencyKey);
            Mode mode = modes.poll();
            if (mode == Mode.UNREACHABLE) {
                throw unavailable();
            }
            Result result;
            if (decisionByKey.containsKey(idempotencyKey)) {
                if (!cardByKey.get(idempotencyKey).equals(creditCardNumber)) {
                    return Result.KEY_REUSED;
                }
                replays++;
                result = decisionByKey.get(idempotencyKey);
            } else {
                beforeDeciding.run();
                decisions++;
                result = mode == Mode.DECLINE || mode == Mode.DECLINE_AND_LOSE_ANSWER ? Result.DECLINED : Result.APPROVED;
                cardByKey.put(idempotencyKey, creditCardNumber);
                decisionByKey.put(idempotencyKey, result);
            }
            if (mode == Mode.LOSE_ANSWER || mode == Mode.DECLINE_AND_LOSE_ANSWER) {
                throw unavailable();
            }
            return result;
        }

        private static ServiceException unavailable() {
            return new ServiceException(HttpStatus.SERVICE_UNAVAILABLE, "CCA_UNAVAILABLE", "Credit card authorizer is unavailable");
        }
    }

    /** The KV snapshot store, but a load can be told to stall after it has read the snapshot. */
    private static final class StallingSnapshots implements CartSnapshotStore {
        private final CartSnapshotStore kv;
        private volatile CountDownLatch read;
        private final CountDownLatch resume = new CountDownLatch(1);

        StallingSnapshots(CartSnapshotStore kv) {
            this.kv = kv;
        }

        /** Counts down once the next load has read its snapshot; that load then waits for {@link #resume()}. */
        CountDownLatch stallNextLoad() {
            read = new CountDownLatch(1);
            return read;
        }

        void resume() {
            resume.countDown();
        }

        @Override
        public void save(CartSnapshot snapshot) {
            kv.save(snapshot);
        }

        @Override
        public Optional<CartSnapshot> load(int cartId) {
            Optional<CartSnapshot> snapshot = kv.load(cartId);
            CountDownLatch stall = read;
            if (stall != null) {
                read = null;
                stall.countDown();
                try {
                    resume.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
            return snapshot;
        }
    }
}
