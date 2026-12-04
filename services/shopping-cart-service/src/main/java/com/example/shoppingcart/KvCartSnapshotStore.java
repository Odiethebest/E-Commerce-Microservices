package com.example.shoppingcart;

import com.example.shoppingcart.external.CartSnapshotStore;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Cart snapshots in KV under {@code cart:<id>}. Best effort: a failure is logged and the cart
 * API goes on with in-memory state (docs/runbooks/failure-modes.md).
 */
@Component
public class KvCartSnapshotStore implements CartSnapshotStore {

    private static final String KEY_PREFIX = "cart:";

    private static final Logger log = LoggerFactory.getLogger(KvCartSnapshotStore.class);

    private final KvClient kv;
    private final ObjectMapper objectMapper;

    public KvCartSnapshotStore(KvClient kv, ObjectMapper objectMapper) {
        this.kv = kv;
        this.objectMapper = objectMapper;
    }

    @Override
    public void save(Cart cart) {
        if (!kv.isEnabled()) {
            return;
        }
        try {
            kv.put(KEY_PREFIX + cart.getCartId(), objectMapper.writeValueAsString(cart));
        } catch (Exception ex) {
            logFailure("save", cart.getCartId(), ex);
        }
    }

    @Override
    public Optional<Cart> load(int cartId) {
        if (!kv.isEnabled()) {
            return Optional.empty();
        }
        try {
            Optional<String> json = kv.get(KEY_PREFIX + cartId);
            if (json.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(objectMapper.readValue(json.get(), Cart.class));
        } catch (Exception ex) {
            logFailure("load", cartId, ex);
            return Optional.empty();
        }
    }

    private static void logFailure(String operation, int cartId, Exception ex) {
        int attempts = ex instanceof KvUnavailableException kvError ? kvError.attempts() : 1;
        log.warn("KV {} failed for cart {} after {} attempt(s): {}", operation, cartId, attempts, ex.getMessage());
    }
}
