import pytest

from app.lastfm_client import ArtistTag, SimilarArtist
from app.prompt_parser import PlaylistPreferences
from app.recommendations import RankRequest, SeedArtist, generate_recommendations
from app.scoring import Weights

WEIGHTS = Weights(
    similarity_weight=0.35, taste_weight=0.30, discovery_weight=0.15,
    popularity_weight=0.10, repetition_weight=0.10,
)


class FakeLastFmClient:
    """Duck-typed stand-in for LastFmClient - avoids mocking HTTP for
    orchestration-level tests; the HTTP layer itself is covered by
    test_lastfm_client.py."""

    def __init__(self, similar: dict, tags: dict, listeners: dict):
        self.similar = similar
        self.tags = tags
        self.listeners = listeners

    async def get_similar_artists(self, artist_name: str, limit: int = 10) -> list[SimilarArtist]:
        return self.similar.get(artist_name, [])

    async def get_top_tags(self, artist_name: str, limit: int = 5) -> list[ArtistTag]:
        return self.tags.get(artist_name, [])

    async def get_listener_count(self, artist_name: str) -> int | None:
        return self.listeners.get(artist_name)


def make_request(known_names=None) -> RankRequest:
    return RankRequest(
        seed_artists=[
            SeedArtist(name="Seed One", spotify_artist_id="s1", rank=1),
            SeedArtist(name="Seed Two", spotify_artist_id="s2", rank=2),
        ],
        known_artist_names=known_names or ["Seed One", "Seed Two"],
        weights=WEIGHTS,
        limit=10,
    )


@pytest.fixture
def fake_client():
    return FakeLastFmClient(
        similar={
            "Seed One": [SimilarArtist(name="Candidate A", match=0.9), SimilarArtist(name="Candidate B", match=0.7)],
            "Seed Two": [SimilarArtist(name="Candidate B", match=0.8), SimilarArtist(name="Candidate C", match=0.6)],
        },
        tags={
            "Seed One": [ArtistTag(name="pop", count=100)],
            "Seed Two": [ArtistTag(name="rock", count=100)],
            "Candidate A": [ArtistTag(name="pop", count=90)],
            "Candidate B": [ArtistTag(name="pop", count=50), ArtistTag(name="rock", count=50)],
            "Candidate C": [ArtistTag(name="rock", count=80)],
        },
        listeners={
            "Seed One": 100_000, "Seed Two": 100_000,
            "Candidate A": 100_000, "Candidate B": 100_000, "Candidate C": 100_000,
        },
    )


async def test_generate_recommendations_returns_deduped_candidates(fake_client):
    response = await generate_recommendations(make_request(), client=fake_client)

    names = [c.artist_name for c in response.candidates]
    assert "Candidate A" in names
    assert "Candidate B" in names
    assert "Candidate C" in names
    assert len(names) == len(set(names))  # Candidate B (seen from both seeds) isn't duplicated


async def test_generate_recommendations_excludes_known_artists(fake_client):
    fake_client.similar["Seed One"].append(SimilarArtist(name="Seed Two", match=0.5))

    response = await generate_recommendations(make_request(), client=fake_client)

    names = [c.artist_name for c in response.candidates]
    assert "Seed Two" not in names  # it's a known artist, not a novel candidate


async def test_generate_recommendations_sorted_by_score_descending(fake_client):
    response = await generate_recommendations(make_request(), client=fake_client)

    scores = [c.recommendation_score for c in response.candidates]
    assert scores == sorted(scores, reverse=True)


async def test_generate_recommendations_respects_limit(fake_client):
    request = make_request()
    request.limit = 2

    response = await generate_recommendations(request, client=fake_client)

    assert len(response.candidates) == 2


async def test_generate_recommendations_hop_distance_is_one_for_direct_similar_artists(fake_client):
    response = await generate_recommendations(make_request(), client=fake_client)

    assert all(c.hop_distance == 1 for c in response.candidates)


async def test_generate_recommendations_no_seed_artists_returns_empty():
    request = RankRequest(seed_artists=[], known_artist_names=[], weights=WEIGHTS, limit=10)

    response = await generate_recommendations(request, client=FakeLastFmClient({}, {}, {}))

    assert response.candidates == []


async def test_generate_recommendations_all_candidates_known_returns_empty(fake_client):
    request = make_request(known_names=["Seed One", "Seed Two", "Candidate A", "Candidate B", "Candidate C"])

    response = await generate_recommendations(request, client=fake_client)

    assert response.candidates == []


async def test_generate_recommendations_preferences_override_discovery_weight(fake_client):
    plain = await generate_recommendations(make_request(), client=fake_client)
    plain_by_name = {c.artist_name: c for c in plain.candidates}

    request = make_request()
    request.preferences = PlaylistPreferences(novelty_level=0.9)
    with_prefs = await generate_recommendations(request, client=fake_client)
    prefs_by_name = {c.artist_name: c for c in with_prefs.candidates}

    # Same novelty_score per candidate either way (hop_distance-driven), but the
    # weight applied to it in the final score changes from 0.15 (default) to 0.9.
    for name in plain_by_name:
        assert plain_by_name[name].novelty_score == prefs_by_name[name].novelty_score
        assert prefs_by_name[name].recommendation_score != plain_by_name[name].recommendation_score


async def test_generate_recommendations_preferences_apply_genre_bonus(fake_client):
    request = make_request()
    # novelty_level pinned to the default discovery_weight (0.15) so this test
    # isolates the genre bonus - novelty_level always overrides discoveryWeight
    # too (see test_generate_recommendations_preferences_override_discovery_weight).
    request.preferences = PlaylistPreferences(genres=["rock"], novelty_level=0.15)

    response = await generate_recommendations(request, client=fake_client)

    plain = await generate_recommendations(make_request(), client=fake_client)
    plain_by_name = {c.artist_name: c for c in plain.candidates}
    prefs_by_name = {c.artist_name: c for c in response.candidates}

    # Candidate C is tagged "rock" only - should get the +0.1 genre bonus:
    assert prefs_by_name["Candidate C"].recommendation_score == pytest.approx(
        min(1.0, plain_by_name["Candidate C"].recommendation_score + 0.1))
    # Candidate A is tagged "pop" only - no rock match, no bonus:
    assert prefs_by_name["Candidate A"].recommendation_score == pytest.approx(
        plain_by_name["Candidate A"].recommendation_score)
