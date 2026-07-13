package com.aimusicdiscovery.backend.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class OAuthStateStoreTest {

    @Test
    void consume_returnsCodeVerifierForKnownState() {
        OAuthStateStore store = new OAuthStateStore();
        store.put("state-1", "verifier-1");

        assertThat(store.consume("state-1")).isEqualTo("verifier-1");
    }

    @Test
    void consume_isSingleUse_secondCallFails() {
        // This is the app's duplicate-OAuth-callback protection: a replayed
        // callback with the same state must not succeed twice.
        OAuthStateStore store = new OAuthStateStore();
        store.put("state-1", "verifier-1");

        assertThat(store.consume("state-1")).isEqualTo("verifier-1");
        assertThat(store.consume("state-1")).isNull();
    }

    @Test
    void consume_returnsNullForUnknownState() {
        OAuthStateStore store = new OAuthStateStore();
        assertThat(store.consume("never-registered")).isNull();
    }
}
