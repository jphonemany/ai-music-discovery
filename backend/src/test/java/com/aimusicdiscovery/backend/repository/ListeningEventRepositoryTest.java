package com.aimusicdiscovery.backend.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import com.aimusicdiscovery.backend.entity.ListeningEvent;
import com.aimusicdiscovery.backend.entity.Track;
import com.aimusicdiscovery.backend.entity.User;

class ListeningEventRepositoryTest extends AbstractRepositoryTest {

    @Autowired
    private ListeningEventRepository repository;

    @Autowired
    private TestEntityManager entityManager;

    private User persistUser(String spotifyUserId) {
        return entityManager.persistAndFlush(new User(spotifyUserId));
    }

    private Track persistTrack(String spotifyTrackId) {
        return entityManager.persistAndFlush(new Track(spotifyTrackId, "Title " + spotifyTrackId, "Artist"));
    }

    @Test
    void findByUserAndTrackAndSource_matchesRegardlessOfPlayedAt_usedForTopListUpsert() {
        User user = persistUser("u1");
        Track track = persistTrack("t1");
        entityManager.persistAndFlush(new ListeningEvent(
            user, track, Instant.parse("2026-07-01T00:00:00Z"), ListeningEvent.Source.TOP_SHORT_TERM));

        Optional<ListeningEvent> found = repository.findByUserAndTrackAndSource(user, track, "top_short_term");

        assertThat(found).isPresent();
    }

    @Test
    void findByUserAndTrackAndSource_doesNotMatchDifferentSource() {
        User user = persistUser("u1");
        Track track = persistTrack("t1");
        entityManager.persistAndFlush(new ListeningEvent(
            user, track, Instant.parse("2026-07-01T00:00:00Z"), ListeningEvent.Source.TOP_SHORT_TERM));

        assertThat(repository.findByUserAndTrackAndSource(user, track, "top_long_term")).isEmpty();
    }

    @Test
    void findByUserAndTrackAndPlayedAtAndSource_dedupsRecentlyPlayedByExactTimestamp() {
        User user = persistUser("u1");
        Track track = persistTrack("t1");
        Instant playedAt = Instant.parse("2026-07-14T09:30:00Z");
        entityManager.persistAndFlush(
            new ListeningEvent(user, track, playedAt, ListeningEvent.Source.RECENTLY_PLAYED));

        assertThat(repository.findByUserAndTrackAndPlayedAtAndSource(user, track, playedAt, "recently_played"))
            .isPresent();
        // One second off is a different play - the dedup key must be exact.
        assertThat(repository.findByUserAndTrackAndPlayedAtAndSource(
            user, track, playedAt.plus(1, ChronoUnit.SECONDS), "recently_played"))
            .isEmpty();
    }

    @Test
    void findByUserAndSourceOrderByPlayedAtDesc_ordersNewestFirstAndScopesToUserAndSource() {
        User user = persistUser("u1");
        User otherUser = persistUser("u2");
        Track track = persistTrack("t1");
        entityManager.persistAndFlush(new ListeningEvent(
            user, track, Instant.parse("2026-07-10T00:00:00Z"), ListeningEvent.Source.RECENTLY_PLAYED));
        entityManager.persistAndFlush(new ListeningEvent(
            user, track, Instant.parse("2026-07-14T00:00:00Z"), ListeningEvent.Source.RECENTLY_PLAYED));
        entityManager.persistAndFlush(new ListeningEvent(
            user, track, Instant.parse("2026-07-12T00:00:00Z"), ListeningEvent.Source.TOP_SHORT_TERM));
        entityManager.persistAndFlush(new ListeningEvent(
            otherUser, track, Instant.parse("2026-07-20T00:00:00Z"), ListeningEvent.Source.RECENTLY_PLAYED));

        List<ListeningEvent> events = repository.findByUserAndSourceOrderByPlayedAtDesc(user, "recently_played");

        assertThat(events).extracting(ListeningEvent::getPlayedAt)
            .containsExactly(Instant.parse("2026-07-14T00:00:00Z"), Instant.parse("2026-07-10T00:00:00Z"));
    }
}
