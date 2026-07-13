package com.aimusicdiscovery.backend.security;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

/**
 * Single-use, in-memory store binding an OAuth {@code state} to the PKCE
 * {@code code_verifier} generated for that login attempt.
 *
 * consume() removes the entry on lookup, so a replayed callback (duplicate
 * OAuth callback, or state reuse) always fails on the second attempt - this
 * is the app's duplicate-callback protection, not a side effect.
 *
 * In-memory and single-instance by design (see docs/security-oauth.md):
 * a horizontally-scaled deployment would need a shared store (e.g. Redis)
 * instead.
 */
@Component
public class OAuthStateStore {

    private static final Duration TTL = Duration.ofMinutes(10);

    private final Map<String, Entry> entries = new ConcurrentHashMap<>();

    public void put(String state, String codeVerifier) {
        entries.put(state, new Entry(codeVerifier, Instant.now()));
    }

    /**
     * Returns the code_verifier for this state and removes it, or {@code null}
     * if the state is unknown or expired. Never returns the same value twice.
     */
    public String consume(String state) {
        Entry entry = entries.remove(state);
        if (entry == null) {
            return null;
        }
        if (Duration.between(entry.createdAt(), Instant.now()).compareTo(TTL) > 0) {
            return null;
        }
        return entry.codeVerifier();
    }

    private record Entry(String codeVerifier, Instant createdAt) {
    }
}
