package com.example.shoppingcart;

import com.example.shoppingcart.external.IdSequence;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.OptionalInt;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KvIdSequenceTest {

    private static final String MARK = "id-high-water:cart";

    private final InMemoryKvClient kv = new InMemoryKvClient();
    private final AtomicLong clock = new AtomicLong();

    private KvIdSequence sequence(int blockSize) {
        return new KvIdSequence("cart", kv, blockSize, 5_000, "cart:", clock::get);
    }

    @Test
    void aRestartedSequenceStartsAboveEveryIdTheLastRunCouldHaveHandedOut() {
        KvIdSequence before = sequence(10);
        assertEquals(List.of(1, 2, 3), take(before, 3));

        KvIdSequence after = sequence(10);

        assertEquals(11, after.next().getAsInt());
    }

    @Test
    void continuesAboveTheHighWaterMarkInKv() {
        kv.data.put(MARK, "250");

        assertEquals(251, sequence(100).next().getAsInt());
        assertEquals("350", kv.data.get(MARK));
    }

    @Test
    void reservesAWholeBlockWithOneKvWrite() {
        KvIdSequence ids = sequence(3);

        assertEquals(List.of(1, 2, 3), take(ids, 3));
        assertEquals(1, kv.writes.size());

        assertEquals(4, ids.next().getAsInt());
        assertEquals(2, kv.writes.size());
        assertEquals("6", kv.data.get(MARK));
    }

    @Test
    void startsAboveCartsThatAReleaseWithoutAHighWaterMarkSavedInKv() {
        for (int id = 1; id <= 37; id++) {
            kv.data.put("cart:" + id, "{}");
        }

        assertEquals(38, sequence(100).next().getAsInt());
        assertTrue(kv.reads.size() <= 2 + 2 * 6, "probed " + kv.reads.size() + " keys to find 37 carts");
    }

    @Test
    void startsAtOneOnAnEmptyKv() {
        assertEquals(1, sequence(100).next().getAsInt());
    }

    @Test
    void givesNoIdWhileKvIsUnreachableAndOnlyTriesAgainAfterTheDelay() {
        KvIdSequence ids = sequence(100);
        kv.unreachable = true;

        assertEquals(OptionalInt.empty(), ids.next());

        kv.unreachable = false;
        assertEquals(OptionalInt.empty(), ids.next(), "called KV again before the retry delay was up");
        assertTrue(kv.reads.isEmpty());

        clock.addAndGet(TimeUnit.MILLISECONDS.toNanos(5_000));
        assertEquals(1, ids.next().getAsInt());
    }

    @Test
    void neverGoesBackwardsWhenKvLosesItsHighWaterMark() {
        KvIdSequence ids = sequence(2);
        assertEquals(List.of(1, 2), take(ids, 2));

        kv.data.clear();

        assertEquals(3, ids.next().getAsInt());
    }

    @Test
    void neverHandsOutAnIdFromTheMemoryOnlyRange() {
        kv.data.put(MARK, Integer.toString(IdSequence.FIRST_MEMORY_ONLY_ID - 2));
        KvIdSequence ids = sequence(100);

        assertEquals(IdSequence.FIRST_MEMORY_ONLY_ID - 1, ids.next().getAsInt());
        assertEquals(OptionalInt.empty(), ids.next());
    }

    @Test
    void anUnreadableHighWaterMarkGivesNoIdRatherThanAGuess() {
        kv.data.put(MARK, "not-a-number");

        assertEquals(OptionalInt.empty(), sequence(100).next());
    }

    private static List<Integer> take(KvIdSequence ids, int count) {
        return java.util.stream.IntStream.range(0, count).map(i -> ids.next().getAsInt()).boxed().toList();
    }
}
