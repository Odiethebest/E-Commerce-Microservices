package com.example.shoppingcart.external;

import com.example.shoppingcart.Cart;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Map;

/**
 * What the KV store keeps for one cart: its contents; once it is checked out, its order ID; and
 * while its payment has no final answer, that payment's idempotency key, so a checkout after a
 * restart does not charge again.
 *
 * <p>The field names are those of the {@link Cart} JSON saved before checkout state was kept, so
 * those snapshots still load, as open carts. A field with no value is left out, so the snapshot
 * of an open cart with no payment pending is that same JSON and earlier releases can still read
 * it. The release before this one ignores the payment key, as it ignores any field it does not
 * know; so does this one.
 *
 * <p>The card a key was used with is not kept: card numbers are few enough that a hash of one is
 * easy to reverse by guessing.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public record CartSnapshot(int cartId, int customerId, Map<Integer, Integer> items, Integer orderId,
                           String paymentIdempotencyKey) {

    public CartSnapshot {
        items = items == null ? Map.of() : Map.copyOf(items);
    }

    public static CartSnapshot of(Cart cart, Integer orderId, String paymentIdempotencyKey) {
        return new CartSnapshot(cart.getCartId(), cart.getCustomerId(), cart.getItems(), orderId, paymentIdempotencyKey);
    }

    /** A new, independent cart with this snapshot's contents. */
    public Cart toCart() {
        Cart cart = new Cart(cartId, customerId);
        cart.setItems(items);
        return cart;
    }
}
