"""Orchestrates candidate generation + hybrid scoring for POST /recommendations/rank.

Flow: seed artists (user's own top artists) -> Last.fm similar-artists expansion
(1 hop) -> candidate pool, excluding artists the user already knows -> enrich
each candidate + each seed with Last.fm tags/listener counts (concurrently) ->
score every candidate with the hybrid formula from scoring.py -> return the
top N, most-similar-first.

Bounds (MAX_SEED_ARTISTS, SIMILAR_PER_SEED, MAX_CANDIDATES) keep a single
request's fan-out - and therefore latency - bounded even on a fully cold
cache. LastFmClient itself gained a day-long TTL cache in Stage 13 (see
lastfm_client.py), so repeat calls for the same artist across requests are
cheap; these bounds are about the worst case, not the common case.
"""

import asyncio
import dataclasses
import logging

from pydantic import BaseModel, Field

from app.embeddings import centroid, cosine_similarity, embed_artist
from app.lastfm_client import LastFmClient
from app.prompt_parser import PlaylistPreferences
from app.scoring import (
    Weights,
    confidence_scores,
    genre_vocal_bonus,
    hybrid_score,
    novelty_from_hop_distance,
    popularity_score,
    reciprocal_rank_weights,
    weighted_tag_overlap,
)

logger = logging.getLogger(__name__)

MAX_SEED_ARTISTS = 10
SIMILAR_PER_SEED = 8
MAX_CANDIDATES = 40


class SeedArtist(BaseModel):
    name: str
    spotify_artist_id: str | None = None
    rank: int


class RankRequest(BaseModel):
    seed_artists: list[SeedArtist]
    known_artist_names: list[str]
    weights: Weights
    # Bounded: the backend runs one Spotify search per returned candidate.
    limit: int = Field(default=20, ge=1, le=100)
    # NL playlist generation only (recommendation-design.md §5) - absent for
    # plain Stage 6/7 recommendation-feed requests.
    preferences: PlaylistPreferences | None = None


class RankedCandidate(BaseModel):
    artist_name: str
    matched_seed_artist: str
    matched_tags: list[str]
    hop_distance: int
    content_similarity: float
    taste_match: float
    novelty_score: float
    popularity_score: float
    repetition_penalty: float
    recommendation_score: float
    confidence_score: float


class RankResponse(BaseModel):
    candidates: list[RankedCandidate]


async def generate_recommendations(request: RankRequest, client: LastFmClient | None = None) -> RankResponse:
    client = client or LastFmClient()
    seeds = sorted(request.seed_artists, key=lambda a: a.rank)[:MAX_SEED_ARTISTS]
    if not seeds:
        return RankResponse(candidates=[])

    known_lower = {n.lower() for n in request.known_artist_names}
    seed_weights_by_rank = reciprocal_rank_weights([s.rank for s in seeds])

    similar_lists = await asyncio.gather(*(client.get_similar_artists(s.name, SIMILAR_PER_SEED) for s in seeds))

    # candidate name (lowercased for dedup) -> (display name, hop_distance, matched_seed, seed_weight)
    candidates: dict[str, dict] = {}
    for seed, similar in zip(seeds, similar_lists):
        for sim in similar:
            key = sim.name.lower()
            if key in known_lower or key == seed.name.lower():
                continue
            if key not in candidates:
                candidates[key] = {
                    "name": sim.name,
                    "hop_distance": 1,
                    "matched_seed": seed.name,
                    "seed_weight": seed_weights_by_rank.get(seed.rank, 0.0),
                }
    candidate_names = list(candidates.keys())[:MAX_CANDIDATES]
    if not candidate_names:
        return RankResponse(candidates=[])

    seed_tags_task = asyncio.gather(*(client.get_top_tags(s.name) for s in seeds))
    candidate_tags_task = asyncio.gather(*(client.get_top_tags(candidates[n]["name"]) for n in candidate_names))
    candidate_listeners_task = asyncio.gather(
        *(client.get_listener_count(candidates[n]["name"]) for n in candidate_names)
    )
    seed_listeners_task = asyncio.gather(*(client.get_listener_count(s.name) for s in seeds))

    seed_tags_lists, candidate_tags_lists, candidate_listeners, seed_listeners = await asyncio.gather(
        seed_tags_task, candidate_tags_task, candidate_listeners_task, seed_listeners_task
    )

    # User tag preference distribution: each seed artist's tags, weighted by
    # that seed's reciprocal-rank weight (same construction as genre weighting
    # in the backend's TasteAnalysisService, Stage 5, for consistency).
    user_tag_weights: dict[str, float] = {}
    for seed, tags in zip(seeds, seed_tags_lists):
        seed_weight = seed_weights_by_rank.get(seed.rank, 0.0)
        total_count = sum(t.count for t in tags) or 1
        for tag in tags:
            user_tag_weights[tag.name] = user_tag_weights.get(tag.name, 0.0) + seed_weight * (tag.count / total_count)

    valid_seed_listeners = [c for c in seed_listeners if c]
    user_avg_listeners = sum(valid_seed_listeners) / len(valid_seed_listeners) if valid_seed_listeners else 0.0

    seed_embeddings = [
        embed_artist(s.name, [t.name for t in tags]) for s, tags in zip(seeds, seed_tags_lists)
    ]
    user_centroid = centroid(seed_embeddings)

    weights = request.weights
    preferences = request.preferences
    if preferences is not None:
        # §5: noveltyLevel/familiarityLevel directly override discoveryWeight
        # for this generation request - a direct substitution, not a
        # renormalization of the other weights (the design doc doesn't call
        # for one, and this stays a documented, simple choice).
        weights = dataclasses.replace(weights, discovery_weight=preferences.novelty_level)

    scored: list[dict] = []
    for name, tags, listeners in zip(candidate_names, candidate_tags_lists, candidate_listeners):
        info = candidates[name]
        candidate_tag_weights = {t.name: float(t.count) for t in tags}
        content_similarity = cosine_similarity(embed_artist(info["name"], [t.name for t in tags]), user_centroid)
        taste_match = weighted_tag_overlap(candidate_tag_weights, user_tag_weights)
        novelty = novelty_from_hop_distance(info["hop_distance"])
        popularity = popularity_score(listeners, user_avg_listeners)
        # Repetition penalty is 0 here by construction: candidates are deduped
        # one-per-artist already (including for NL playlist generation, Stage
        # 8 - a "playlist" here is still one track per distinct artist), so
        # there's nothing to penalize yet. It starts doing real work once a
        # batch can select multiple tracks from the same artist.
        repetition_penalty = 0.0
        score = hybrid_score(content_similarity, taste_match, novelty, popularity, repetition_penalty, weights)
        if preferences is not None:
            tag_names = [t.name for t in tags]
            score = max(0.0, min(1.0,
                score + genre_vocal_bonus(tag_names, preferences.genres, preferences.vocal_preference)))
        scored.append({
            "artist_name": info["name"],
            "matched_seed_artist": info["matched_seed"],
            "matched_tags": [t.name for t in tags],
            "hop_distance": info["hop_distance"],
            "content_similarity": content_similarity,
            "taste_match": taste_match,
            "novelty_score": novelty,
            "popularity_score": popularity,
            "repetition_penalty": repetition_penalty,
            "recommendation_score": score,
        })

    scored.sort(key=lambda c: c["recommendation_score"], reverse=True)
    top = scored[: request.limit]
    confidences = confidence_scores([c["recommendation_score"] for c in top])

    return RankResponse(candidates=[
        RankedCandidate(**c, confidence_score=conf) for c, conf in zip(top, confidences)
    ])
