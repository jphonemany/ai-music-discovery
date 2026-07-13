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

/** Global default row has user == null; a Stage 11 feedback loop later adds per-user override rows. */
@Entity
@Table(name = "recommendation_weights")
@Getter
@Setter
@NoArgsConstructor
public class RecommendationWeights {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;

    @Column(name = "similarity_weight", nullable = false)
    private double similarityWeight;

    @Column(name = "taste_weight", nullable = false)
    private double tasteWeight;

    @Column(name = "discovery_weight", nullable = false)
    private double discoveryWeight;

    @Column(name = "popularity_weight", nullable = false)
    private double popularityWeight;

    @Column(name = "repetition_weight", nullable = false)
    private double repetitionWeight;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
