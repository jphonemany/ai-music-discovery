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

/** LAZY on both associations is fine here - this row is written and never read back for display. */
@Entity
@Table(name = "recommendation_feedback")
@Getter
@Setter
@NoArgsConstructor
public class RecommendationFeedback {

    public enum FeedbackType {
        LIKE, DISLIKE, ALREADY_KNOW, TOO_SIMILAR, TOO_UNFAMILIAR, MORE_LIKE_THIS, LESS_OF_GENRE
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recommendation_id")
    private Recommendation recommendation;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id")
    private User user;

    @Column(name = "feedback_type", nullable = false)
    private String feedbackType;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public RecommendationFeedback(Recommendation recommendation, User user, FeedbackType feedbackType) {
        this.recommendation = recommendation;
        this.user = user;
        this.feedbackType = feedbackType.name().toLowerCase();
        this.createdAt = Instant.now();
    }
}
