package com.example.shoppingcart.service;

import com.example.shoppingcart.Cart;
import com.example.shoppingcart.api.ServiceException;
import com.example.shoppingcart.external.CartSnapshot;
import com.example.shoppingcart.external.CartSnapshotStore;
import com.example.shoppingcart.external.IdSequence;
import com.example.shoppingcart.external.OrderPublisher;
import com.example.shoppingcart.external.PaymentAuthorizer;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Cart state and the checkout flow. The failure and concurrency contract is in
 * docs/runbooks/failure-modes.md.
 *
 * <p>Every change to a cart and every checkout of it run under that cart's
 * lock, so a cart's contents are frozen from the moment its checkout starts:
 * an item added meanwhile waits, then is rejected with 409 if the checkout
 * succeeded. Concurrent checkouts of one cart run one at a time, so it is
 * authorized and published at most once.
 *
 * <p>With KV enabled, a cart outlives a restart: its snapshot, checkout state included, is
 * saved after every change, and its ID is reserved so no later cart gets it. When KV cannot
 * reserve one, the cart gets an ID from the memory-only range and is never saved, so it can
 * never overwrite, or be mistaken for, a cart in KV.
 *
 * <p>A cart's payment is authorized with an idempotency key that stays the same until the
 * authorizer gives a final answer, so retrying a checkout whose payment outcome is unknown
 * never charges twice. With KV enabled the key is in the cart's snapshot before the authorizer
 * hears of it, so this holds across a restart too.
 */
@Service
public class ShoppingCartService {

    private static final Logger log = LoggerFactory.getLogger(ShoppingCartService.class);

    private final Map<Integer, Cart> cartStore = new ConcurrentHashMap<>();
    private final Map<Integer, Integer> completedCheckouts = new ConcurrentHashMap<>();
    /**
     * One lock per cart, kept as long as the cart is. Never remove an entry
     * while the cart can still be used: a thread already waiting on the removed
     * lock and a newcomer that creates a fresh one would then run concurrently.
     */
    private final Map<Integer, Object> cartLocks = new ConcurrentHashMap<>();
    /** The payment attempt of each cart whose last checkout ended without a final answer. */
    private final Map<Integer, PaymentAttempt> openPaymentAttempts = new ConcurrentHashMap<>();

    private final PaymentAuthorizer paymentAuthorizer;
    private final OrderPublisher orderPublisher;
    private final CartSnapshotStore snapshotStore;
    private final IdSequence cartIds;
    private final IdSequence orderIds;
    private final ObjectMapper objectMapper;

    public ShoppingCartService(PaymentAuthorizer paymentAuthorizer,
                               OrderPublisher orderPublisher,
                               CartSnapshotStore snapshotStore,
                               @Qualifier("cartIds") IdSequence cartIds,
                               @Qualifier("orderIds") IdSequence orderIds,
                               ObjectMapper objectMapper) {
        this.paymentAuthorizer = paymentAuthorizer;
        this.orderPublisher = orderPublisher;
        this.snapshotStore = snapshotStore;
        this.cartIds = cartIds;
        this.orderIds = orderIds;
        this.objectMapper = objectMapper;
    }

