package com.aimusicdiscovery.backend.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.aimusicdiscovery.backend.entity.RecommendationWeights;
import com.aimusicdiscovery.backend.entity.User;

public interface RecommendationWeightsRepository extends JpaRepository<RecommendationWeights, Long> {
    Optional<RecommendationWeights> findByUser(User user);

    Optional<RecommendationWeights> findByUserIsNull();
}
