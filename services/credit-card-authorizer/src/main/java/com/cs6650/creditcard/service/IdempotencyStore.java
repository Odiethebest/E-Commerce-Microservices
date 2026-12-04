package com.cs6650.creditcard.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/**
 * Authorization decisions by {@code Idempotency-Key}, so a retried payment gets its first
 * decision again instead of a second authorization (docs/runbooks/failure-modes.md).
 *
 * <p>Requests with the same key that arrive together are decided once: the others wait for
 * that decision. A decision that fails is not kept, so a retry decides again.
 *
 * <p>In memory and bounded: a key is kept for {@code app.credit-card.idempotency.ttl}, or until
 * {@code app.credit-card.idempotency.max-entries} newer keys push it out, or until a restart.
 */
@Component
public class IdempotencyStore {

    /** The outcome for one request: the decision, and whether an earlier request made it. */
    public record Decision(boolean approved, boolean replayed) {
    }

    /** The key was first used for a request with other content. */
    public static final class KeyReusedException extends RuntimeException {
        KeyReusedException() {
            super("Idempotency-Key was first used with another card number");
        }
    }

    private final long ttlNanos;
    private final int maxEntries;
    private final LongSupplier nanoTime;

    // Oldest first: entries are only ever added at the end. Guarded by this.
    private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>();

    @Autowired
    public IdempotencyStore(
            @Value("${app.credit-card.idempotency.ttl:PT24H}") Duration ttl,
            @Value("${app.credit-card.idempotency.max-entries:20000}") int maxEntries) {
        this(ttl, maxEntries, System::nanoTime);
    }

    IdempotencyStore(Duration ttl, int maxEntries, LongSupplier nanoTime) {
        this.ttlNanos = Math.max(0L, ttl.toNanos());
        this.maxEntries = Math.max(1, maxEntries);
        this.nanoTime = nanoTime;
    }

    /**
     * The decision for the request with this key: {@code decide}'s answer the first time,
     * the same answer afterwards.
     *
     * @param fingerprint identifies the request's content; a key reused with another
     *                    fingerprint is rejected
     * @throws KeyReusedException if the key was first used with another fingerprint
     */
    public Decision decide(String key, String fingerprint, BooleanSupplier decide) {
        FutureTask<Boolean> ours = new FutureTask<>(decide::getAsBoolean);
        Entry entry;
        synchronized (this) {
            long now = nanoTime.getAsLong();
            dropExpired(now);
            entry = entries.get(key);
            if (entry == null) {
                entry = new Entry(fingerprint, now, ours);
                entries.put(key, entry);
                dropOldestBeyondLimit();
            }
        }
        if (!entry.fingerprint().equals(fingerprint)) {
            throw new KeyReusedException();
        }
        boolean first = entry.decision() == ours;
        if (first) {
            ours.run();
        }
        try {
            return new Decision(entry.decision().get(), !first);
        } catch (ExecutionException ex) {
            forget(key, entry);
            throw ex.getCause() instanceof RuntimeException runtime
                    ? runtime
                    : new IllegalStateException("Authorization failed", ex.getCause());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the decision on this key", ex);
        }
    }

    synchronized int size() {
        return entries.size();
    }

    private synchronized void forget(String key, Entry entry) {
        entries.remove(key, entry);
    }

    private void dropExpired(long now) {
        Iterator<Entry> oldestFirst = entries.values().iterator();
        while (oldestFirst.hasNext() && now - oldestFirst.next().createdAt() >= ttlNanos) {
            oldestFirst.remove();
        }
    }

    private void dropOldestBeyondLimit() {
        Iterator<Map.Entry<String, Entry>> oldestFirst = entries.entrySet().iterator();
        while (entries.size() > maxEntries && oldestFirst.hasNext()) {
            oldestFirst.next();
            oldestFirst.remove();
        }
    }

    private record Entry(String fingerprint, long createdAt, FutureTask<Boolean> decision) {
    }
}
