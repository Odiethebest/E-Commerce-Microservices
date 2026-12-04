package com.example.shoppingcart;

import com.example.shoppingcart.external.CartSnapshot;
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

    /** Cart snapshots live under this prefix followed by the cart ID. */
    public static final String KEY_PREFIX = "cart:";

    private static final Logger log = LoggerFactory.getLogger(KvCartSnapshotStore.class);

    private final KvClient kv;
    private final ObjectMapper objectMapper;

    public KvCartSnapshotStore(KvClient kv, ObjectMapper objectMapper) {
        this.kv = kv;
        this.objectMapper = objectMapper;
    }

    @Override
    public void save(CartSnapshot snapshot) {
        if (!kv.isEnabled()) {
            return;
        }
        try {
            kv.put(KEY_PREFIX + snapshot.cartId(), objectMapper.writeValueAsString(snapshot));
        } catch (Exception ex) {
            logFailure("save", snapshot.cartId(), ex);
        }
    }

    @Override
    public Optional<CartSnapshot> load(int cartId) {
        if (!kv.isEnabled()) {
            return Optional.empty();
        }
        try {
            Optional<String> json = kv.get(KEY_PREFIX + cartId);
            if (json.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(objectMapper.readValue(json.get(), CartSnapshot.class));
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
