"""Playlist health analysis (recommendation-design.md §8).

Owns the two components that genuinely need external signals: genre
consistency (Last.fm tags + triangular-band scoring) and near-duplicate
detection (embedding cosine similarity within the same artist). Everything
else in the health-score formula (artist-repetition HHI, popularity balance,
exact duplicates, discovery balance) is pure math over data the backend
already has, so it stays there - see docs/roadmap.md Stage 10 notes for the
full split and why.
"""

import asyncio
import itertools
import logging

from pydantic import BaseModel

from app.embeddings import cosine_similarity, embed_text
from app.lastfm_client import LastFmClient
from app.scoring import triangular_band_score

logger = logging.getLogger(__name__)

# Top N tags whose combined weight is checked against the target coverage
# band - matches the "top 2-3 most frequent genre/tag terms" precedent
# already used for cluster labeling (recommendation-design.md §6).
TOP_TAG_COUNT = 3
GENRE_CONSISTENCY_BAND = (0.6, 0.8)
NEAR_DUPLICATE_THRESHOLD = 0.97


class PlaylistTrackInfo(BaseModel):
    spotify_track_id: str
    title: str
    primary_artist_name: str


class PlaylistAnalysisRequest(BaseModel):
    tracks: list[PlaylistTrackInfo]


class NearDuplicatePair(BaseModel):
    track_id_a: str
    track_id_b: str


class PlaylistAnalysisResponse(BaseModel):
    genre_consistency: float | None
    genre_consistency_note: str | None
    top_genres: list[str]
    near_duplicate_pairs: list[NearDuplicatePair]


async def analyze_playlist(
    request: PlaylistAnalysisRequest, client: LastFmClient | None = None
) -> PlaylistAnalysisResponse:
    client = client or LastFmClient()
    tracks = request.tracks

    if not tracks:
        return PlaylistAnalysisResponse(
            genre_consistency=None, genre_consistency_note="Playlist is empty.",
            top_genres=[], near_duplicate_pairs=[])

    artist_names = sorted({t.primary_artist_name for t in tracks})
    tags_lists = await asyncio.gather(*(client.get_top_tags(name) for name in artist_names))
    tags_by_artist = dict(zip(artist_names, tags_lists))

    genre_consistency, genre_note, top_genres = _score_genre_consistency(tracks, tags_by_artist)
    near_duplicate_pairs = _find_near_duplicates(tracks)

    return PlaylistAnalysisResponse(
        genre_consistency=genre_consistency,
        genre_consistency_note=genre_note,
        top_genres=top_genres,
        near_duplicate_pairs=near_duplicate_pairs,
    )


def _score_genre_consistency(
    tracks: list[PlaylistTrackInfo], tags_by_artist: dict
) -> tuple[float | None, str | None, list[str]]:
    if not any(tags_by_artist.values()):
        return None, "No Last.fm tag data available for the artists in this playlist.", []

    total_tracks = len(tracks)
    tag_weight: dict[str, float] = {}
    for track in tracks:
        tags = tags_by_artist.get(track.primary_artist_name, [])
        if not tags:
            continue
        per_track_weight = 1.0 / total_tracks
        # Weight each tag by Last.fm's own relevance count, not equally - a
        # dominant tag (count=100) shouldn't count the same as an incidental
        # one (count=5) just because both are present, same treatment as
        # user_tag_weights in recommendations.py.
        total_count = sum(t.count for t in tags) or 1
        for tag in tags:
            tag_weight[tag.name] = tag_weight.get(tag.name, 0.0) + per_track_weight * (tag.count / total_count)

    if not tag_weight:
        return None, "No Last.fm tag data available for the artists in this playlist.", []

    ranked = sorted(tag_weight.items(), key=lambda item: item[1], reverse=True)
    top_genres = [name for name, _ in ranked[:TOP_TAG_COUNT]]
    coverage = sum(weight for _, weight in ranked[:TOP_TAG_COUNT])
    low, high = GENRE_CONSISTENCY_BAND
    score = triangular_band_score(coverage, low, high)
    return score, None, top_genres


def _find_near_duplicates(tracks: list[PlaylistTrackInfo]) -> list[NearDuplicatePair]:
    pairs: list[NearDuplicatePair] = []
    by_artist: dict[str, list[PlaylistTrackInfo]] = {}
    for track in tracks:
        by_artist.setdefault(track.primary_artist_name, []).append(track)

    for artist_tracks in by_artist.values():
        if len(artist_tracks) < 2:
            continue
        embeddings = {t.spotify_track_id: embed_text(t.title) for t in artist_tracks}
        for a, b in itertools.combinations(artist_tracks, 2):
            if a.spotify_track_id == b.spotify_track_id:
                continue
            similarity = cosine_similarity(embeddings[a.spotify_track_id], embeddings[b.spotify_track_id])
            if similarity > NEAR_DUPLICATE_THRESHOLD:
                pairs.append(NearDuplicatePair(track_id_a=a.spotify_track_id, track_id_b=b.spotify_track_id))
    return pairs
