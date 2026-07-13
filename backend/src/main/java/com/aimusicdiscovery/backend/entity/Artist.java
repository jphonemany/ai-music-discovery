package com.aimusicdiscovery.backend.entity;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.Table;

import org.hibernate.annotations.BatchSize;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "artists")
@Getter
@Setter
@NoArgsConstructor
public class Artist {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "spotify_artist_id", unique = true, length = 64)
    private String spotifyArtistId;

    @Column(name = "musicbrainz_id", length = 64)
    private String musicbrainzId;

    @Column(nullable = false)
    private String name;

    private Integer popularity;

    @Column(name = "image_url")
    private String imageUrl;

    @Column(name = "external_url")
    private String externalUrl;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    // EAGER + batched: DTOs (see ArtistDto) read genres outside the request
    // transaction (open-in-view is deliberately off), so LAZY would throw
    // LazyInitializationException. BatchSize avoids one query per artist when
    // loading a page of top artists (batches up to 20 artists' genres per query).
    @ManyToMany(fetch = FetchType.EAGER)
    @BatchSize(size = 20)
    @JoinTable(
        name = "artist_genres",
        joinColumns = @JoinColumn(name = "artist_id"),
        inverseJoinColumns = @JoinColumn(name = "genre_id")
    )
    private Set<Genre> genres = new HashSet<>();

    public Artist(String spotifyArtistId, String name) {
        this.spotifyArtistId = spotifyArtistId;
        this.name = name;
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void touch() {
        this.updatedAt = Instant.now();
    }
}
