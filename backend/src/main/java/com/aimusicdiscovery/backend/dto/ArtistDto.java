package com.aimusicdiscovery.backend.dto;

import java.util.List;
import java.util.stream.Collectors;

import com.aimusicdiscovery.backend.entity.Artist;

public record ArtistDto(
    Long id,
    String spotifyArtistId,
    String name,
    List<String> genres,
    Integer popularity,
    String imageUrl,
    String externalUrl
) {
    public static ArtistDto from(Artist artist) {
        List<String> genreNames = artist.getGenres().stream()
            .map(g -> g.getName())
            .collect(Collectors.toList());
        return new ArtistDto(
            artist.getId(), artist.getSpotifyArtistId(), artist.getName(),
            genreNames, artist.getPopularity(), artist.getImageUrl(), artist.getExternalUrl());
    }
}
