package com.example.shoppingcart.service;

import com.example.shoppingcart.Cart;
import com.example.shoppingcart.api.ServiceException;
import com.example.shoppingcart.external.CartSnapshotStore;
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
    private PaymentAuthorizer paymentAuthorizer;
    private RecordingPublisher publisher;
    private ShoppingCartService service;

    @BeforeEach
    void setUp() {
        snapshotStore = new InMemorySnapshotStore();
        paymentAuthorizer = card -> PaymentAuthorizer.Result.APPROVED;
        publisher = new RecordingPublisher();
        service = new ShoppingCartService(paymentAuthorizer, publisher, snapshotStore, new ObjectMapper());
    }

    @Test
    void checkoutPublishesOrderWhenPaymentApproved() {
        int cartId = service.createCart(1001);
        service.addItem(cartId, 10, 2);

        int orderId = service.checkout(cartId, "1234-5678-9012-3456");
        assertEquals(1, orderId);
        assertEquals(1, publisher.publishCount);
    }

    @Test
    void checkoutReturns402ForDeclinedPayment() {
        paymentAuthorizer = card -> PaymentAuthorizer.Result.DECLINED;
        service = new ShoppingCartService(paymentAuthorizer, publisher, snapshotStore, new ObjectMapper());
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

    private static class RecordingPublisher implements OrderPublisher {
        int publishCount;

        @Override
        public void publish(String message) {
            publishCount++;
        }
    }

    private static class InMemorySnapshotStore implements CartSnapshotStore {
        private Cart cart;

        @Override
        public void save(Cart cart) {
            this.cart = cart;
        }

        @Override
        public Optional<Cart> load(int cartId) {
            if (cart != null && cart.getCartId() == cartId) {
                return Optional.of(cart);
            }
            return Optional.empty();
        }
    }
}
