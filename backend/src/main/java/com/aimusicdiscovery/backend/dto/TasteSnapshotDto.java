package com.aimusicdiscovery.backend.dto;

import java.time.LocalDate;

import com.aimusicdiscovery.backend.entity.TasteSnapshot;

public record TasteSnapshotDto(
    LocalDate snapshotDate,
    Integer genreDiversityScore,
    Integer artistDiversityScore,
    Integer discoveryScore,
    Integer familiarityScore
) {
    public static TasteSnapshotDto from(TasteSnapshot s) {
        return new TasteSnapshotDto(
            s.getSnapshotDate(), s.getGenreDiversityScore(), s.getArtistDiversityScore(),
            s.getDiscoveryScore(), s.getFamiliarityScore());
    }
}
