package com.example.shoppingcart;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class Cart {

    private Integer cartId;
    private Integer customerId;
    private Map<Integer, Integer> items;

    public Cart() {
        this.items = new ConcurrentHashMap<>();
    }

    public Cart(Integer cartId, Integer customerId) {
        this.cartId = cartId;
        this.customerId = customerId;
        this.items = new ConcurrentHashMap<>();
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
        this.items = new ConcurrentHashMap<>(items != null ? items : new HashMap<>());
    }

    public void addItem(Integer productId, int quantity) {
        items.merge(productId, quantity, Integer::sum);
    }
}
