package com.example.shoppingcart.external;

import com.example.shoppingcart.Cart;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Map;

/**
 * What the KV store keeps for one cart: its contents and, once it is checked out, its order ID.
 *
 * <p>The field names are those of the {@link Cart} JSON saved before checkout state was kept, so
 * those snapshots still load, as open carts. An open cart's snapshot has no {@code orderId}
 * field at all, so an earlier release can still read it.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CartSnapshot(int cartId, int customerId, Map<Integer, Integer> items, Integer orderId) {

    public CartSnapshot {
        items = items == null ? Map.of() : Map.copyOf(items);
    }

    public static CartSnapshot of(Cart cart, Integer orderId) {
        return new CartSnapshot(cart.getCartId(), cart.getCustomerId(), cart.getItems(), orderId);
    }

    /** A new, independent cart with this snapshot's contents. */
    public Cart toCart() {
        Cart cart = new Cart(cartId, customerId);
        cart.setItems(items);
        return cart;
    }
}
