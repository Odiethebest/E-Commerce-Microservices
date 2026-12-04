package com.example.shoppingcart.external;

import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicInteger;

/** Where cart and order IDs come from (docs/runbooks/failure-modes.md, "Cart and Order IDs"). */
public interface IdSequence {

    /**
     * IDs from here up are never handed out by a sequence: they are left for carts and orders
     * that only live in memory, so such an ID can never be the key of a cart saved in KV.
     */
    int FIRST_MEMORY_ONLY_ID = 1 << 30;

    /**
     * The next ID, or empty when none can be handed out right now that is sure not to be one an
     * earlier run of the service already used (cart snapshots are kept in KV, and KV is
     * unreachable).
     */
    OptionalInt next();

    /** 1, 2, 3, ... starting over with the service: for when nothing outlives it. */
    static IdSequence counting() {
        AtomicInteger last = new AtomicInteger();
        return () -> OptionalInt.of(last.incrementAndGet());
    }
}
