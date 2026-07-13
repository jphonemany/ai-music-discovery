package com.aimusicdiscovery.backend.config;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.spotify")
public record SpotifyProperties(
    String clientId,
    String clientSecret,
    String redirectUri,
    List<String> scopes
) {
}
