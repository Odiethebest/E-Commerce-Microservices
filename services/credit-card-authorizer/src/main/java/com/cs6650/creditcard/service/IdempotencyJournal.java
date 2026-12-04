package com.cs6650.creditcard.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.LongSupplier;

/**
 * Idempotency decisions on disk, so they outlive a restart of the authorizer.
 *
 * <p>A file of JSON records, one per line, each appended and forced to disk before its decision
 * is answered. A record begins with a line break instead of ending with one, so a record cut
 * short by a crash or a full disk stays a line of its own: it fails to parse and is skipped, and
 * the records written after it still load.
 *
 * <p>Only live records are kept: those younger than the TTL, at most max-entries of them, the
 * last one for a key winning. The file is rewritten with only those when it is opened, and again
 * whenever it holds max-entries records that are no longer live, so while rewrites succeed it
 * never holds more than twice max-entries records.
 */
final class IdempotencyJournal implements Closeable {

    /** One decision: the request's key and card fingerprint, the answer, and when it was given. */
    record Record(String key, String fingerprint, boolean approved, long decidedAtMillis) {
    }

    private static final Logger log = LoggerFactory.getLogger(IdempotencyJournal.class);

    private static final ObjectMapper JSON = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .configure(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES, true)
            .configure(DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES, true);

    private final Path path;
    private final long ttlMillis;
    private final int maxEntries;
    private final LongSupplier clockMillis;

    // All guarded by this.
    /** The live records, oldest first: what the file holds once stale and unreadable lines are gone. */
    private final LinkedHashMap<String, Record> live = new LinkedHashMap<>();
    /** Open for appending to the file at {@link #path}; null once closed. */
    private FileChannel file;
    private long recordsInFile;
    private long compactAtRecords;

    private IdempotencyJournal(Path path, Duration ttl, int maxEntries, LongSupplier clockMillis) {
        this.path = path.toAbsolutePath();
        this.ttlMillis = Math.max(0L, ttl.toMillis());
        this.maxEntries = Math.max(1, maxEntries);
        this.clockMillis = clockMillis;
    }

    /**
     * Opens the journal at {@code path}, creating it and its directories if missing, and loads
     * its live records.
     */
    static IdempotencyJournal open(Path path, Duration ttl, int maxEntries, LongSupplier clockMillis)
            throws IOException {
        IdempotencyJournal journal = new IdempotencyJournal(path, ttl, maxEntries, clockMillis);
        journal.load();
        return journal;
    }

    /** The live records, oldest first. */
    synchronized List<Record> records() {
        return List.copyOf(live.values());
    }

    /**
     * Appends {@code record} and forces it to disk.
     *
     * @throws IOException if the record may not be on disk; it is then not part of {@link #records()}
     */
    synchronized void append(Record record) throws IOException {
        if (file == null) {
            throw new IOException("The idempotency journal " + path + " is closed");
        }
        write(file, line(record));
        file.force(false);
        recordsInFile++;
        remember(record);
        dropStale();
        if (recordsInFile >= compactAtRecords) {
            try {
                rewrite();
            } catch (IOException ex) {
                // The file is still whole, only longer than it needs to be.
                compactAtRecords = recordsInFile + maxEntries;
                log.warn("Could not compact the idempotency journal {}, will try again after {} more records: {}",
                        path, maxEntries, ex.toString());
            }
        }
    }

    @Override
    public synchronized void close() throws IOException {
        if (file != null) {
            file.close();
            file = null;
        }
    }

    private synchronized void load() throws IOException {
        Files.createDirectories(path.getParent());
        int unreadable = 0;
        if (Files.exists(path)) {
            // Not Files.newBufferedReader: it fails on bytes that are not UTF-8, which a record
            // cut short can leave. This reader turns them into U+FFFD and the line fails to parse.
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(Files.newInputStream(path), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.isBlank()) {
                        continue;
                    }
                    Record record = parse(line);
                    if (record == null) {
                        unreadable++;
                    } else {
                        remember(record);
                    }
                }
            }
        }
        dropStale();
        rewrite();
        if (unreadable > 0) {
            log.warn("Skipped {} unreadable line(s) in the idempotency journal {}", unreadable, path);
        }
        log.info("Loaded {} idempotency decision(s) from {}", live.size(), path);
    }

    /**
     * Replaces the file with one holding only the live records, then appends to that. The new
     * file is complete on disk before it takes the old one's name, so a crash leaves one or the
     * other, both whole.
     */
    private void rewrite() throws IOException {
        Path replacement = path.resolveSibling(path.getFileName() + ".tmp");
        Files.deleteIfExists(replacement);
        FileChannel channel = FileChannel.open(replacement,
                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, StandardOpenOption.APPEND);
        try {
            StringBuilder content = new StringBuilder();
            for (Record record : live.values()) {
                content.append(line(record));
            }
            write(channel, content.toString());
            channel.force(true);
            Files.move(replacement, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException ex) {
            channel.close();
            Files.deleteIfExists(replacement);
            throw ex;
        }
        forceDirectory();
        // The channel now writes to the file at path: the move renamed the file it has open.
        FileChannel previous = file;
        file = channel;
        recordsInFile = live.size();
        compactAtRecords = recordsInFile + maxEntries;
        if (previous != null) {
            try {
                previous.close();
            } catch (IOException ex) {
                log.debug("Could not close the replaced idempotency journal", ex);
            }
        }
    }

    /** So the rename survives a power cut. Not every platform can do this; the rename stands either way. */
    private void forceDirectory() {
        try (FileChannel directory = FileChannel.open(path.getParent(), StandardOpenOption.READ)) {
            directory.force(true);
        } catch (IOException ex) {
            log.debug("Could not force the directory of {} to disk", path, ex);
        }
    }

    private void remember(Record record) {
        // Removed first so the record moves to the end: the oldest record stays first.
        live.remove(record.key());
        live.put(record.key(), record);
    }

    private void dropStale() {
        long now = clockMillis.getAsLong();
        Iterator<Record> oldestFirst = live.values().iterator();
        while (oldestFirst.hasNext()) {
            Record oldest = oldestFirst.next();
            if (live.size() <= maxEntries && now - oldest.decidedAtMillis() < ttlMillis) {
                return;
            }
            oldestFirst.remove();
        }
    }

    private static String line(Record record) throws JsonProcessingException {
        return "\n" + JSON.writeValueAsString(record);
    }

    private static Record parse(String line) {
        try {
            return JSON.readValue(line, Record.class);
        } catch (IOException | RuntimeException ex) {
            return null;
        }
    }

    private static void write(FileChannel channel, String text) throws IOException {
        ByteBuffer bytes = ByteBuffer.wrap(text.getBytes(StandardCharsets.UTF_8));
        while (bytes.hasRemaining()) {
            channel.write(bytes);
        }
    }
}
