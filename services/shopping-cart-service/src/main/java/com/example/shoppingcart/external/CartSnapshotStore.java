package com.example.shoppingcart.external;

import com.example.shoppingcart.Cart;

import java.util.Optional;

public interface CartSnapshotStore {

    void save(Cart cart);

    Optional<Cart> load(int cartId);
}
