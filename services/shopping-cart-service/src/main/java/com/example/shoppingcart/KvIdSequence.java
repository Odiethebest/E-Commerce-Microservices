package com.example.shoppingcart;

import com.example.shoppingcart.external.IdSequence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.OptionalInt;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * IDs that stay unique across restarts, for when cart snapshots are kept in KV
 * (docs/runbooks/failure-modes.md, "Cart and Order IDs").
 *
 * <p>KV holds a high-water mark, the highest ID any run has reserved. IDs are handed out from
 * blocks reserved by raising that mark first, so a restarted service starts above every ID an
 * earlier run could have handed out.
 *
 * <p>When KV has no mark yet but holds carts saved by an earlier release, which numbered carts
 * 1, 2, 3, ... from every start, the first block starts above the highest of them.
 *
 * <p>kv-node has no compare-and-set, so two instances reserving at the same moment could both
 * get the same block. This assumes a single shopping-cart-service instance, which is how it
 * is deployed.
 */
public final class KvIdSequence implements IdSequence {

    static final String HIGH_WATER_KEY_PREFIX = "id-high-water:";
    static final int MAX_ID = IdSequence.FIRST_MEMORY_ONLY_ID - 1;

    private static final Logger log = LoggerFactory.getLogger(KvIdSequence.class);

    private final String name;
    private final KvClient kv;
    private final int blockSize;
    private final long retryDelayNanos;
    private final String legacyKeyPrefix;
    private final LongSupplier nanoTime;

    // Guarded by this.
    private int nextId = 1;
    private int lastReservedId = 0;
    private boolean reservationFailed;
    private long noReservationBefore;

    /**
     * @param name            what the IDs are for, e.g. {@code cart}; names the KV key
     * @param blockSize       IDs reserved per KV write
     * @param retryDelayMs    after a failed reservation, how long {@link #next()} answers empty
     *                        at once instead of calling KV again
     * @param legacyKeyPrefix KV key prefix (followed by the ID) of records an earlier release
     *                        saved without a high-water mark, or null if there are none
     */
    public KvIdSequence(String name, KvClient kv, int blockSize, long retryDelayMs, String legacyKeyPrefix) {
        this(name, kv, blockSize, retryDelayMs, legacyKeyPrefix, System::nanoTime);
    }

    KvIdSequence(String name, KvClient kv, int blockSize, long retryDelayMs, String legacyKeyPrefix,
                 LongSupplier nanoTime) {
        this.name = name;
        this.kv = kv;
        this.blockSize = Math.max(1, blockSize);
        this.retryDelayNanos = TimeUnit.MILLISECONDS.toNanos(Math.max(0L, retryDelayMs));
        this.legacyKeyPrefix = legacyKeyPrefix;
        this.nanoTime = nanoTime;
    }

    @Override
    public synchronized OptionalInt next() {
        if (nextId > lastReservedId && !reserveBlock()) {
            return OptionalInt.empty();
        }
        return OptionalInt.of(nextId++);
    }

    private boolean reserveBlock() {
        if (reservationFailed && nanoTime.getAsLong() - noReservationBefore < 0) {
            return false;
        }
        try {
            // lastReservedId too: if KV lost its data, this run still does not go backwards.
            long first = (long) Math.max(highWaterMark(), lastReservedId) + 1;
            if (first > MAX_ID) {
                throw new IllegalStateException("all " + name + " IDs up to " + MAX_ID + " are used");
            }
            int last = (int) Math.min(first + blockSize - 1, MAX_ID);
            kv.put(highWaterKey(), Integer.toString(last));
            nextId = (int) first;
            lastReservedId = last;
            reservationFailed = false;
            return true;
        } catch (RuntimeException ex) {
            reservationFailed = true;
            noReservationBefore = nanoTime.getAsLong() + retryDelayNanos;
            log.warn("Could not reserve {} IDs in KV ({}); trying again in {} ms",
                    name, ex.getMessage(), TimeUnit.NANOSECONDS.toMillis(retryDelayNanos));
            return false;
        }
    }

    private int highWaterMark() {
        return kv.get(highWaterKey())
                .map(Integer::parseInt)
                .orElseGet(this::highestLegacyId);
    }

    /**
     * The highest ID under {@link #legacyKeyPrefix}, assuming they run 1, 2, 3, ... without
     * gaps: found in about 2·log2(n) reads.
     */
    private int highestLegacyId() {
        if (legacyKeyPrefix == null || !legacyIdExists(1)) {
            return 0;
        }
        long present = 1;
        long absent = 2;
        while (absent <= MAX_ID && legacyIdExists((int) absent)) {
            present = absent;
            absent *= 2;
        }
        absent = Math.min(absent, (long) MAX_ID + 1);
        while (absent - present > 1) {
            long middle = (present + absent) / 2;
            if (legacyIdExists((int) middle)) {
                present = middle;
            } else {
                absent = middle;
            }
        }
        log.info("KV has no {} high-water mark yet; continuing above {} found under '{}'",
                name, present, legacyKeyPrefix);
        return (int) present;
    }

    private boolean legacyIdExists(int id) {
        return kv.get(legacyKeyPrefix + id).isPresent();
    }

    private String highWaterKey() {
        return HIGH_WATER_KEY_PREFIX + name;
    }
}
