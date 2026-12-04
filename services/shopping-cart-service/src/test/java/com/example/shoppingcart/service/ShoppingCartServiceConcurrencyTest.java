package com.example.shoppingcart.service;

import com.example.shoppingcart.api.ServiceException;
import com.example.shoppingcart.external.CartSnapshot;
import com.example.shoppingcart.external.CartSnapshotStore;
import com.example.shoppingcart.external.IdSequence;
import com.example.shoppingcart.external.OrderPublisher;
import com.example.shoppingcart.external.PaymentAuthorizer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Concurrency guarantees of the checkout contract in docs/runbooks/failure-modes.md:
 * one cart is never authorized or published twice, and no item is accepted
 * once its cart's order has been built.
 */
class ShoppingCartServiceConcurrencyTest {

    private static final long TIMEOUT_MS = 5_000;
    private static final String CARD = "1234-5678-9012-3456";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final GatedAuthorizer authorizer = new GatedAuthorizer();
    private final RecordingPublisher publisher = new RecordingPublisher();
    private final List<Thread> threads = new ArrayList<>();
    private ShoppingCartService service;

    @BeforeEach
    void setUp() {
        service = new ShoppingCartService(authorizer, publisher, new NoSnapshots(),
                IdSequence.counting(), IdSequence.counting(), objectMapper);
    }

    @AfterEach
    void releaseEverything() throws InterruptedException {
        authorizer.releaseAll();
        publisher.release();
        for (Thread thread : threads) {
            thread.join(TIMEOUT_MS);
        }
    }

    @Test
    void retriesAfterAFailedCheckoutNeverAuthorizeOrPublishTwice() throws Exception {
        int cartId = cartWithItem(10, 2);
        authorizer.failCall(0, new ServiceException(
                HttpStatus.SERVICE_UNAVAILABLE, "CCA_UNAVAILABLE", "Credit card authorizer is unavailable"));

        Attempt<Integer> first = start(() -> service.checkout(cartId, CARD));
        awaitCondition("first checkout is authorizing", () -> authorizer.calls() == 1);

        Attempt<Integer> second = start(() -> service.checkout(cartId, CARD));
        awaitCondition("second checkout waits for the first", () -> isWaiting(second));

        authorizer.release(0);
        assertEquals("CCA_UNAVAILABLE", first.failure().getCode());
        awaitCondition("second checkout is authorizing", () -> authorizer.calls() == 2);

        Attempt<Integer> third = start(() -> service.checkout(cartId, CARD));
        awaitCondition("third checkout waits or authorizes",
                () -> isWaiting(third) || authorizer.calls() == 3);

        authorizer.releaseAll();
        int secondOrderId = second.value();
        int thirdOrderId = third.value();

        assertEquals(1, authorizer.maxConcurrentCalls(), "one cart was authorized twice at once");
        assertEquals(1, publisher.messages.size(), "one cart published more than one order");
        assertEquals(secondOrderId, thirdOrderId);
    }

    @Test
    void anItemAddedWhilePaymentIsAuthorizingDoesNotChangeTheOrder() throws Exception {
        int cartId = cartWithItem(10, 2);

        Attempt<Integer> checkout = start(() -> service.checkout(cartId, CARD));
        awaitCondition("checkout is authorizing", () -> authorizer.calls() == 1);

        Attempt<Void> addItem = startAddItem(cartId, 99);
        awaitCondition("addItem finished or waits for the checkout",
                () -> addItem.isDone() || isWaiting(addItem));

        authorizer.releaseAll();
        checkout.value();

        assertEquals(List.of(10), publishedProductIds(), "the cart changed after payment was authorized");
        assertRejectedAsCheckedOut(addItem);
    }

    @Test
    void anItemAddedWhileTheOrderIsPublishingIsRejectedNotSilentlyDropped() throws Exception {
        int cartId = cartWithItem(10, 2);
        authorizer.releaseAll();
        publisher.holdNextPublish();

        Attempt<Integer> checkout = start(() -> service.checkout(cartId, CARD));
        awaitCondition("checkout is publishing", () -> publisher.publishing.get() == 1);

        Attempt<Void> addItem = startAddItem(cartId, 99);
        awaitCondition("addItem finished or waits for the checkout",
                () -> addItem.isDone() || isWaiting(addItem));

        publisher.release();
        checkout.value();

        assertEquals(List.of(10), publishedProductIds());
        assertRejectedAsCheckedOut(addItem);
    }

