package com.aimusicdiscovery.backend.controller;

import java.util.List;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.aimusicdiscovery.backend.dto.RecommendationDto;
import com.aimusicdiscovery.backend.dto.RecommendationFeedbackRequestDto;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.security.CurrentUserService;
import com.aimusicdiscovery.backend.service.RecommendationService;
import com.fasterxml.jackson.databind.ObjectMapper;

@RestController
public class RecommendationController {

    private final CurrentUserService currentUserService;
    private final RecommendationService recommendationService;
    private final ObjectMapper objectMapper;

    public RecommendationController(
        CurrentUserService currentUserService,
        RecommendationService recommendationService,
        ObjectMapper objectMapper
    ) {
        this.currentUserService = currentUserService;
        this.recommendationService = recommendationService;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/api/recommendations")
    public List<RecommendationDto> feed() {
        User user = currentUserService.require();
        return recommendationService.getFeed(user).stream()
            .map(r -> RecommendationDto.from(r, objectMapper))
            .collect(Collectors.toList());
    }

    @PostMapping("/api/recommendations/generate")
    public List<RecommendationDto> generate() {
        User user = currentUserService.require();
        return recommendationService.generate(user).stream()
            .map(r -> RecommendationDto.from(r, objectMapper))
            .collect(Collectors.toList());
    }

    /** FR-11: records the feedback and nudges the user's own weights - see RecommendationService.submitFeedback. */
    @PostMapping("/api/recommendations/{id}/feedback")
    public ResponseEntity<Void> feedback(@PathVariable Long id, @RequestBody RecommendationFeedbackRequestDto request) {
        User user = currentUserService.require();
        recommendationService.submitFeedback(user, id, request.feedbackType());
        return ResponseEntity.status(HttpStatus.NO_CONTENT).build();
    }
}
