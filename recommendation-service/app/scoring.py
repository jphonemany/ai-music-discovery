"""Hybrid recommendation scoring - implements docs/recommendation-design.md §3 exactly.

Every function here is a pure function over plain data (no HTTP, no I/O), so
it can be unit-tested with hand-computed expected values, same approach as
the backend's TasteAnalysisService in Stage 5.
"""

from dataclasses import dataclass


@dataclass(frozen=True)
class Weights:
    similarity_weight: float
    taste_weight: float
    discovery_weight: float
    popularity_weight: float
    repetition_weight: float


def reciprocal_rank_weights(ranks: list[int]) -> dict[int, float]:
    """Same scheme as the backend's TasteAnalysisService (Stage 5), for consistency
    across the two services: weight(rank) = (1/rank) / sum(1/rank_i)."""
    if not ranks:
        return {}
    reciprocals = {r: 1.0 / r for r in ranks}
    total = sum(reciprocals.values())
    return {r: v / total for r, v in reciprocals.items()}


def novelty_from_hop_distance(hop_distance: int) -> float:
    """1 hop (direct Last.fm similar-artist of a known artist) = 0.5 novelty;
    2 hops = 0.75; anything further/unconnected = 1.0. A candidate that IS one
    of the user's own known artists has hop_distance 0 -> novelty 0.0 (not novel
    at all) - callers should exclude these from candidates entirely rather than
    relying on this to zero them out, but the formula handles it correctly either way."""
    if hop_distance <= 0:
        return 0.0
    if hop_distance == 1:
        return 0.5
    if hop_distance == 2:
        return 0.75
    return 1.0


def popularity_score(candidate_listeners: int | None, user_avg_listeners: float) -> float:
    """Rewards candidates near the user's own typical popularity band (by Last.fm
    listener count, replacing Spotify's now-empty `popularity` field - see
    docs/spotify-api-assessment.md) rather than just favoring the most popular
    artists overall. Both values are log-scaled first since listener counts span
    many orders of magnitude (hundreds to tens of millions)."""
    import math

    if candidate_listeners is None or candidate_listeners <= 0 or user_avg_listeners <= 0:
        return 0.5  # neutral, not a guess at a specific popularity band
    candidate_log = math.log10(candidate_listeners)
    user_log = math.log10(user_avg_listeners)
    # log10 of listener counts realistically spans about 2 (hundreds) to 7
    # (tens of millions) - a spread of 5 is used to normalize the difference
    # into roughly [0, 1] before clamping.
    diff = abs(candidate_log - user_log) / 5.0
    return max(0.0, min(1.0, 1.0 - diff))


def weighted_tag_overlap(candidate_tags: dict[str, float], user_tag_weights: dict[str, float]) -> float:
    """Sum of candidate_tag_weight * user_tag_frequency[tag], normalized by the
    candidate's own tag-weight total so a candidate with fewer tags isn't
    penalized just for having less metadata."""
    if not candidate_tags or not user_tag_weights:
        return 0.0
    total_candidate_weight = sum(candidate_tags.values())
    if total_candidate_weight <= 0:
        return 0.0
    matched = sum(weight * user_tag_weights.get(tag, 0.0) for tag, weight in candidate_tags.items())
    max_possible = max(user_tag_weights.values()) * total_candidate_weight
    if max_possible <= 0:
        return 0.0
    return max(0.0, min(1.0, matched / max_possible))


def hybrid_score(
    content_similarity: float,
    taste_match: float,
    novelty: float,
    popularity: float,
    repetition_penalty: float,
    weights: Weights,
) -> float:
    score = (
        weights.similarity_weight * content_similarity
        + weights.taste_weight * taste_match
        + weights.discovery_weight * novelty
        + weights.popularity_weight * popularity
        - weights.repetition_weight * repetition_penalty
    )
    return max(0.0, min(1.0, score))


def confidence_scores(scores: list[float]) -> list[float]:
    """Normalized margin between each score and the batch's median - a
    low-confidence pick is one that barely made the cut. Defined per-batch,
    not as an absolute quality measure."""
    if not scores:
        return []
    sorted_scores = sorted(scores)
    n = len(sorted_scores)
    median = (
        sorted_scores[n // 2]
        if n % 2 == 1
        else (sorted_scores[n // 2 - 1] + sorted_scores[n // 2]) / 2
    )
    max_score = max(scores)
    spread = max_score - median
    if spread <= 0:
        return [1.0 for _ in scores]
    return [max(0.0, min(1.0, (s - median) / spread)) for s in scores]