    @Test
    void aCartCanStillChangeAndCheckOutAfterAFailedCheckout() throws Exception {
        int cartId = cartWithItem(10, 2);
        authorizer.failCall(0, new ServiceException(HttpStatus.PAYMENT_REQUIRED, "DECLINED", "Payment declined"));
        authorizer.releaseAll();

        ServiceException declined = assertThrowsService(() -> service.checkout(cartId, CARD));
        assertEquals("DECLINED", declined.getCode());

        service.addItem(cartId, 11, 1);
        int orderId = service.checkout(cartId, CARD);

        assertEquals(1, orderId);
        assertEquals(List.of(10, 11), publishedProductIds());
    }

    @Test
    void twoRequestsThatLoadTheSameCartFromKvBothKeepTheirItems() throws Exception {
        // Each load returns a fresh copy, as a KV read does, and the two loads overlap.
        OverlappingSnapshots snapshots = new OverlappingSnapshots(new CartSnapshot(7, 1001, Map.of(), null, null));
        service = new ShoppingCartService(authorizer, publisher, snapshots,
                IdSequence.counting(), IdSequence.counting(), objectMapper);

        Attempt<Void> first = startAddItem(7, 10);
        Attempt<Void> second = startAddItem(7, 11);
        first.value();
        second.value();

        assertEquals(java.util.Set.of(10, 11), service.getCart(7).getItems().keySet(),
                "an item was added to a copy of the cart that was then thrown away");
    }

    private int cartWithItem(int productId, int quantity) {
        int cartId = service.createCart(1001);
        service.addItem(cartId, productId, quantity);
        return cartId;
    }

    private List<Integer> publishedProductIds() throws Exception {
        assertEquals(1, publisher.messages.size());
        List<Integer> ids = new ArrayList<>();
        for (JsonNode item : objectMapper.readTree(publisher.messages.get(0)).get("items")) {
            ids.add(item.get("product_id").asInt());
        }
        ids.sort(Integer::compare);
        return ids;
    }

    private Attempt<Void> startAddItem(int cartId, int productId) {
        return start(() -> {
            service.addItem(cartId, productId, 1);
            return null;
        });
    }

    private static void assertRejectedAsCheckedOut(Attempt<Void> addItem) throws InterruptedException {
        ServiceException rejected = addItem.failure();
        assertEquals(HttpStatus.CONFLICT, rejected.getStatus());
        assertEquals("INVALID_STATE", rejected.getCode());
    }

    private <T> Attempt<T> start(Callable<T> call) {
        Attempt<T> attempt = new Attempt<>(call);
        threads.add(attempt.thread);
        attempt.thread.start();
        return attempt;
    }

    private static boolean isWaiting(Attempt<?> attempt) {
        Thread.State state = attempt.thread.getState();
        return state == Thread.State.BLOCKED
                || state == Thread.State.WAITING
                || state == Thread.State.TIMED_WAITING;
    }

