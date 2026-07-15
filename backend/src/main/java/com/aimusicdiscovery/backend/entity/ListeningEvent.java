package com.aimusicdiscovery.backend.entity;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "listening_events")
@Getter
@Setter
@NoArgsConstructor
public class ListeningEvent {

    /**
     * recently_played rows are real plays (Spotify-provided played_at, naturally
     * deduped on re-sync). top_* rows are NOT real play events - they mean "this
     * track was in the user's top list for this range as of played_at" and are
     * updated in place on re-sync rather than accumulating. See
     * docs/spotify-api-assessment.md - Spotify has no full-history API.
     */
    public enum Source { RECENTLY_PLAYED, TOP_SHORT_TERM, TOP_MEDIUM_TERM, TOP_LONG_TERM }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id")
    private User user;

    // LAZY: UserController.recentlyPlayed and PlaylistAnalysisService's
    // discovery-balance computation each iterate a List<ListeningEvent>
    // calling getTrack() per row - unbatched that's an N+1 (found in Stage 13
    // query-optimization audit, same bug class as Artist.genres). The
    // batching fix lives on Track itself (see Track.java) - Hibernate 6
    // rejects @BatchSize on a @ManyToOne field directly ("Property 'track'
    // may not be annotated '@BatchSize'"), it only accepts it at the target
    // entity class level or on a collection.
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "track_id")
    private Track track;

    @Column(name = "played_at", nullable = false)
    private Instant playedAt;

    @Column(nullable = false)
    private String source;

    @Column(name = "ingested_at", nullable = false)
    private Instant ingestedAt;

    public ListeningEvent(User user, Track track, Instant playedAt, Source source) {
        this.user = user;
        this.track = track;
        this.playedAt = playedAt;
        this.source = source.name().toLowerCase();
        this.ingestedAt = Instant.now();
    }
}
