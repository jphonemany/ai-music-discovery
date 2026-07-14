package com.aimusicdiscovery.backend.spotify.dto;

import java.util.List;

public record SpotifyAddItemsRequest(List<String> uris) {
}
