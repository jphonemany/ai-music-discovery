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

import org.hibernate.annotations.BatchSize;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

// BatchSize here (not on the association field - Hibernate 6 rejects that
// for @ManyToOne) fixes the N+1 when a LAZY ListeningEvent.track proxy list
// gets initialized (UserController.recentlyPlayed,
// PlaylistAnalysisService's discovery-balance computation): loads up to 20
// tracks per IN-query batch instead of one query per row.
@Entity
@Table(name = "tracks")
@BatchSize(size = 20)
@Getter
@Setter
@NoArgsConstructor
public class Track {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "spotify_track_id", nullable = false, unique = true, length = 64)
    private String spotifyTrackId;

    @Column(nullable = false)
    private String title;

    @Column(name = "artist_name", nullable = false)
    private String artistName;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "primary_artist_id")
    private Artist primaryArtist;

    @Column(name = "album_name")
    private String albumName;

    private Integer popularity;

    @Column(name = "duration_ms")
    private Integer durationMs;

    @Column(nullable = false)
    private boolean explicit;

    @Column(name = "image_url")
    private String imageUrl;

    @Column(name = "external_url")
    private String externalUrl;

    @Column(name = "preview_url")
    private String previewUrl;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public Track(String spotifyTrackId, String title, String artistName) {
        this.spotifyTrackId = spotifyTrackId;
        this.title = title;
        this.artistName = artistName;
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void touch() {
        this.updatedAt = Instant.now();
    }
}
