package com.syncstock.common.security;

import io.jsonwebtoken.Claims;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

/** Cache age starts BEFORE the authoritative read, including its network/DB latency. */
public class CachedSessionTokenValidator implements SessionTokenValidator {
    private static final long TTL_NANOS = Duration.ofSeconds(30).toNanos();
    private static final int MAX_ENTRIES = 10_000;
    private final ConcurrentHashMap<String, Entry> entries = new ConcurrentHashMap<>();
    private final Predicate<String> lookup;
    private final LongSupplier ticker;

    public CachedSessionTokenValidator(Predicate<String> lookup) {
        this(lookup, System::nanoTime);
    }

    public CachedSessionTokenValidator(Predicate<String> lookup, LongSupplier ticker) {
        this.lookup = lookup;
        this.ticker = ticker;
    }

    @Override
    public boolean isActive(String token, Claims claims) {
        if (claims.getId() == null || claims.get("tokenVersion", Long.class) == null) {
            return false;
        }
        // Key by signed token digest, not jti alone; never retain the raw credential.
        String key;
        try {
            key = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
        long started = ticker.getAsLong();
        Entry cached = entries.get(key);
        if (cached != null && started - cached.started < TTL_NANOS) {
            return cached.active;
        }
        entries.remove(key);
        boolean active = lookup.test(token); // failures are never cached or served stale
        if (ticker.getAsLong() - started >= TTL_NANOS) {
            throw new SessionValidationUnavailableException();
        }
        if (entries.size() >= MAX_ENTRIES) {
            entries.clear();
        }
        entries.put(key, new Entry(started, active));
        return active;
    }

    private record Entry(long started, boolean active) {}
}
