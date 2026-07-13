package com.aimusicdiscovery.backend.dto;

import com.aimusicdiscovery.backend.entity.User;

public record UserSummaryDto(
    Long id,
    String spotifyUserId,
    String displayName,
    String imageUrl
) {
    public static UserSummaryDto from(User user) {
        return new UserSummaryDto(user.getId(), user.getSpotifyUserId(), user.getDisplayName(), user.getImageUrl());
    }
}
