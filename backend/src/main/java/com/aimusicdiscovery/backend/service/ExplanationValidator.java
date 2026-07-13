package com.aimusicdiscovery.backend.service;

import java.util.List;

import org.springframework.stereotype.Component;

/**
 * Mechanical hallucination check for LLM-generated explanations
 * (recommendation-design.md §4 point 3: "the backend validates the output
 * post-hoc"). Full free-text fact-checking isn't feasible without a proper
 * NER pipeline, so this targets the single most concrete and likely failure
 * mode for this domain: the model inventing a *different* similar artist than
 * the one actually used as evidence. Anything else besides the matched seed
 * artist, out of the user's own known top artists, showing up in the text is
 * rejected outright.
 */
@Component
public class ExplanationValidator {

    private static final int MAX_LENGTH = 500;

    public boolean isSafe(String explanation, String matchedSeedArtist, List<String> knownArtistNames) {
        if (explanation == null || explanation.isBlank() || explanation.length() > MAX_LENGTH) {
            return false;
        }
        String lower = explanation.toLowerCase();
        for (String name : knownArtistNames) {
            if (name.equalsIgnoreCase(matchedSeedArtist)) {
                continue;
            }
            if (lower.contains(name.toLowerCase())) {
                return false;
            }
        }
        return true;
    }
}
