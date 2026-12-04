package com.cs6650.creditcard.service;

import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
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
 * <p>Bounded: a key is kept for {@code app.credit-card.idempotency.ttl}, or until
 * {@code app.credit-card.idempotency.max-entries} newer keys push it out. With
 * {@code app.credit-card.idempotency.journal} set, every decision is also written to that file
 * before it is answered, and the file is loaded at startup, so decisions outlive a restart. A
 * decision that cannot be written is not answered: the request fails and the decision is
 * forgotten, and as no client saw it, the retry may decide afresh. Without a journal, keys are
 * kept in memory only and a restart forgets them.
 */
@Component
public class IdempotencyStore implements DisposableBean {

    /** The outcome for one request: the decision, and whether an earlier request made it. */
    public record Decision(boolean approved, boolean replayed) {
    }

    /** The key was first used for a request with other content. */
    public static final class KeyReusedException extends RuntimeException {
        KeyReusedException() {
            super("Idempotency-Key was first used with another card number");
        }
    }

    private final long ttlMillis;
    private final int maxEntries;
    private final LongSupplier clockMillis;
    /** Null when decisions are kept in memory only. */
    private final IdempotencyJournal journal;

    // Oldest first: entries are only ever added at the end. Guarded by this.
    private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>();

    @Autowired
    public IdempotencyStore(
            @Value("${app.credit-card.idempotency.ttl:PT24H}") Duration ttl,
            @Value("${app.credit-card.idempotency.max-entries:20000}") int maxEntries,
            @Value("${app.credit-card.idempotency.journal:}") String journalPath) {
        this(ttl, maxEntries, System::currentTimeMillis, openJournal(journalPath, ttl, maxEntries));
    }

    IdempotencyStore(Duration ttl, int maxEntries, LongSupplier clockMillis, IdempotencyJournal journal) {
        this.ttlMillis = Math.max(0L, ttl.toMillis());
        this.maxEntries = Math.max(1, maxEntries);
        this.clockMillis = clockMillis;
        this.journal = journal;
        if (journal != null) {
            for (IdempotencyJournal.Record record : journal.records()) {
                entries.put(record.key(), new Entry(record.fingerprint(), record.decidedAtMillis(), decided(record.approved())));
            }
            dropExpired(clockMillis.getAsLong());
            dropOldestBeyondLimit();
        }
    }

    private static IdempotencyJournal openJournal(String path, Duration ttl, int maxEntries) {
        if (path == null || path.isBlank()) {
            return null;
        }
        try {
            return IdempotencyJournal.open(Path.of(path), ttl, maxEntries, System::currentTimeMillis);
        } catch (IOException ex) {
            throw new UncheckedIOException("Cannot open the idempotency journal " + path, ex);
        }
    }

    /**
     * The decision for the request with this key: {@code decide}'s answer the first time,
     * the same answer afterwards.
     *
     * @param fingerprint identifies the request's content; a key reused with another
     *                    fingerprint is rejected
     * @throws KeyReusedException if the key was first used with another fingerprint
     * @throws UncheckedIOException if the decision could not be written to the journal; it is
     *                              then forgotten
     */
    public Decision decide(String key, String fingerprint, BooleanSupplier decide) {
        FutureTask<Boolean> ours = new FutureTask<>(() -> {
            boolean approved = decide.getAsBoolean();
            write(key, fingerprint, approved);
            return approved;
        });
        Entry entry;
        synchronized (this) {
            long now = clockMillis.getAsLong();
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

    @Override
    public void destroy() throws IOException {
        if (journal != null) {
            journal.close();
        }
    }

    synchronized int size() {
        return entries.size();
    }

    /** Before the decision is answered, so no client sees a decision a restart would forget. */
    private void write(String key, String fingerprint, boolean approved) {
        if (journal == null) {
            return;
        }
        try {
            journal.append(new IdempotencyJournal.Record(key, fingerprint, approved, clockMillis.getAsLong()));
        } catch (IOException ex) {
            throw new UncheckedIOException("Could not write the decision to the idempotency journal", ex);
        }
    }

    private synchronized void forget(String key, Entry entry) {
        entries.remove(key, entry);
    }

    private void dropExpired(long now) {
        Iterator<Entry> oldestFirst = entries.values().iterator();
        while (oldestFirst.hasNext() && now - oldestFirst.next().createdAt() >= ttlMillis) {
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

    private static FutureTask<Boolean> decided(boolean approved) {
        FutureTask<Boolean> decision = new FutureTask<>(() -> approved);
        decision.run();
        return decision;
    }

    private record Entry(String fingerprint, long createdAt, FutureTask<Boolean> decision) {
    }
}