    public int createCart(Integer customerId) {
        if (customerId == null || customerId < 1) {
            throw new ServiceException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "customer_id must be >= 1");
        }
        OptionalInt reserved = cartIds.next();
        if (reserved.isPresent()) {
            Cart cart = new Cart(reserved.getAsInt(), customerId);
            cartStore.put(cart.getCartId(), cart);
            saveSnapshot(cart);
            return cart.getCartId();
        }
        while (true) {
            Cart cart = new Cart(memoryOnlyId(), customerId);
            if (cartStore.putIfAbsent(cart.getCartId(), cart) == null) {
                log.warn("KV is unreachable, so cart {} is kept in memory only and is not saved to KV",
                        cart.getCartId());
                return cart.getCartId();
            }
        }
    }

    public void addItem(Integer cartId, Integer productId, Integer quantity) {
        Cart cart = requireCart(cartId);
        synchronized (lockFor(cartId)) {
            if (completedCheckouts.containsKey(cartId)) {
                throw new ServiceException(HttpStatus.CONFLICT, "INVALID_STATE", "Cart already checked out");
            }
            if (productId == null || productId < 1 || quantity == null || quantity < 1) {
                throw new ServiceException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "product_id and quantity must be >= 1");
            }
            cart.addItem(productId, quantity);
            // Under the lock, so snapshots reach the store in the order the cart changed.
            saveSnapshot(cart);
        }
    }

    public Cart getCart(Integer cartId) {
        return requireCart(cartId);
    }

    public int checkout(Integer cartId, String creditCardNumber) {
        Cart cart = requireCart(cartId);
        if (creditCardNumber == null || creditCardNumber.isBlank()) {
            throw new ServiceException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "credit_card_number is required");
        }

        Integer existingOrderId = completedCheckouts.get(cartId);
        if (existingOrderId != null) {
            return existingOrderId;
        }

        synchronized (lockFor(cartId)) {
            existingOrderId = completedCheckouts.get(cartId);
            if (existingOrderId != null) {
                return existingOrderId;
            }
            if (cart.getItems().isEmpty()) {
                throw new ServiceException(HttpStatus.BAD_REQUEST, "INVALID_STATE", "Cart is empty");
            }

            int orderId = authorizeAndPublish(cart, creditCardNumber);
            completedCheckouts.put(cartId, orderId);
            openPaymentAttempts.remove(cartId);
            // So the cart is still checked out after a restart. Best effort, like every snapshot:
            // the order is already placed whatever happens here.
            saveSnapshot(cart);
            return orderId;
        }
    }

    private int authorizeAndPublish(Cart cart, String creditCardNumber) {
        try {
            String card = fingerprint(creditCardNumber);
            PaymentAttempt attempt = paymentAttemptFor(cart, card);
            PaymentAuthorizer.Result result = paymentAuthorizer.authorize(creditCardNumber, attempt.idempotencyKey());
            if (result == PaymentAuthorizer.Result.KEY_REUSED) {
                // The authorizer holds the key for another card, so the attempt came from a
                // snapshot, which does not keep the card, and this checkout is with a new card:
                // a new payment, as a change of card was before the restart.
                attempt = startPaymentAttempt(cart, card);
                result = paymentAuthorizer.authorize(creditCardNumber, attempt.idempotencyKey());
            }
            if (result == PaymentAuthorizer.Result.INVALID_FORMAT) {
                closePaymentAttempt(cart);
                throw new ServiceException(HttpStatus.BAD_REQUEST, "INVALID_FORMAT", "Invalid credit card format");
            }
            if (result == PaymentAuthorizer.Result.DECLINED) {
                closePaymentAttempt(cart);
                throw new ServiceException(HttpStatus.PAYMENT_REQUIRED, "DECLINED", "Payment declined");
            }
            if (result != PaymentAuthorizer.Result.APPROVED) {
                throw new IllegalStateException("The authorizer took a new idempotency key for a reused one");
            }
            // Approved, so the authorizer now holds the key with this card. Until the order is
            // published the attempt stays open: if publishing fails, the next checkout gets this
            // approval again instead of a second charge.
            openPaymentAttempts.put(cart.getCartId(), new PaymentAttempt(attempt.idempotencyKey(), card));

            int orderId = orderIds.next().orElseGet(ShoppingCartService::memoryOnlyId);
            orderPublisher.publish(orderMessage(orderId, cart));
            return orderId;
        } catch (ServiceException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new ServiceException(HttpStatus.INTERNAL_SERVER_ERROR, "ORDER_PROCESSING_FAILED", "Failed to process order");
        }
    }

    private String orderMessage(int orderId, Cart cart) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map.Entry<Integer, Integer> entry : cart.getItems().entrySet()) {
            Map<String, Object> item = new HashMap<>();
            item.put("product_id", entry.getKey());
            item.put("quantity", entry.getValue());
            items.add(item);
        }
        Map<String, Object> order = new HashMap<>();
        order.put("order_id", String.valueOf(orderId));
        order.put("items", items);
        try {
            return objectMapper.writeValueAsString(order);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Could not serialize order " + orderId, ex);
        }
    }

    /**
     * The payment attempt a checkout makes, under the cart's lock. It continues the cart's open
     * attempt if the card is the same, or may be: that attempt may have been authorized without
     * this service hearing of it (the authorizer timed out) or without the order being published,
     * and its key makes the authorizer answer with that decision instead of charging again. An
     * attempt restored from a snapshot has no card on record until the authorizer answers; if the
     * card is another, the authorizer says so ({@code KEY_REUSED}). Otherwise, a new attempt.
     */
    private PaymentAttempt paymentAttemptFor(Cart cart, String card) {
        PaymentAttempt open = openPaymentAttempts.get(cart.getCartId());
        if (open != null && (open.cardFingerprint() == null || open.cardFingerprint().equals(card))) {
            return open;
        }
        return startPaymentAttempt(cart, card);
    }

    /** A new attempt with a new key, saved before the authorizer hears of the key. */
    private PaymentAttempt startPaymentAttempt(Cart cart, String card) {
        PaymentAttempt attempt = new PaymentAttempt(UUID.randomUUID().toString(), card);
        openPaymentAttempts.put(cart.getCartId(), attempt);
        saveSnapshot(cart);
        return attempt;
    }

    /** After a final answer: the next checkout is a new payment, after a restart too. */
    private void closePaymentAttempt(Cart cart) {
        openPaymentAttempts.remove(cart.getCartId());
        saveSnapshot(cart);
    }

    /** Identifies the card without keeping its number. */
    private static String fingerprint(String creditCardNumber) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(creditCardNumber.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is not available", ex);
        }
    }

    /** {@code cardFingerprint} is null for an attempt restored from a snapshot, which does not keep the card. */
    private record PaymentAttempt(String idempotencyKey, String cardFingerprint) {
    }

    /** The cart's whole state: its contents, its order ID once checked out, its open payment's key until then. */
    private void saveSnapshot(Cart cart) {
        int cartId = cart.getCartId();
        if (isMemoryOnly(cartId)) {
            return;
        }
        Integer orderId = completedCheckouts.get(cartId);
        PaymentAttempt open = orderId == null ? openPaymentAttempts.get(cartId) : null;
        snapshotStore.save(CartSnapshot.of(cart, orderId, open == null ? null : open.idempotencyKey()));
    }

    private static boolean isMemoryOnly(int id) {
        return id >= IdSequence.FIRST_MEMORY_ONLY_ID;
    }

    /**
     * Random, so a restarted service does not hand out again the memory-only IDs that clients
     * of the last run may still hold.
     */
    private static int memoryOnlyId() {
        return ThreadLocalRandom.current().nextInt(IdSequence.FIRST_MEMORY_ONLY_ID, Integer.MAX_VALUE);
    }

    private Object lockFor(int cartId) {
        return cartLocks.computeIfAbsent(cartId, ignored -> new Object());
    }

    private Cart requireCart(Integer cartId) {
        Cart cart = cartId == null ? null : findCart(cartId);
        if (cart == null) {
            throw new ServiceException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Cart not found");
        }
        return cart;
    }

    /**
     * The in-memory cart, or else its KV snapshot. Two requests that both miss memory may both
     * load the snapshot. Under the cart's lock, the first makes its snapshot the cart, checkout
     * state included, and the other gets that same Cart: neither request's changes land on a copy
     * that is then lost, and a checkout that ran in between is not undone by the older snapshot.
     */
    private Cart findCart(int cartId) {
        Cart local = cartStore.get(cartId);
        if (local != null || isMemoryOnly(cartId)) {
            return local;
        }
        Optional<CartSnapshot> loaded = snapshotStore.load(cartId);
        if (loaded.isEmpty()) {
            return null;
        }
        synchronized (lockFor(cartId)) {
            Cart winner = cartStore.get(cartId);
            if (winner != null) {
                return winner;
            }
            CartSnapshot snapshot = loaded.get();
            // Before the cart is visible in memory, so no request finds it there without its
            // checkout state: checked out again, or paid for under a new key.
            if (snapshot.orderId() != null) {
                completedCheckouts.put(cartId, snapshot.orderId());
            } else if (snapshot.paymentIdempotencyKey() != null) {
                openPaymentAttempts.put(cartId, new PaymentAttempt(snapshot.paymentIdempotencyKey(), null));
            }
            Cart cart = snapshot.toCart();
            cartStore.put(cartId, cart);
            return cart;
        }
    }
}
