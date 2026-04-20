package com.example.shoppingcart;

import java.util.HashMap;
import java.util.Map;

public class Cart {

    private Integer cartId;
    private Integer customerId;
    private Map<Integer, Integer> items;

    public Cart() {
        this.items = new HashMap<>();
    }

    public Cart(Integer cartId, Integer customerId) {
        this.cartId = cartId;
        this.customerId = customerId;
        this.items = new HashMap<>();
    }

    public Integer getCartId() {
        return cartId;
    }

    public void setCartId(Integer cartId) {
        this.cartId = cartId;
    }

    public Integer getCustomerId() {
        return customerId;
    }

    public void setCustomerId(Integer customerId) {
        this.customerId = customerId;
    }

    public Map<Integer, Integer> getItems() {
        return items;
    }

    public void setItems(Map<Integer, Integer> items) {
        this.items = items;
    }

    public void addItem(Integer productId, int quantity) {
        items.put(productId, items.getOrDefault(productId, 0) + quantity);
    }
}
