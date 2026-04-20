package com.example.shoppingcart;

import io.swagger.client.ApiException;
import io.swagger.client.ApiResponse;
import io.swagger.client.model.AddItemsToCartRequest;
import io.swagger.client.model.CheckoutCart200Response;
import io.swagger.client.model.CheckoutCartRequest;
import io.swagger.client.model.CreateShoppingCart201Response;
import io.swagger.client.model.CreateShoppingCartRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.*;

@RestController
public class ShoppingCartController {

    private final Map<Integer, Cart> cartDB = new ConcurrentHashMap<>();
    private final RabbitMQProducer producer;
    private final CreditCardAuthorizerClient creditCardAuthorizerClient;
    private final KvCartSnapshotStore kvCartSnapshotStore;
    private final ObjectMapper objectMapper;
    private final AtomicInteger cartIdGenerator = new AtomicInteger(0);
    private final AtomicInteger orderIdGenerator = new AtomicInteger(0);

    public ShoppingCartController(
            RabbitMQProducer producer,
            CreditCardAuthorizerClient creditCardAuthorizerClient,
            KvCartSnapshotStore kvCartSnapshotStore,
            ObjectMapper objectMapper) {
        this.producer = producer;
        this.creditCardAuthorizerClient = creditCardAuthorizerClient;
        this.kvCartSnapshotStore = kvCartSnapshotStore;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/shopping-cart")
    public ResponseEntity<?> createCart(@RequestBody CreateShoppingCartRequest request) {
        if (request.getCustomerId() == null || request.getCustomerId() < 1) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(error("INVALID_REQUEST", "customer_id must be >= 1"));
        }

        int cartId = cartIdGenerator.incrementAndGet();
        Cart cart = new Cart(cartId, request.getCustomerId());
        cartDB.put(cartId, cart);
        kvCartSnapshotStore.save(cart);

        CreateShoppingCart201Response response = new CreateShoppingCart201Response();
        response.setShoppingCartId(cartId);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping("/shopping-carts/{cartId}/addItem")
    public ResponseEntity<?> addItem(
            @PathVariable Integer cartId,
            @RequestBody AddItemsToCartRequest request) {

        Cart cart = findCart(cartId);

        if (cart == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(error("NOT_FOUND", "Cart not found"));
        }
        if (request.getProductId() == null || request.getProductId() < 1
                || request.getQuantity() == null || request.getQuantity() < 1) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(error("INVALID_REQUEST", "product_id and quantity must be >= 1"));
        }

        cart.addItem(request.getProductId(), request.getQuantity());
        kvCartSnapshotStore.save(cart);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/shopping-carts/{cartId}")
    public ResponseEntity<?> getCart(@PathVariable Integer cartId) {
        Cart cart = findCart(cartId);

        if (cart == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(error("NOT_FOUND", "Cart not found"));
        }

        return ResponseEntity.ok(cart);
    }

    @PostMapping("/shopping-carts/{cartId}/checkout")
    public ResponseEntity<?> checkout(
            @PathVariable Integer cartId,
            @RequestBody CheckoutCartRequest request) {

        Cart cart = findCart(cartId);

        if (cart == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(error("NOT_FOUND", "Cart not found"));
        }
        if (request.getCreditCardNumber() == null || request.getCreditCardNumber().isBlank()) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(error("INVALID_REQUEST", "credit_card_number is required"));
        }
        if (cart.getItems().isEmpty()) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(error("INVALID_STATE", "Cart is empty"));
        }

        try {
            ApiResponse<Void> ccaResponse = creditCardAuthorizerClient.authorize(request.getCreditCardNumber());
            if (ccaResponse.getStatusCode() != HttpStatus.OK.value()) {
                return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                        .body(error("CCA_ERROR", "Unexpected CCA status: " + ccaResponse.getStatusCode()));
            }
        } catch (ApiException e) {
            if (e.getCode() == HttpStatus.BAD_REQUEST.value()) {
                return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                        .body(error("INVALID_FORMAT", "Invalid credit card format"));
            }
            if (e.getCode() == HttpStatus.PAYMENT_REQUIRED.value()) {
                return ResponseEntity.status(HttpStatus.PAYMENT_REQUIRED)
                        .body(error("DECLINED", "Payment declined"));
            }
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(error("CCA_ERROR", "Failed to authorize payment"));
        }

        try {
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

            String message = objectMapper.writeValueAsString(order);
            producer.sendOrder(message);
            CheckoutCart200Response response = new CheckoutCart200Response();
            response.setOrderId(orderId);
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(error("INTERNAL_ERROR", "Failed to process order"));
        }
    }

    private Cart findCart(Integer cartId) {
        Cart local = cartDB.get(cartId);
        if (local != null) {
            return local;
        }
        Optional<Cart> fromKv = kvCartSnapshotStore.load(cartId);
        fromKv.ifPresent(cart -> cartDB.put(cartId, cart));
        return fromKv.orElse(null);
    }

    private Map<String, String> error(String error, String message) {
        Map<String, String> body = new HashMap<>();
        body.put("error", error);
        body.put("message", message);
        return body;
    }
}
