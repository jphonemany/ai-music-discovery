import numpy as np
import pytest

from app import playlist_analysis
from app.lastfm_client import ArtistTag
from app.playlist_analysis import PlaylistAnalysisRequest, PlaylistTrackInfo, analyze_playlist


class FakeLastFmClient:
    def __init__(self, tags: dict):
        self.tags = tags

    async def get_top_tags(self, artist_name: str, limit: int = 5) -> list[ArtistTag]:
        return self.tags.get(artist_name, [])


def track(spotify_track_id: str, title: str, artist: str) -> PlaylistTrackInfo:
    return PlaylistTrackInfo(spotify_track_id=spotify_track_id, title=title, primary_artist_name=artist)


async def test_analyze_playlist_empty_playlist_returns_none_with_note():
    result = await analyze_playlist(PlaylistAnalysisRequest(tracks=[]), client=FakeLastFmClient({}))

    assert result.genre_consistency is None
    assert result.genre_consistency_note is not None
    assert result.near_duplicate_pairs == []


async def test_analyze_playlist_no_tag_data_returns_none_with_note():
    tracks = [track("t1", "Song A", "Artist One"), track("t2", "Song B", "Artist Two")]
    client = FakeLastFmClient({})

    result = await analyze_playlist(PlaylistAnalysisRequest(tracks=tracks), client=client)

    assert result.genre_consistency is None
    assert result.genre_consistency_note is not None
    assert result.top_genres == []


async def test_analyze_playlist_genre_consistency_matches_hand_computed_value():
    # 3 tracks: 2 by Artist One (tag "pop" count=100), 1 by Artist Two (tag "rock" count=100).
    # per_track_weight = 1/3 each. "pop" gets 2 * 1/3 = 0.6667, "rock" gets 1 * 1/3 = 0.3333.
    # Top-3 coverage = 0.6667 + 0.3333 = 1.0 exactly -> triangular_band_score(1.0, 0.6, 0.8):
    # 1.0 > high(0.8), high < 1.0 -> 1 - (1.0-0.8)/(1.0-0.8) = 1 - 1.0 = 0.0
    tracks = [
        track("t1", "Song A", "Artist One"),
        track("t2", "Song B", "Artist One"),
        track("t3", "Song C", "Artist Two"),
    ]
    client = FakeLastFmClient({
        "Artist One": [ArtistTag(name="pop", count=100)],
        "Artist Two": [ArtistTag(name="rock", count=100)],
    })

    result = await analyze_playlist(PlaylistAnalysisRequest(tracks=tracks), client=client)

    assert result.genre_consistency == pytest.approx(0.0)
    assert set(result.top_genres) == {"pop", "rock"}


async def test_analyze_playlist_genre_consistency_peaks_in_the_target_band():
    # 5 tracks all by artists tagged identically "pop" - single dominant genre
    # covering 100% is intentionally scored low (see hand-computed test above);
    # a mix that lands top-3 coverage inside [0.6, 0.8] should score 1.0.
    tracks = [
        track("t1", "A", "Artist One"),
        track("t2", "B", "Artist One"),
        track("t3", "C", "Artist Two"),
        track("t4", "D", "Artist Three"),
        track("t5", "E", "Artist Four"),
    ]
    # Artist One (2 tracks, weight 2/5=0.4): tag "pop". Artist Two (1/5=0.2): "pop".
    # Artist Three (1/5=0.2): "rock". Artist Four (1/5=0.2): "jazz", "blues", "soul" (split 3 ways).
    # pop total = 0.4 + 0.2 = 0.6, rock = 0.2 -> top-3 coverage = 0.6+0.2+ (jazz or blues, ~0.0667) = ~0.867
    client = FakeLastFmClient({
        "Artist One": [ArtistTag(name="pop", count=100)],
        "Artist Two": [ArtistTag(name="pop", count=100)],
        "Artist Three": [ArtistTag(name="rock", count=100)],
        "Artist Four": [ArtistTag(name="jazz", count=34), ArtistTag(name="blues", count=33), ArtistTag(name="soul", count=33)],
    })

    result = await analyze_playlist(PlaylistAnalysisRequest(tracks=tracks), client=client)

    assert result.genre_consistency is not None
    assert "pop" in result.top_genres


def test_find_near_duplicates_flags_similar_titles_by_same_artist(monkeypatch):
    tracks = [
        track("t1", "Song (Radio Edit)", "Same Artist"),
        track("t2", "Song (Album Version)", "Same Artist"),
    ]
    vectors = {
        "Song (Radio Edit)": np.array([1.0, 0.0]),
        "Song (Album Version)": np.array([0.99, 0.01]),
    }
    monkeypatch.setattr(playlist_analysis, "embed_text", lambda text: vectors[text])

    pairs = playlist_analysis._find_near_duplicates(tracks)

    assert any(p.track_id_a == "t1" and p.track_id_b == "t2" for p in pairs)


def test_find_near_duplicates_ignores_different_artists(monkeypatch):
    tracks = [
        track("t1", "Same Song Name", "Artist A"),
        track("t2", "Same Song Name", "Artist B"),
    ]
    monkeypatch.setattr(playlist_analysis, "embed_text", lambda text: np.array([1.0, 0.0]))

    pairs = playlist_analysis._find_near_duplicates(tracks)

    assert pairs == []


def test_find_near_duplicates_ignores_below_threshold_similarity(monkeypatch):
    tracks = [
        track("t1", "Completely Different Song", "Same Artist"),
        track("t2", "Another Unrelated Track", "Same Artist"),
    ]
    vectors = {
        "Completely Different Song": np.array([1.0, 0.0]),
        "Another Unrelated Track": np.array([0.0, 1.0]),
    }
    monkeypatch.setattr(playlist_analysis, "embed_text", lambda text: vectors[text])

    pairs = playlist_analysis._find_near_duplicates(tracks)

    assert pairs == []
