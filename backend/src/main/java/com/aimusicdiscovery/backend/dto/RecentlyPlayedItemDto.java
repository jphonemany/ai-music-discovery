package com.aimusicdiscovery.backend.dto;

import java.time.Instant;

public record RecentlyPlayedItemDto(TrackDto track, Instant playedAt) {
}
