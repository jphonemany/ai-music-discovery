package com.aimusicdiscovery.backend.entity;

import java.time.Instant;
import java.time.LocalDate;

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

/**
 * `preferenceDataJson` is raw JSON text (serialized/deserialized explicitly by
 * TasteAnalysisService via Jackson, not auto-mapped to a Java type) - keeps the
 * entity simple and the JSON shape free to evolve without a migration.
 */
@Entity
@Table(name = "taste_snapshots")
@Getter
@Setter
@NoArgsConstructor
public class TasteSnapshot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id")
    private User user;

    @Column(name = "snapshot_date", nullable = false)
    private LocalDate snapshotDate;

    @Column(name = "genre_diversity_score")
    private Integer genreDiversityScore;

    @Column(name = "artist_diversity_score")
    private Integer artistDiversityScore;

    @Column(name = "discovery_score")
    private Integer discoveryScore;

    @Column(name = "familiarity_score")
    private Integer familiarityScore;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "preference_data_json", nullable = false, columnDefinition = "jsonb")
    private String preferenceDataJson;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public TasteSnapshot(User user, LocalDate snapshotDate) {
        this.user = user;
        this.snapshotDate = snapshotDate;
        this.createdAt = Instant.now();
    }
}
