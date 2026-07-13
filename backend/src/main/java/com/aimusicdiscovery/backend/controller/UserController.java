package com.aimusicdiscovery.backend.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.aimusicdiscovery.backend.dto.UserSummaryDto;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.repository.UserRepository;
import com.aimusicdiscovery.backend.security.SecurityUtils;
import com.aimusicdiscovery.backend.web.error.ApiException;

/**
 * Only /me is implemented in Stage 3, returning the profile snapshot captured
 * during OAuth login. Top artists/tracks/recently-played/playlists are Stage 4
 * (Spotify Data Ingestion), not auth.
 */
@RestController
public class UserController {

    private final UserRepository userRepository;

    public UserController(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @GetMapping("/api/users/me")
    public UserSummaryDto me() {
        Long userId = SecurityUtils.currentUserId();
        User user = userRepository.findById(userId)
            .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Not logged in."));
        return UserSummaryDto.from(user);
    }
}
