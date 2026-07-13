package com.aimusicdiscovery.backend.dto;

import java.util.List;

public record PlaylistDetailDto(PlaylistSummaryDto playlist, List<TrackDto> tracks) {
}
