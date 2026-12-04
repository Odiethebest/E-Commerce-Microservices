package com.example.shoppingcart.service;

import com.example.shoppingcart.api.ServiceException;
import com.example.shoppingcart.external.CartSnapshot;
import com.example.shoppingcart.external.CartSnapshotStore;
import com.example.shoppingcart.external.IdSequence;
import com.example.shoppingcart.external.OrderPublisher;
import com.example.shoppingcart.external.PaymentAuthorizer;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A checkout retried after an unknown payment outcome must reuse the payment's idempotency key,
 * so the authorizer answers with its earlier decision instead of charging again; after a final
 * answer, the next checkout is a new payment.
 */
class ShoppingCartServicePaymentRetryTest {

    private static final String CARD = "1234-5678-9012-3456";
    private static final String OTHER_CARD = "9999-8888-7777-6666";

    private final ScriptedAuthorizer authorizer = new ScriptedAuthorizer();
    private final ScriptedPublisher publisher = new ScriptedPublisher();
    private final ShoppingCartService service = new ShoppingCartService(
            authorizer, publisher, new NoSnapshots(), IdSequence.counting(), IdSequence.counting(), new ObjectMapper());

    @Test
    void aRetryAfterTheAuthorizerWasUnreachableReusesTheKey() {
        int cart = cartWithItem();
        authorizer.script(unavailable(), PaymentAuthorizer.Result.APPROVED);

        assertCheckoutFails(cart, CARD, HttpStatus.SERVICE_UNAVAILABLE);
        service.checkout(cart, CARD);

        assertEquals(authorizer.keys.get(0), authorizer.keys.get(1));
    }

    @Test
    void aRetryAfterTheOrderCouldNotBePublishedReusesTheKey() {
        int cart = cartWithItem();
        authorizer.script(PaymentAuthorizer.Result.APPROVED, PaymentAuthorizer.Result.APPROVED);
        publisher.failNext();

        assertCheckoutFails(cart, CARD, HttpStatus.SERVICE_UNAVAILABLE);
        service.checkout(cart, CARD);

        assertEquals(authorizer.keys.get(0), authorizer.keys.get(1));
        assertEquals(1, publisher.published);
    }

    @Test
    void aCheckoutAfterADeclineIsANewPayment() {
        int cart = cartWithItem();
        authorizer.script(PaymentAuthorizer.Result.DECLINED, PaymentAuthorizer.Result.APPROVED);

        assertCheckoutFails(cart, CARD, HttpStatus.PAYMENT_REQUIRED);
        service.checkout(cart, CARD);

        assertNotEquals(authorizer.keys.get(0), authorizer.keys.get(1));
    }

    @Test
    void aCheckoutAfterAnInvalidCardIsANewPayment() {
        int cart = cartWithItem();
        authorizer.script(PaymentAuthorizer.Result.INVALID_FORMAT, PaymentAuthorizer.Result.APPROVED);

        assertCheckoutFails(cart, CARD, HttpStatus.BAD_REQUEST);
        service.checkout(cart, CARD);

        assertNotEquals(authorizer.keys.get(0), authorizer.keys.get(1));
    }

    @Test
    void aRetryWithAnotherCardIsANewPayment() {
        int cart = cartWithItem();
        authorizer.script(unavailable(), PaymentAuthorizer.Result.APPROVED);

        assertCheckoutFails(cart, CARD, HttpStatus.SERVICE_UNAVAILABLE);
        service.checkout(cart, OTHER_CARD);

        assertNotEquals(authorizer.keys.get(0), authorizer.keys.get(1));
    }

    @Test
    void eachCartIsItsOwnPayment() {
        int first = cartWithItem();
        int second = cartWithItem();
        authorizer.script(PaymentAuthorizer.Result.APPROVED, PaymentAuthorizer.Result.APPROVED);

        service.checkout(first, CARD);
        service.checkout(second, CARD);

        assertNotEquals(authorizer.keys.get(0), authorizer.keys.get(1));
    }

    private int cartWithItem() {
        int cart = service.createCart(1001);
        service.addItem(cart, 10, 1);
        return cart;
    }

    private void assertCheckoutFails(int cart, String card, HttpStatus status) {
        ServiceException ex = assertThrows(ServiceException.class, () -> service.checkout(cart, card));
        assertEquals(status, ex.getStatus());
    }

    private static ServiceException unavailable() {
        return new ServiceException(HttpStatus.SERVICE_UNAVAILABLE, "CCA_UNAVAILABLE", "Credit card authorizer is unavailable");
    }

    /** Answers with the scripted results in order; a ServiceException is thrown. */
    private static final class ScriptedAuthorizer implements PaymentAuthorizer {
        private final Deque<Object> answers = new ArrayDeque<>();
        final List<String> keys = new ArrayList<>();

        void script(Object... results) {
            answers.addAll(List.of(results));
        }

        @Override
        public Result authorize(String creditCardNumber, String idempotencyKey) {
            keys.add(idempotencyKey);
            Object answer = answers.remove();
            if (answer instanceof ServiceException ex) {
                throw ex;
            }
            return (Result) answer;
        }
    }

    private static final class ScriptedPublisher implements OrderPublisher {
        private boolean failNext;
        int published;

        void failNext() {
            failNext = true;
        }

        @Override
        public void publish(String message) {
            if (failNext) {
                failNext = false;
                throw new ServiceException(HttpStatus.SERVICE_UNAVAILABLE, "ORDER_PUBLISH_FAILED", "Failed to publish order message");
            }
            published++;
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
