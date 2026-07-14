package com.aimusicdiscovery.backend.entity;

import java.time.Instant;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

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
@Table(name = "playlist_analysis")
@Getter
@Setter
@NoArgsConstructor
public class PlaylistAnalysis {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "playlist_id")
    private Playlist playlist;

    @Column(name = "spotify_snapshot_id", nullable = false)
    private String spotifySnapshotId;

    @Column(name = "health_score", nullable = false)
    private double healthScore;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "analysis_json", nullable = false, columnDefinition = "jsonb")
    private String analysisJson;

    @Column(name = "analyzed_at", nullable = false)
    private Instant analyzedAt;

    public PlaylistAnalysis(Playlist playlist, String spotifySnapshotId, double healthScore, String analysisJson) {
        this.playlist = playlist;
        this.spotifySnapshotId = spotifySnapshotId;
        this.healthScore = healthScore;
        this.analysisJson = analysisJson;
        this.analyzedAt = Instant.now();
    }
}
