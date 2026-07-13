package com.aimusicdiscovery.backend.dto;

import com.aimusicdiscovery.backend.service.TasteProfile;

public record TasteProfileDto(
    String topGenre,
    Integer genreDiversityScore,
    String genreDiversityScoreNote,
    Integer artistDiversityScore,
    Integer explorationIndex,
    String explorationIndexNote,
    Integer discoveryScore,
    String discoveryScoreNote,
    Integer familiarityScore,
    String familiarityScoreNote,
    String listeningStyle,
    Double topArtistConcentration
) {
    public static TasteProfileDto from(TasteProfile p) {
        return new TasteProfileDto(
            p.topGenre(), p.genreDiversityScore(), p.genreDiversityScoreNote(), p.artistDiversityScore(),
            p.explorationIndex(), p.explorationIndexNote(), p.discoveryScore(), p.discoveryScoreNote(),
            p.familiarityScore(), p.familiarityScoreNote(), p.listeningStyle(), p.topArtistConcentration());
    }
}
