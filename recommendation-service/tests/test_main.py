"""Route-level wiring tests for app/main.py.

Every other test in this suite calls the underlying functions
(generate_recommendations, parse_prompt, etc.) directly - none of them go
through FastAPI's routing/request-validation/response-serialization layer, so
a route could be missing, mis-decorated, or mis-typed without any test
catching it. These tests exercise the real HTTP routes via TestClient.

Two of the five routes (rank, playlists/analyze) are exercised with inputs
that hit their documented empty-input short-circuit, so no real Last.fm call
happens - deterministic without mocking. The other two (explanations/generate,
prompt/parse) touch Ollama, which both degrades gracefully to None/lexicon-
fallback when unreachable (see OllamaClient/prompt_parser docstrings) - these
assert response shape rather than exact content, since the actual value
legitimately depends on whether Ollama happens to be running locally.
"""

from fastapi.testclient import TestClient

from app.main import app

client = TestClient(app)


def test_health_returns_up_status():
    response = client.get("/health")

    assert response.status_code == 200
    body = response.json()
    assert body["status"] == "UP"
    assert "service" in body


def test_rank_recommendations_route_with_no_seed_artists_returns_empty_candidates():
    response = client.post("/recommendations/rank", json={
        "seed_artists": [],
        "known_artist_names": [],
        "weights": {
            "similarity_weight": 0.35, "taste_weight": 0.30, "discovery_weight": 0.15,
            "popularity_weight": 0.10, "repetition_weight": 0.10,
        },
        "limit": 20,
    })

    assert response.status_code == 200
    assert response.json() == {"candidates": []}


def test_rank_recommendations_route_rejects_malformed_body():
    response = client.post("/recommendations/rank", json={"seed_artists": "not-a-list"})

    assert response.status_code == 422


def test_analyze_playlist_route_with_no_tracks_returns_the_empty_playlist_shortcircuit():
    response = client.post("/playlists/analyze", json={"tracks": []})

    assert response.status_code == 200
    body = response.json()
    assert body["genre_consistency"] is None
    assert body["genre_consistency_note"] == "Playlist is empty."
    assert body["top_genres"] == []
    assert body["near_duplicate_pairs"] == []


def test_generate_explanation_route_returns_a_well_shaped_response_regardless_of_ollama_availability():
    response = client.post("/explanations/generate", json={
        "artist_name": "Test Artist",
        "matched_seed_artist": "Seed Artist",
        "matched_tags": ["indie", "dream pop"],
        "novelty_score": 0.4,
    })

    assert response.status_code == 200
    body = response.json()
    assert "explanation" in body
    assert body["explanation"] is None or isinstance(body["explanation"], str)


def test_parse_prompt_route_returns_a_well_shaped_preferences_response():
    response = client.post("/prompt/parse", json={"prompt": "upbeat workout music for the gym"})

    assert response.status_code == 200
    body = response.json()
    assert set(["mood", "energy", "genres", "vocal_preference", "novelty_level", "familiarity_level"]) <= set(body.keys())
    assert isinstance(body["genres"], list)
    assert 0.0 <= body["novelty_level"] <= 1.0


def test_rank_recommendations_route_rejects_out_of_range_limit():
    # Negative limits used to slice candidates off the end; huge ones meant one
    # Spotify search per candidate in the backend.
    body = {
        "seed_artists": [],
        "known_artist_names": [],
        "weights": {
            "similarity_weight": 0.35, "taste_weight": 0.30, "discovery_weight": 0.15,
            "popularity_weight": 0.10, "repetition_weight": 0.10,
        },
    }
    for limit in (-1, 0, 100000):
        response = client.post("/recommendations/rank", json={**body, "limit": limit})
        assert response.status_code == 422, limit


def test_parse_prompt_route_rejects_empty_and_oversized_prompts():
    assert client.post("/prompt/parse", json={"prompt": ""}).status_code == 422
    assert client.post("/prompt/parse", json={"prompt": "x" * 1001}).status_code == 422
