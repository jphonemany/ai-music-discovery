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
@Table(name = "playlists")
@Getter
@Setter
@NoArgsConstructor
public class Playlist {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id")
    private User user;

    @Column(name = "spotify_playlist_id", nullable = false, unique = true, length = 64)
    private String spotifyPlaylistId;

    @Column(nullable = false)
    private String name;

    private String description;

    @Column(name = "snapshot_id")
    private String snapshotId;

    @Column(name = "is_generated", nullable = false)
    private boolean isGenerated;

    @Column(name = "generation_prompt")
    private String generationPrompt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public Playlist(User user, String spotifyPlaylistId, String name) {
        this.user = user;
        this.spotifyPlaylistId = spotifyPlaylistId;
        this.name = name;
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void touch() {
        this.updatedAt = Instant.now();
    }
}
