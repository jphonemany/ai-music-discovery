package com.aimusicdiscovery.backend.controller;

import java.util.List;
import java.util.stream.Collectors;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import com.aimusicdiscovery.backend.dto.RecommendationDto;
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
}
