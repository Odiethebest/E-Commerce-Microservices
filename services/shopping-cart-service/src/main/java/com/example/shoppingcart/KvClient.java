package com.example.shoppingcart;

import java.util.Optional;

/** The kv-node API: {@code GET /kv?key=} and {@code PUT /kv}. */
public interface KvClient {

    boolean isEnabled();

    /**
     * The value stored under {@code key}, or empty if there is none.
     *
     * @throws KvUnavailableException if KV could not be reached or answered with an error
     */
    Optional<String> get(String key);

    /** @throws KvUnavailableException if KV could not be reached or answered with an error */
    void put(String key, String value);
}
