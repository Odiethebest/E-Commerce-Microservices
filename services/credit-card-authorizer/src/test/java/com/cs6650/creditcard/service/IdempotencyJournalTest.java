package com.cs6650.creditcard.service;

import com.cs6650.creditcard.service.IdempotencyJournal.Record;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;

class IdempotencyJournalTest {

    private static final Duration TTL = Duration.ofHours(1);

    @TempDir
    Path dir;

    private final AtomicLong clock = new AtomicLong(1_000_000L);
    private final List<IdempotencyJournal> opened = new ArrayList<>();

    @AfterEach
    void closeAll() throws IOException {
        for (IdempotencyJournal journal : opened) {
            journal.close();
        }
    }

    private Path file() {
        return dir.resolve("idempotency.journal");
    }

    /** Opening again without closing models a restart after a crash. */
    private IdempotencyJournal open(int maxEntries) throws IOException {
        IdempotencyJournal journal = IdempotencyJournal.open(file(), TTL, maxEntries, clock::get);
        opened.add(journal);
        return journal;
    }

    private Record record(String key, boolean approved) {
        return new Record(key, "card-" + key, approved, clock.get());
    }

    private static List<String> keys(IdempotencyJournal journal) {
        return journal.records().stream().map(Record::key).toList();
    }

    @Test
    void decisionsWrittenBeforeACrashAreLoadedOnTheNextStart() throws IOException {
        IdempotencyJournal before = open(10);
        before.append(record("a", true));
        before.append(record("b", false));

        IdempotencyJournal after = open(10);

        assertThat(after.records()).containsExactly(
                new Record("a", "card-a", true, 1_000_000L),
                new Record("b", "card-b", false, 1_000_000L));
    }

    @Test
    void aRecordCutShortIsSkippedAndTheRecordsAfterItStillLoad() throws IOException {
        IdempotencyJournal before = open(10);
        before.append(record("a", true));
        // What a crash or a full disk in the middle of an append leaves behind.
        Files.writeString(file(), "\n{\"key\":\"torn\",\"fingerpr", StandardOpenOption.APPEND);
        before.append(record("c", true));

        assertThat(keys(open(10))).containsExactly("a", "c");
    }

    @Test
    void bytesThatAreNotUtf8DoNotStopTheRestFromLoading() throws IOException {
        open(10).append(record("a", true));
        Files.write(file(), new byte[] {'\n', '{', (byte) 0xC3}, StandardOpenOption.APPEND);
        Files.writeString(file(), "\n" + "{\"key\":\"b\",\"fingerprint\":\"card-b\",\"approved\":true,\"decidedAtMillis\":1000000}",
                StandardOpenOption.APPEND);

        assertThat(keys(open(10))).containsExactly("a", "b");
    }

    @Test
    void recordsPastTheirTimeToLiveAreNotLoaded() throws IOException {
        IdempotencyJournal before = open(10);
        before.append(record("old", true));
        clock.addAndGet(TTL.toMillis() / 2);
        before.append(record("new", true));

        clock.addAndGet(TTL.toMillis() / 2);

        assertThat(keys(open(10))).containsExactly("new");
    }

    @Test
    void theLastRecordForAKeyWins() throws IOException {
        IdempotencyJournal before = open(10);
        before.append(record("k", true));
        before.append(record("other", true));
        before.append(record("k", false));

        assertThat(open(10).records()).extracting(Record::key, Record::approved)
                .containsExactly(tuple("other", true), tuple("k", false));
    }

    @Test
    void keepsAtMostMaxEntriesAndTheFileDoesNotGrowWithoutBound() throws IOException {
        IdempotencyJournal journal = open(3);
        for (int i = 0; i < 50; i++) {
            journal.append(record("k" + i, true));
            assertThat(lines()).isLessThanOrEqualTo(2 * 3);
        }

        assertThat(keys(journal)).containsExactly("k47", "k48", "k49");
        assertThat(keys(open(3))).containsExactly("k47", "k48", "k49");
    }

    @Test
    void openingDropsWhatIsNoLongerNeededFromTheFile() throws IOException {
        IdempotencyJournal before = open(10);
        before.append(record("old", true));
        Files.writeString(file(), "\nnot json", StandardOpenOption.APPEND);
        clock.addAndGet(TTL.toMillis());
        before.append(record("new", true));

        open(10);

        assertThat(lines()).isEqualTo(1);
    }

    @Test
    void createsTheFileAndItsDirectory() throws IOException {
        Path nested = dir.resolve("a/b/idempotency.journal");
        IdempotencyJournal journal = IdempotencyJournal.open(nested, TTL, 10, clock::get);
        opened.add(journal);

        assertThat(nested).exists();
        assertThat(journal.records()).isEmpty();
    }

    @Test
    void aClosedJournalRefusesToAppend() throws IOException {
        IdempotencyJournal journal = open(10);
        journal.close();

        assertThatThrownBy(() -> journal.append(record("k", true))).isInstanceOf(IOException.class);
        assertThat(journal.records()).isEmpty();
    }

    private long lines() throws IOException {
        return Files.readAllLines(file(), StandardCharsets.UTF_8).stream().filter(line -> !line.isBlank()).count();
    }
}
