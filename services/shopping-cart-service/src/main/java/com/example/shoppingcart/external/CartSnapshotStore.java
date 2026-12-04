package com.example.shoppingcart.external;

import java.util.Optional;

/**
 * Optional, best-effort cart persistence: neither method throws when the store is unreachable.
 * docs/runbooks/failure-modes.md has the contract.
 */
public interface CartSnapshotStore {

    void save(CartSnapshot snapshot);

    Optional<CartSnapshot> load(int cartId);
}
