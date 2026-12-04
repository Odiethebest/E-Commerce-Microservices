package com.example.shoppingcart;

import com.example.shoppingcart.external.IdSequence;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Cart and order IDs. With KV enabled they are reserved in KV so they outlive a restart, as
 * the carts do; without KV, carts start over with the service, and so do their IDs.
 */
@Configuration
public class IdSequenceConfig {

    private final KvClient kv;
    private final int blockSize;
    private final long retryDelayMs;

    public IdSequenceConfig(
            KvClient kv,
            @Value("${app.kv.id-block-size:100}") int blockSize,
            @Value("${app.kv.id-reservation-retry-delay-ms:5000}") long retryDelayMs) {
        this.kv = kv;
        this.blockSize = blockSize;
        this.retryDelayMs = retryDelayMs;
    }

    @Bean
    public IdSequence cartIds() {
        return sequence("cart", KvCartSnapshotStore.KEY_PREFIX);
    }

    @Bean
    public IdSequence orderIds() {
        return sequence("order", null);
    }

    private IdSequence sequence(String name, String legacyKeyPrefix) {
        if (!kv.isEnabled()) {
            return IdSequence.counting();
        }
        return new KvIdSequence(name, kv, blockSize, retryDelayMs, legacyKeyPrefix);
    }
}
