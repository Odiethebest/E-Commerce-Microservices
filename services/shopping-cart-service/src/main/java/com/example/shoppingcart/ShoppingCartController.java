package com.example.shoppingcart;

import com.example.shoppingcart.api.HealthResponse;
import com.example.shoppingcart.service.ShoppingCartService;
import io.swagger.client.model.AddItemsToCartRequest;
import io.swagger.client.model.CheckoutCart200Response;
import io.swagger.client.model.CheckoutCartRequest;
import io.swagger.client.model.CreateShoppingCart201Response;
import io.swagger.client.model.CreateShoppingCartRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;

@RestController
public class ShoppingCartController {

    private static final String SERVICE_NAME = "shopping-cart-service";
    private final ShoppingCartService shoppingCartService;

    public ShoppingCartController(ShoppingCartService shoppingCartService) {
        this.shoppingCartService = shoppingCartService;
    }

    @PostMapping("/shopping-cart")
    public ResponseEntity<CreateShoppingCart201Response> createCart(@RequestBody CreateShoppingCartRequest request) {
        int cartId = shoppingCartService.createCart(request.getCustomerId());
        CreateShoppingCart201Response response = new CreateShoppingCart201Response();
        response.setShoppingCartId(cartId);
        return ResponseEntity.status(201).body(response);
    }

    @PostMapping("/shopping-carts/{cartId}/addItem")
    public ResponseEntity<Void> addItem(
            @PathVariable Integer cartId,
            @RequestBody AddItemsToCartRequest request) {
        shoppingCartService.addItem(cartId, request.getProductId(), request.getQuantity());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/shopping-carts/{cartId}")
    public ResponseEntity<Cart> getCart(@PathVariable Integer cartId) {
        return ResponseEntity.ok(shoppingCartService.getCart(cartId));
    }

    @PostMapping("/shopping-carts/{cartId}/checkout")
    public ResponseEntity<CheckoutCart200Response> checkout(
            @PathVariable Integer cartId,
            @RequestBody CheckoutCartRequest request) {
        int orderId = shoppingCartService.checkout(cartId, request.getCreditCardNumber());
        CheckoutCart200Response response = new CheckoutCart200Response();
        response.setOrderId(orderId);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/health")
    public HealthResponse health() {
        return new HealthResponse("UP", SERVICE_NAME, OffsetDateTime.now());
    }
}