    private static void awaitCondition(String description, BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TIMEOUT_MS);
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                fail("Timed out waiting until " + description);
            }
            Thread.sleep(5);
        }
    }

    private static ServiceException assertThrowsService(Runnable call) {
        try {
            call.run();
        } catch (ServiceException ex) {
            return ex;
        }
        return fail("expected a ServiceException");
    }

    /** Runs a call on its own thread and keeps its result or exception. */
    private static final class Attempt<T> {
        private final AtomicReference<T> result = new AtomicReference<>();
        private final AtomicReference<Throwable> error = new AtomicReference<>();
        private final CountDownLatch done = new CountDownLatch(1);
        private final Thread thread;

        private Attempt(Callable<T> call) {
            this.thread = new Thread(() -> {
                try {
                    result.set(call.call());
                } catch (Throwable t) {
                    error.set(t);
                } finally {
                    done.countDown();
                }
            });
            this.thread.setDaemon(true);
        }

        boolean isDone() {
            return done.getCount() == 0;
        }

        T value() throws InterruptedException {
            assertTrue(done.await(TIMEOUT_MS, TimeUnit.MILLISECONDS), "call did not finish");
            if (error.get() != null) {
                fail("expected a result, got " + error.get());
            }
            return result.get();
        }

        ServiceException failure() throws InterruptedException {
            assertTrue(done.await(TIMEOUT_MS, TimeUnit.MILLISECONDS), "call did not finish");
            assertFalse(error.get() == null, "expected a ServiceException, but the call succeeded");
            if (!(error.get() instanceof ServiceException serviceException)) {
                return fail("expected a ServiceException, got " + error.get());
            }
            return serviceException;
        }
    }

    /**
     * Approves every call unless told otherwise, but each call waits at its own
     * gate until the test releases it. Records how many calls overlapped.
     */
    private static final class GatedAuthorizer implements PaymentAuthorizer {
        private final List<CountDownLatch> gates = new CopyOnWriteArrayList<>();
        private final List<RuntimeException> failures = new CopyOnWriteArrayList<>();
        private final AtomicInteger calls = new AtomicInteger();
        private final AtomicInteger inside = new AtomicInteger();
        private final AtomicInteger maxInside = new AtomicInteger();
        private volatile boolean releasedAll;

        GatedAuthorizer() {
            for (int i = 0; i < 10; i++) {
                gates.add(new CountDownLatch(1));
                failures.add(null);
            }
        }

        void failCall(int call, RuntimeException failure) {
            failures.set(call, failure);
        }

        void release(int call) {
            gates.get(call).countDown();
        }

        void releaseAll() {
            releasedAll = true;
            gates.forEach(CountDownLatch::countDown);
        }

        int calls() {
            return calls.get();
        }

        int maxConcurrentCalls() {
            return maxInside.get();
        }

        @Override
        public Result authorize(String creditCardNumber, String idempotencyKey) {
            int call = calls.getAndIncrement();
            maxInside.accumulateAndGet(inside.incrementAndGet(), Math::max);
            try {
                if (!releasedAll && !gates.get(call).await(TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                    throw new IllegalStateException("test never released call " + call);
                }
                if (failures.get(call) != null) {
                    throw failures.get(call);
                }
                return Result.APPROVED;
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(ex);
            } finally {
                inside.decrementAndGet();
            }
        }
    }

    /** Records each order; can hold one publish until the test releases it. */
    private static final class RecordingPublisher implements OrderPublisher {
        private final List<String> messages = new CopyOnWriteArrayList<>();
        private final AtomicInteger publishing = new AtomicInteger();
        private volatile CountDownLatch hold;

        void holdNextPublish() {
            hold = new CountDownLatch(1);
        }

        void release() {
            if (hold != null) {
                hold.countDown();
            }
        }

        @Override
        public void publish(String message) {
            publishing.incrementAndGet();
            try {
                CountDownLatch gate = hold;
                if (gate != null && !gate.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                    throw new IllegalStateException("test never released the publish");
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(ex);
            }
            messages.add(message);
        }
    }

    /** Holds two loads until both have started, then lets both go on. */
    private static final class OverlappingSnapshots implements CartSnapshotStore {
        private final CartSnapshot stored;
        private final java.util.concurrent.CyclicBarrier bothLoading = new java.util.concurrent.CyclicBarrier(2);

        OverlappingSnapshots(CartSnapshot stored) {
            this.stored = stored;
        }

        @Override
        public void save(CartSnapshot snapshot) {
        }

        @Override
        public Optional<CartSnapshot> load(int cartId) {
            try {
                bothLoading.await(TIMEOUT_MS, TimeUnit.MILLISECONDS);
            } catch (Exception ex) {
                // Only one load happened: nothing raced, nothing to wait for.
            }
            // Each load then builds its own Cart from the snapshot, as a KV read does.
            return Optional.of(stored);
        }
    }

    private static final class NoSnapshots implements CartSnapshotStore {
        @Override
        public void save(CartSnapshot snapshot) {
        }

        @Override
        public Optional<CartSnapshot> load(int cartId) {
            return Optional.empty();
        }
    }
}
