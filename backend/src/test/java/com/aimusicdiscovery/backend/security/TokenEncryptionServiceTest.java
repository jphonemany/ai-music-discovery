package com.aimusicdiscovery.backend.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.SecureRandom;
import java.util.Base64;

import org.junit.jupiter.api.Test;

class TokenEncryptionServiceTest {

    private static String randomBase64Key() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    @Test
    void encryptThenDecrypt_returnsOriginalPlaintext() {
        TokenEncryptionService service = new TokenEncryptionService(randomBase64Key());

        String plaintext = "BQC4f...a-real-looking-spotify-access-token";
        String encrypted = service.encrypt(plaintext);

        assertThat(encrypted).isNotEqualTo(plaintext);
        assertThat(service.decrypt(encrypted)).isEqualTo(plaintext);
    }

    @Test
    void encrypt_producesDifferentCiphertextEachTime_dueToRandomIv() {
        TokenEncryptionService service = new TokenEncryptionService(randomBase64Key());

        String plaintext = "same-token-value";
        String first = service.encrypt(plaintext);
        String second = service.encrypt(plaintext);

        assertThat(first).isNotEqualTo(second);
        assertThat(service.decrypt(first)).isEqualTo(plaintext);
        assertThat(service.decrypt(second)).isEqualTo(plaintext);
    }

    @Test
    void constructor_rejectsMissingKey() {
        assertThatThrownBy(() -> new TokenEncryptionService(""))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("TOKEN_ENCRYPTION_KEY");
    }

    @Test
    void constructor_rejectsWrongLengthKey() {
        String shortKey = Base64.getEncoder().encodeToString(new byte[16]);
        assertThatThrownBy(() -> new TokenEncryptionService(shortKey))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("32 bytes");
    }

    @Test
    void constructor_rejectsNonBase64Key() {
        assertThatThrownBy(() -> new TokenEncryptionService("not-valid-base64!!!"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("base64");
    }
}
