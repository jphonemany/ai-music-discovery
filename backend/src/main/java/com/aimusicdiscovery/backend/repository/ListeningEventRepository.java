package com.aimusicdiscovery.backend.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.aimusicdiscovery.backend.entity.ListeningEvent;
import com.aimusicdiscovery.backend.entity.Track;
import com.aimusicdiscovery.backend.entity.User;

public interface ListeningEventRepository extends JpaRepository<ListeningEvent, Long> {
    /** For top_* sources: one row per (user, track, source), updated in place. */
    Optional<ListeningEvent> findByUserAndTrackAndSource(User user, Track track, String source);

    /** For recently_played: Spotify's played_at is a real, precise timestamp - natural dedup key. */
    Optional<ListeningEvent> findByUserAndTrackAndPlayedAtAndSource(
        User user, Track track, Instant playedAt, String source);

    List<ListeningEvent> findByUserAndSourceOrderByPlayedAtDesc(User user, String source);
}
