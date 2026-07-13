package com.aimusicdiscovery.backend.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

import org.junit.jupiter.api.Test;

class PkceUtilTest {

    @Test
    void generateCodeVerifier_isWithinSpecLength() {
        String verifier = PkceUtil.generateCodeVerifier();
        // RFC 7636: code_verifier is 43-128 characters.
        assertThat(verifier.length()).isBetween(43, 128);
    }

    @Test
    void generateCodeVerifier_isUnpredictable() {
        String a = PkceUtil.generateCodeVerifier();
        String b = PkceUtil.generateCodeVerifier();
        assertThat(a).isNotEqualTo(b);
    }

    @Test
    void deriveCodeChallenge_matchesManualSha256Base64Url() throws Exception {
        String verifier = "test-code-verifier-value-1234567890abcdefghij";

        String expected = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));

        assertThat(PkceUtil.deriveCodeChallenge(verifier)).isEqualTo(expected);
    }

    @Test
    void generateState_isUnpredictableAndUrlSafe() {
        String state = PkceUtil.generateState();
        assertThat(state).doesNotContain("+", "/", "=");
        assertThat(state).isNotEqualTo(PkceUtil.generateState());
    }
}
