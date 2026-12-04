package com.cs6650.creditcard.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdempotencyStoreTest {

    private final AtomicLong clock = new AtomicLong();
    private final AtomicInteger decisions = new AtomicInteger();

    private IdempotencyStore store(Duration ttl, int maxEntries) {
        return new IdempotencyStore(ttl, maxEntries, clock::get, null);
    }

    /** Approves the first payment it sees, declines every later one. */
    private boolean decide() {
        return decisions.incrementAndGet() == 1;
    }

    @Test
    void aRepeatedKeyGetsTheFirstDecisionWithoutDecidingAgain() {
        IdempotencyStore store = store(Duration.ofHours(1), 10);

        assertThat(store.decide("k", "card", this::decide)).isEqualTo(new IdempotencyStore.Decision(true, false));
        assertThat(store.decide("k", "card", this::decide)).isEqualTo(new IdempotencyStore.Decision(true, true));
        assertThat(decisions).hasValue(1);
    }

    @Test
    void differentKeysAreDecidedSeparately() {
        IdempotencyStore store = store(Duration.ofHours(1), 10);

        assertThat(store.decide("a", "card", this::decide).approved()).isTrue();
        assertThat(store.decide("b", "card", this::decide).approved()).isFalse();
    }

    @Test
    void aKeyReusedWithAnotherCardIsRejected() {
        IdempotencyStore store = store(Duration.ofHours(1), 10);
        store.decide("k", "card-1", this::decide);

        assertThatThrownBy(() -> store.decide("k", "card-2", this::decide))
                .isInstanceOf(IdempotencyStore.KeyReusedException.class);
        assertThat(decisions).hasValue(1);
    }

    @Test
    void aKeyIsForgottenAfterItsTimeToLive() {
        IdempotencyStore store = store(Duration.ofMinutes(10), 10);
        store.decide("k", "card", this::decide);

        clock.addAndGet(Duration.ofMinutes(10).toMillis() - 1);
        assertThat(store.decide("k", "card", this::decide).replayed()).isTrue();

        clock.addAndGet(1);
        assertThat(store.decide("k", "card", this::decide)).isEqualTo(new IdempotencyStore.Decision(false, false));
    }

    @Test
    void keepsAtMostMaxEntriesDroppingTheOldest() {
        IdempotencyStore store = store(Duration.ofHours(1), 2);
        store.decide("a", "card", this::decide);
        store.decide("b", "card", this::decide);
        store.decide("c", "card", this::decide);

        assertThat(store.size()).isEqualTo(2);
        assertThat(store.decide("c", "card", this::decide).replayed()).isTrue();
        assertThat(store.decide("a", "card", this::decide).replayed()).isFalse();
    }

    @Test
    void aFailedDecisionIsNotKeptSoARetryDecidesAgain() {
        IdempotencyStore store = store(Duration.ofHours(1), 10);

        assertThatThrownBy(() -> store.decide("k", "card", () -> {
            throw new IllegalStateException("issuer unreachable");
        })).hasMessage("issuer unreachable");

        assertThat(store.decide("k", "card", this::decide)).isEqualTo(new IdempotencyStore.Decision(true, false));
    }

    @Test
    void requestsWithTheSameKeyArrivingTogetherAreDecidedOnce() throws Exception {
        IdempotencyStore store = store(Duration.ofHours(1), 10);
        CountDownLatch firstIsDeciding = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            Future<IdempotencyStore.Decision> first = pool.submit(() -> store.decide("k", "card", () -> {
                firstIsDeciding.countDown();
                await(release);
                return decide();
            }));
            assertThat(firstIsDeciding.await(5, TimeUnit.SECONDS)).isTrue();

            List<Future<IdempotencyStore.Decision>> others = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                others.add(pool.submit(() -> store.decide("k", "card", this::decide)));
            }
            release.countDown();

            assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo(new IdempotencyStore.Decision(true, false));
            for (Future<IdempotencyStore.Decision> other : others) {
                assertThat(other.get(5, TimeUnit.SECONDS)).isEqualTo(new IdempotencyStore.Decision(true, true));
            }
            assertThat(decisions).hasValue(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void aDecisionOutlivesARestart(@TempDir Path dir) throws IOException {
        IdempotencyStore before = journaled(dir);
        assertThat(before.decide("k", "card", this::decide)).isEqualTo(new IdempotencyStore.Decision(true, false));
        before.destroy();

        IdempotencyStore after = journaled(dir);

        assertThat(after.decide("k", "card", this::decide)).isEqualTo(new IdempotencyStore.Decision(true, true));
        assertThat(decisions).hasValue(1);
    }

    @Test
    void aDecisionOutlivesACrash(@TempDir Path dir) throws IOException {
        journaled(dir).decide("k", "card", this::decide);

        assertThat(journaled(dir).decide("k", "card", this::decide).replayed()).isTrue();
        assertThat(decisions).hasValue(1);
    }

    @Test
    void aKeyReusedWithAnotherCardAfterARestartIsRejected(@TempDir Path dir) throws IOException {
        journaled(dir).decide("k", "card-1", this::decide);

        IdempotencyStore after = journaled(dir);

        assertThatThrownBy(() -> after.decide("k", "card-2", this::decide))
                .isInstanceOf(IdempotencyStore.KeyReusedException.class);
        assertThat(decisions).hasValue(1);
    }

    @Test
    void aRestartDoesNotBringBackAKeyPastItsTimeToLive(@TempDir Path dir) throws IOException {
        journaled(dir).decide("k", "card", this::decide);
        clock.addAndGet(Duration.ofHours(1).toMillis());

        IdempotencyStore after = journaled(dir);

        assertThat(after.size()).isZero();
        assertThat(after.decide("k", "card", this::decide)).isEqualTo(new IdempotencyStore.Decision(false, false));
    }

    @Test
    void aDecisionThatCannotBeWrittenIsNotAnsweredAndIsForgotten(@TempDir Path dir) throws IOException {
        IdempotencyJournal journal = journal(dir);
        IdempotencyStore store = new IdempotencyStore(Duration.ofHours(1), 10, clock::get, journal);
        journal.close(); // From here on every write fails, as on a full or broken disk.

        assertThatThrownBy(() -> store.decide("k", "card", this::decide)).isInstanceOf(UncheckedIOException.class);

        assertThat(store.size()).isZero();
        assertThat(journaled(dir).size()).isZero();
    }

    private IdempotencyStore journaled(Path dir) throws IOException {
        return new IdempotencyStore(Duration.ofHours(1), 10, clock::get, journal(dir));
    }

    private IdempotencyJournal journal(Path dir) throws IOException {
        return IdempotencyJournal.open(dir.resolve("idempotency.journal"), Duration.ofHours(1), 10, clock::get);
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}
