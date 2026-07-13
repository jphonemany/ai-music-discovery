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
@Table(name = "recommendations")
@Getter
@Setter
@NoArgsConstructor
public class Recommendation {

    public enum Context { GENERAL, PROMPT_GENERATED, PLAYLIST_FILL }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id")
    private User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "track_id")
    private Track track;

    @Column(name = "recommendation_score", nullable = false)
    private double recommendationScore;

    @Column(name = "similarity_score", nullable = false)
    private double similarityScore;

    @Column(name = "novelty_score", nullable = false)
    private double noveltyScore;

    @Column(name = "diversity_score")
    private Double diversityScore;

    @Column(name = "popularity_score", nullable = false)
    private double popularityScore;

    @Column(name = "repetition_penalty", nullable = false)
    private double repetitionPenalty;

    @Column(name = "confidence_score", nullable = false)
    private double confidenceScore;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "evidence_json", nullable = false, columnDefinition = "jsonb")
    private String evidenceJson;

    @Column(name = "explanation")
    private String explanation;

    @Column(name = "context", nullable = false)
    private String context;

    @Column(name = "generated_at", nullable = false)
    private Instant generatedAt;

    public Recommendation(User user, Track track, Context context) {
        this.user = user;
        this.track = track;
        this.context = context.name().toLowerCase();
        this.generatedAt = Instant.now();
    }
}
