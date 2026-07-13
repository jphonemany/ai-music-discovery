package com.aimusicdiscovery.backend.dto;

import com.aimusicdiscovery.backend.service.TasteProfile;

public record GenreWeightDto(String genre, double weight) {
    public static GenreWeightDto from(TasteProfile.GenreWeight g) {
        return new GenreWeightDto(g.genre(), g.weight());
    }
}
