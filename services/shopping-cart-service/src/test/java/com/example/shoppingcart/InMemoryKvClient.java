package com.example.shoppingcart;

import org.springframework.web.client.ResourceAccessException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** kv-node in memory, for tests. Two services sharing one instance model a restart. */
public final class InMemoryKvClient implements KvClient {

    public final Map<String, String> data = new ConcurrentHashMap<>();
    public final List<String> reads = new ArrayList<>();
    public final List<String> writes = new ArrayList<>();
    public volatile boolean unreachable;

    @Override
    public boolean isEnabled() {
        return true;
    }

    @Override
    public synchronized Optional<String> get(String key) {
        failIfUnreachable();
        reads.add(key);
        return Optional.ofNullable(data.get(key));
    }

    @Override
    public synchronized void put(String key, String value) {
        failIfUnreachable();
        writes.add(key);
        data.put(key, value);
    }

    private void failIfUnreachable() {
        if (unreachable) {
            throw new KvUnavailableException(2, new ResourceAccessException("Connection refused"));
        }
    }
}
