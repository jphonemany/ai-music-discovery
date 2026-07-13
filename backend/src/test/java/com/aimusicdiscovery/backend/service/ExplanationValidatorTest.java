package com.aimusicdiscovery.backend.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class ExplanationValidatorTest {

    private final ExplanationValidator validator = new ExplanationValidator();

    @Test
    void isSafe_acceptsExplanationMentioningOnlyTheMatchedSeedArtist() {
        boolean safe = validator.isSafe(
            "Because you like Radiohead, Muse shares a similar alternative rock sound.",
            "Radiohead",
            List.of("Radiohead", "Nirvana", "Coldplay"));

        assertThat(safe).isTrue();
    }

    @Test
    void isSafe_rejectsExplanationMentioningADifferentKnownArtist() {
        boolean safe = validator.isSafe(
            "Because you like Nirvana, Muse shares a similar alternative rock sound.",
            "Radiohead",
            List.of("Radiohead", "Nirvana", "Coldplay"));

        assertThat(safe).isFalse();
    }

    @Test
    void isSafe_isCaseInsensitive() {
        boolean safe = validator.isSafe(
            "Because you like nirvana, this track is similar.",
            "Radiohead",
            List.of("Radiohead", "Nirvana"));

        assertThat(safe).isFalse();
    }

    @Test
    void isSafe_rejectsNullOrBlankExplanation() {
        assertThat(validator.isSafe(null, "Radiohead", List.of("Radiohead"))).isFalse();
        assertThat(validator.isSafe("   ", "Radiohead", List.of("Radiohead"))).isFalse();
    }

    @Test
    void isSafe_rejectsExcessivelyLongExplanation() {
        String tooLong = "a".repeat(501);

        assertThat(validator.isSafe(tooLong, "Radiohead", List.of("Radiohead"))).isFalse();
    }

    @Test
    void isSafe_acceptsWhenKnownArtistListIsEmpty() {
        boolean safe = validator.isSafe("A short, safe explanation.", "Radiohead", List.of());

        assertThat(safe).isTrue();
    }
}
