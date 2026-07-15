import httpx
import pytest

from app.lastfm_client import LastFmClient


@pytest.fixture
def client():
    return LastFmClient(api_key="test-key")


@pytest.fixture(autouse=True)
def clear_lastfm_cache():
    # Stage 13 added a class-level (cross-instance, cross-request) TTL cache
    # to LastFmClient - without this, tests that reuse the same artist name
    # with different mocked responses (e.g. "Seed Artist" below) would leak
    # results between tests since the cache isn't request-scoped.
    LastFmClient._cache.clear()
    yield
    LastFmClient._cache.clear()


async def test_get_similar_artists_parses_response(httpx_mock):
    httpx_mock.add_response(json={
        "similarartists": {
            "artist": [
                {"name": "Artist A", "match": "0.9"},
                {"name": "Artist B", "match": "0.5"},
            ]
        }
    })

    result = await LastFmClient(api_key="test-key").get_similar_artists("Seed Artist")

    assert len(result) == 2
    assert result[0].name == "Artist A"
    assert result[0].match == pytest.approx(0.9)


async def test_get_similar_artists_returns_empty_on_lastfm_error(httpx_mock):
    httpx_mock.add_response(json={"error": 6, "message": "Artist not found"})

    result = await LastFmClient(api_key="test-key").get_similar_artists("Nonexistent Artist")

    assert result == []


async def test_get_similar_artists_returns_empty_on_http_error(httpx_mock):
    httpx_mock.add_response(status_code=500)

    result = await LastFmClient(api_key="test-key").get_similar_artists("Seed Artist")

    assert result == []


async def test_get_top_tags_parses_and_lowercases(httpx_mock):
    httpx_mock.add_response(json={
        "toptags": {"tag": [{"name": "J-Pop", "count": "100"}, {"name": "Rock", "count": "40"}]}
    })

    result = await LastFmClient(api_key="test-key").get_top_tags("Some Artist")

    assert result[0].name == "j-pop"
    assert result[0].count == 100


async def test_get_top_tags_respects_limit(httpx_mock):
    httpx_mock.add_response(json={
        "toptags": {"tag": [{"name": f"tag{i}", "count": "10"} for i in range(10)]}
    })

    result = await LastFmClient(api_key="test-key").get_top_tags("Some Artist", limit=3)

    assert len(result) == 3


async def test_get_listener_count_parses_stats(httpx_mock):
    httpx_mock.add_response(json={"artist": {"stats": {"listeners": "196440", "plays": "1599101"}}})

    result = await LastFmClient(api_key="test-key").get_listener_count("Some Artist")

    assert result == 196440


async def test_get_listener_count_returns_none_when_missing(httpx_mock):
    httpx_mock.add_response(json={"artist": {}})

    result = await LastFmClient(api_key="test-key").get_listener_count("Some Artist")

    assert result is None


async def test_get_similar_artists_second_call_for_the_same_artist_is_served_from_cache_not_a_new_request(httpx_mock):
    httpx_mock.add_response(json={
        "similarartists": {"artist": [{"name": "Artist A", "match": "0.9"}]}
    })

    first = await LastFmClient(api_key="test-key").get_similar_artists("Cached Artist")
    # A fresh LastFmClient instance, same as every real request constructs -
    # the cache must be shared at the class level, not per-instance, for this
    # to actually help. Only one httpx_mock response was registered above, so
    # a second real HTTP call here would fail the test with "no response registered".
    second = await LastFmClient(api_key="test-key").get_similar_artists("Cached Artist")

    assert first == second
    assert len(first) == 1


async def test_get_listener_count_caches_a_legitimate_none_result_too(httpx_mock):
    httpx_mock.add_response(json={"artist": {}})

    first = await LastFmClient(api_key="test-key").get_listener_count("No Stats Artist")
    second = await LastFmClient(api_key="test-key").get_listener_count("No Stats Artist")

    assert first is None
    assert second is None
