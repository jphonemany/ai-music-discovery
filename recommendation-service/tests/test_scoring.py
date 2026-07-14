import pytest

from app.scoring import (
    Weights,
    confidence_scores,
    genre_vocal_bonus,
    hybrid_score,
    novelty_from_hop_distance,
    popularity_score,
    reciprocal_rank_weights,
    triangular_band_score,
    weighted_tag_overlap,
)


def test_reciprocal_rank_weights_two_artists():
    weights = reciprocal_rank_weights([1, 2])

    assert weights[1] == pytest.approx(0.6667, abs=0.001)
    assert weights[2] == pytest.approx(0.3333, abs=0.001)
    assert sum(weights.values()) == pytest.approx(1.0)


def test_reciprocal_rank_weights_empty():
    assert reciprocal_rank_weights([]) == {}


@pytest.mark.parametrize(
    "hop,expected",
    [(0, 0.0), (1, 0.5), (2, 0.75), (3, 1.0), (10, 1.0)],
)
def test_novelty_from_hop_distance(hop, expected):
    assert novelty_from_hop_distance(hop) == expected


def test_popularity_score_identical_listener_counts_scores_high():
    assert popularity_score(100_000, 100_000) == pytest.approx(1.0)


def test_popularity_score_very_different_scales_scores_low():
    # log10(100)=2, log10(10_000_000)=7, diff=5/5=1.0 -> score 0.0
    assert popularity_score(100, 10_000_000) == pytest.approx(0.0)


def test_popularity_score_missing_data_is_neutral_not_penalized():
    assert popularity_score(None, 50_000) == 0.5
    assert popularity_score(50_000, 0) == 0.5


def test_weighted_tag_overlap_matches_hand_computed_value():
    candidate_tags = {"pop": 100.0, "rock": 50.0}
    user_tag_weights = {"pop": 0.8, "rock": 0.2, "jazz": 0.5}

    # matched = 100*0.8 + 50*0.2 = 90; max_possible = 0.8 * 150 = 120 -> 0.75
    assert weighted_tag_overlap(candidate_tags, user_tag_weights) == pytest.approx(0.75)


def test_weighted_tag_overlap_no_overlap_is_zero():
    assert weighted_tag_overlap({"metal": 100.0}, {"pop": 0.8}) == 0.0


def test_weighted_tag_overlap_empty_inputs():
    assert weighted_tag_overlap({}, {"pop": 0.8}) == 0.0
    assert weighted_tag_overlap({"pop": 1.0}, {}) == 0.0


def test_hybrid_score_matches_hand_computed_value():
    weights = Weights(
        similarity_weight=0.35, taste_weight=0.30, discovery_weight=0.15,
        popularity_weight=0.10, repetition_weight=0.10,
    )

    # 0.35*0.8 + 0.30*0.6 + 0.15*0.5 + 0.10*0.7 - 0.10*0.1 = 0.595
    score = hybrid_score(
        content_similarity=0.8, taste_match=0.6, novelty=0.5,
        popularity=0.7, repetition_penalty=0.1, weights=weights,
    )
    assert score == pytest.approx(0.595)


def test_hybrid_score_is_clamped_to_zero_one():
    weights = Weights(1.0, 1.0, 1.0, 1.0, 0.0)
    score = hybrid_score(1.0, 1.0, 1.0, 1.0, 0.0, weights)
    assert score == 1.0


def test_confidence_scores_matches_hand_computed_values():
    scores = [0.9, 0.7, 0.5, 0.3]

    result = confidence_scores(scores)

    # median = (0.5+0.7)/2 = 0.6, spread = 0.9-0.6 = 0.3
    assert result[0] == pytest.approx(1.0)      # (0.9-0.6)/0.3
    assert result[1] == pytest.approx(0.333, abs=0.001)  # (0.7-0.6)/0.3
    assert result[2] == 0.0  # (0.5-0.6)/0.3 clamped
    assert result[3] == 0.0  # (0.3-0.6)/0.3 clamped


def test_confidence_scores_all_equal_is_full_confidence():
    assert confidence_scores([0.5, 0.5, 0.5]) == [1.0, 1.0, 1.0]


def test_confidence_scores_empty():
    assert confidence_scores([]) == []


def test_genre_vocal_bonus_matches_genre():
    bonus = genre_vocal_bonus(["pop", "k-pop", "dance"], ["k-pop"], None)
    assert bonus == pytest.approx(0.1)


def test_genre_vocal_bonus_matches_vocal_preference():
    bonus = genre_vocal_bonus(["rock", "female vocalists"], [], "female vocals")
    assert bonus == pytest.approx(0.1)


def test_genre_vocal_bonus_matches_both():
    bonus = genre_vocal_bonus(["k-pop", "female vocalists"], ["k-pop"], "female vocals")
    assert bonus == pytest.approx(0.2)


def test_genre_vocal_bonus_no_match_is_zero():
    bonus = genre_vocal_bonus(["metal", "rock"], ["k-pop"], "female vocals")
    assert bonus == 0.0


def test_genre_vocal_bonus_no_preferences_is_zero():
    assert genre_vocal_bonus(["pop"], [], None) == 0.0


def test_triangular_band_score_peaks_inside_the_band():
    assert triangular_band_score(0.6, 0.6, 0.8) == 1.0
    assert triangular_band_score(0.7, 0.6, 0.8) == 1.0
    assert triangular_band_score(0.8, 0.6, 0.8) == 1.0


def test_triangular_band_score_ramps_up_below_the_band():
    assert triangular_band_score(0.3, 0.6, 0.8) == pytest.approx(0.5)
    assert triangular_band_score(0.0, 0.6, 0.8) == 0.0


def test_triangular_band_score_ramps_down_above_the_band():
    # (1.0 - 0.8) / (1.0 - 0.8) = 1.0 -> 1 - 1.0 = 0.0
    assert triangular_band_score(1.0, 0.6, 0.8) == 0.0
    # (0.9 - 0.8) / (1.0 - 0.8) = 0.5 -> 1 - 0.5 = 0.5
    assert triangular_band_score(0.9, 0.6, 0.8) == pytest.approx(0.5)


def test_triangular_band_score_high_of_one_never_ramps_down():
    assert triangular_band_score(1.0, 0.6, 1.0) == 1.0
