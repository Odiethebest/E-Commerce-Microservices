package com.example.shoppingcart.service;

import com.example.shoppingcart.Cart;
import com.example.shoppingcart.api.ServiceException;
import com.example.shoppingcart.external.CartSnapshotStore;
import com.example.shoppingcart.external.OrderPublisher;
import com.example.shoppingcart.external.PaymentAuthorizer;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@Service
public class ShoppingCartService {

    private final Map<Integer, Cart> cartStore = new ConcurrentHashMap<>();
    private final PaymentAuthorizer paymentAuthorizer;
    private final OrderPublisher orderPublisher;
    private final CartSnapshotStore snapshotStore;
    private final ObjectMapper objectMapper;
    private final AtomicInteger cartIdGenerator = new AtomicInteger(0);
    private final AtomicInteger orderIdGenerator = new AtomicInteger(0);
    private final Map<Integer, Integer> completedCheckouts = new ConcurrentHashMap<>();
    private final Map<Integer, Object> checkoutLocks = new ConcurrentHashMap<>();

    public ShoppingCartService(PaymentAuthorizer paymentAuthorizer,
                               OrderPublisher orderPublisher,
                               CartSnapshotStore snapshotStore,
                               ObjectMapper objectMapper) {
        this.paymentAuthorizer = paymentAuthorizer;
        this.orderPublisher = orderPublisher;
        this.snapshotStore = snapshotStore;
        this.objectMapper = objectMapper;
    }

    public int createCart(Integer customerId) {
        if (customerId == null || customerId < 1) {
            throw new ServiceException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "customer_id must be >= 1");
        }
        int cartId = cartIdGenerator.incrementAndGet();
        Cart cart = new Cart(cartId, customerId);
        cartStore.put(cartId, cart);
        snapshotStore.save(cart);
        return cartId;
    }

    public void addItem(Integer cartId, Integer productId, Integer quantity) {
        Cart cart = findCart(cartId);
        if (cart == null) {
            throw new ServiceException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Cart not found");
        }
        if (completedCheckouts.containsKey(cartId)) {
            throw new ServiceException(HttpStatus.CONFLICT, "INVALID_STATE", "Cart already checked out");
        }
        if (productId == null || productId < 1 || quantity == null || quantity < 1) {
            throw new ServiceException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "product_id and quantity must be >= 1");
        }
        cart.addItem(productId, quantity);
        snapshotStore.save(cart);
    }

    public Cart getCart(Integer cartId) {
        Cart cart = findCart(cartId);
        if (cart == null) {
            throw new ServiceException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Cart not found");
        }
        return cart;
    }

    public int checkout(Integer cartId, String creditCardNumber) {
        Cart cart = findCart(cartId);
        if (cart == null) {
            throw new ServiceException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Cart not found");
        }
        if (creditCardNumber == null || creditCardNumber.isBlank()) {
            throw new ServiceException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "credit_card_number is required");
        }
        if (cart.getItems().isEmpty()) {
            throw new ServiceException(HttpStatus.BAD_REQUEST, "INVALID_STATE", "Cart is empty");
        }

        Integer existingOrderId = completedCheckouts.get(cartId);
        if (existingOrderId != null) {
            return existingOrderId;
        }

        Object checkoutLock = checkoutLocks.computeIfAbsent(cartId, ignored -> new Object());
        synchronized (checkoutLock) {
            try {
                existingOrderId = completedCheckouts.get(cartId);
                if (existingOrderId != null) {
                    return existingOrderId;
                }

                PaymentAuthorizer.Result result = paymentAuthorizer.authorize(creditCardNumber);
                if (result == PaymentAuthorizer.Result.INVALID_FORMAT) {
                    throw new ServiceException(HttpStatus.BAD_REQUEST, "INVALID_FORMAT", "Invalid credit card format");
                }
                if (result == PaymentAuthorizer.Result.DECLINED) {
                    throw new ServiceException(HttpStatus.PAYMENT_REQUIRED, "DECLINED", "Payment declined");
                }

                int orderId = orderIdGenerator.incrementAndGet();
                Map<String, Object> order = new HashMap<>();
                order.put("order_id", String.valueOf(orderId));

                List<Map<String, Object>> items = new ArrayList<>();
                for (Map.Entry<Integer, Integer> entry : cart.getItems().entrySet()) {
                    Map<String, Object> item = new HashMap<>();
                    item.put("product_id", entry.getKey());
                    item.put("quantity", entry.getValue());
                    items.add(item);
                }
                order.put("items", items);

                orderPublisher.publish(objectMapper.writeValueAsString(order));
                completedCheckouts.put(cartId, orderId);
                return orderId;
            } catch (ServiceException ex) {
                throw ex;
            } catch (Exception ex) {
                throw new ServiceException(HttpStatus.INTERNAL_SERVER_ERROR, "ORDER_PROCESSING_FAILED", "Failed to process order");
            } finally {
                checkoutLocks.remove(cartId, checkoutLock);
            }
        }
    }

    private Cart findCart(Integer cartId) {
        Cart local = cartStore.get(cartId);
        if (local != null) {
            return local;
        }
        Optional<Cart> fromSnapshot = snapshotStore.load(cartId);
        fromSnapshot.ifPresent(cart -> cartStore.put(cartId, cart));
        return fromSnapshot.orElse(null);
    }
}
