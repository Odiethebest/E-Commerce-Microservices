package com.example.shoppingcart.service;

import com.example.shoppingcart.api.ServiceException;
import com.example.shoppingcart.external.CartSnapshot;
import com.example.shoppingcart.external.CartSnapshotStore;
import com.example.shoppingcart.external.IdSequence;
import com.example.shoppingcart.external.OrderPublisher;
import com.example.shoppingcart.external.PaymentAuthorizer;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ShoppingCartServiceTest {

    private InMemorySnapshotStore snapshotStore;
    private RecordingAuthorizer paymentAuthorizer;
    private RecordingPublisher recordingPublisher;
    private OrderPublisher publisher;
    private ShoppingCartService service;

    @BeforeEach
    void setUp() {
        snapshotStore = new InMemorySnapshotStore();
        paymentAuthorizer = new RecordingAuthorizer(PaymentAuthorizer.Result.APPROVED);
        recordingPublisher = new RecordingPublisher();
        publisher = recordingPublisher;
        service = new ShoppingCartService(paymentAuthorizer, publisher, snapshotStore,
                IdSequence.counting(), IdSequence.counting(), new ObjectMapper());
    }

    @Test
    void checkoutPublishesOrderWhenPaymentApproved() {
        int cartId = service.createCart(1001);
        service.addItem(cartId, 10, 2);

        int orderId = service.checkout(cartId, "1234-5678-9012-3456");
        assertEquals(1, orderId);
        assertEquals(1, recordingPublisher.publishCount);
    }

    @Test
    void checkoutReturns402ForDeclinedPayment() {
        paymentAuthorizer = new RecordingAuthorizer(PaymentAuthorizer.Result.DECLINED);
        service = new ShoppingCartService(paymentAuthorizer, publisher, snapshotStore,
                IdSequence.counting(), IdSequence.counting(), new ObjectMapper());
        int cartId = service.createCart(1001);
        service.addItem(cartId, 10, 2);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.checkout(cartId, "1234-5678-9012-3456"));
        assertEquals(HttpStatus.PAYMENT_REQUIRED, ex.getStatus());
        assertEquals("DECLINED", ex.getCode());
    }

    @Test
    void checkoutReturns400WhenCartIsEmpty() {
        int cartId = service.createCart(1001);
        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.checkout(cartId, "1234-5678-9012-3456"));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
        assertEquals("INVALID_STATE", ex.getCode());
    }

    @Test
    void checkoutIsIdempotentForSameCart() {
        int cartId = service.createCart(1001);
        service.addItem(cartId, 10, 2);

        int firstOrderId = service.checkout(cartId, "1234-5678-9012-3456");
        int secondOrderId = service.checkout(cartId, "1234-5678-9012-3456");

        assertEquals(firstOrderId, secondOrderId);
        assertEquals(1, recordingPublisher.publishCount);
        assertEquals(1, paymentAuthorizer.callCount);
    }

    @Test
    void addItemFailsAfterCheckoutCompleted() {
        int cartId = service.createCart(1001);
        service.addItem(cartId, 10, 2);
        service.checkout(cartId, "1234-5678-9012-3456");

        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.addItem(cartId, 11, 1));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        assertEquals("INVALID_STATE", ex.getCode());
    }

    @Test
    void checkoutMapsPublishFailureConsistently() {
        publisher = new FailingPublisher();
        service = new ShoppingCartService(paymentAuthorizer, publisher, snapshotStore,
                IdSequence.counting(), IdSequence.counting(), new ObjectMapper());

        int cartId = service.createCart(1001);
        service.addItem(cartId, 10, 2);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.checkout(cartId, "1234-5678-9012-3456"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatus());
        assertEquals("ORDER_PUBLISH_FAILED", ex.getCode());
    }

    private static class RecordingPublisher implements OrderPublisher {
        int publishCount;

        @Override
        public void publish(String message) {
            publishCount++;
        }
    }

    private static class FailingPublisher implements OrderPublisher {
        @Override
        public void publish(String message) {
            throw new ServiceException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "ORDER_PUBLISH_FAILED",
                    "Failed to publish order message"
            );
        }
    }

    private static class RecordingAuthorizer implements PaymentAuthorizer {
        private final Result result;
        int callCount;

        private RecordingAuthorizer(Result result) {
            this.result = result;
        }

        @Override
        public Result authorize(String creditCardNumber, String idempotencyKey) {
            callCount++;
            return result;
        }
    }

    private static class InMemorySnapshotStore implements CartSnapshotStore {
        private CartSnapshot snapshot;

        @Override
        public void save(CartSnapshot snapshot) {
            this.snapshot = snapshot;
        }

        @Override
        public Optional<CartSnapshot> load(int cartId) {
            if (snapshot != null && snapshot.cartId() == cartId) {
                return Optional.of(snapshot);
            }
            return Optional.empty();
        }
    }
}
