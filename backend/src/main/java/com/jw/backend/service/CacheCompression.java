package com.jw.backend.service;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.zip.GZIPInputStream;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.GZIPOutputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Gzips large cached Riot responses so Redis (capped at 64MB) holds several times more of them.
 * A match detail repeats the same field names for all ten players, which compresses well; the
 * running ratio on live data is logged every {@value #LOG_EVERY} values.
 *
 * <p>Compressed values are stored as {@value #MARKER} + Base64, so the string-based Redis template
 * still works, and values written before compression existed (or small ones, which are left as they
 * are) still read back unchanged. No cached value starts with the marker otherwise: they are JSON,
 * numbers, "fetchedAt|json" fallback copies, or empty.</p>
 */
final class CacheCompression {

    static final String MARKER = "gz:";
    /** Below this, compression saves too little to be worth the Base64 overhead. */
    static final int MIN_LENGTH = 1024;

    private static final Logger log = LoggerFactory.getLogger(CacheCompression.class);
    // Running totals so the logs show the real ratio on live Riot data, every LOG_EVERY values
    static final int LOG_EVERY = 500;
    private static final AtomicLong count = new AtomicLong();
    private static final AtomicLong rawChars = new AtomicLong();
    private static final AtomicLong storedChars = new AtomicLong();

    private CacheCompression() {}

    static String compress(String value) {
        if (value == null || value.length() < MIN_LENGTH) return value;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(value.length() / 4);
        try (GZIPOutputStream gzip = new GZIPOutputStream(bytes)) {
            gzip.write(value.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        String stored = MARKER + Base64.getEncoder().encodeToString(bytes.toByteArray());
        long raw = rawChars.addAndGet(value.length());
        long kept = storedChars.addAndGet(stored.length());
        if (count.incrementAndGet() % LOG_EVERY == 0) {
            log.info("Cache compression: {} values, {} KB -> {} KB ({}x)", count.get(), raw / 1024, kept / 1024,
                    String.format("%.1f", (double) raw / kept));
        }
        return stored;
    }

    static String decompress(String stored) {
        if (stored == null || !stored.startsWith(MARKER)) return stored;
        byte[] gz = Base64.getDecoder().decode(stored.substring(MARKER.length()));
        try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(gz))) {
            return new String(gzip.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
