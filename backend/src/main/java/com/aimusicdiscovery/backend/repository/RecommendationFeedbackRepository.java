package com.aimusicdiscovery.backend.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.aimusicdiscovery.backend.entity.RecommendationFeedback;

public interface RecommendationFeedbackRepository extends JpaRepository<RecommendationFeedback, Long> {
}
