"""Last.fm API client - the primary similarity/genre-tag signal source.

Replaces Spotify's related-artists (deprecated) and genres/popularity fields
(deprecated, and confirmed empty in practice as of Stage 5 - see
docs/spotify-api-assessment.md). Last.fm has no official Python SDK; this is
a thin httpx wrapper over the plain REST API.
"""

import asyncio
import logging
import time
from dataclasses import dataclass

import httpx

from app.config import settings

logger = logging.getLogger(__name__)

BASE_URL = "https://ws.audioscrobbler.com/2.0/"

# Last.fm has no hard published rate limit for this call volume, but a
# generous informal guideline is ~5 req/s per key - bounding concurrency
# keeps us well under that without needing real rate-limit-response handling
# (see docs/roadmap.md Stage 6 notes for why this is a deliberate, documented
# simplification rather than the full retry/backoff treatment SpotifyApiClient
# has for actual observed 429s).
_CONCURRENCY_LIMIT = 5

# Cached (Stage 13): an artist's similar-artists/top-tags/listener-count
# barely change day to day, and every recommendation-generation or
# playlist-analysis call re-fetches all of this from scratch with no reuse
# across requests. A day-long TTL matches "artist/track metadata" in
# requirements.md's Performance NFR. Keyed and shared at the class level
# (not per-instance) since a fresh LastFmClient() is constructed per request
# (see recommendations.py/playlist_analysis.py) - an instance-level cache
# would never be reused across requests.
_CACHE_TTL_SECONDS = 24 * 60 * 60


@dataclass(frozen=True)
class SimilarArtist:
    name: str
    match: float  # 0-1 similarity, as returned by Last.fm


@dataclass(frozen=True)
class ArtistTag:
    name: str
    count: int  # 0-100 relative weight, as returned by Last.fm


_CACHE_MISS = object()


class LastFmClient:
    # Class-level (not instance-level) so it's shared across the fresh
    # LastFmClient() each request constructs. Value shape: (expires_at, value).
    _cache: dict[tuple, tuple[float, object]] = {}

    def __init__(self, api_key: str | None = None):
        self.api_key = api_key if api_key is not None else settings.lastfm_api_key
        self._semaphore = asyncio.Semaphore(_CONCURRENCY_LIMIT)

    def _cache_get(self, key: tuple):
        """Returns _CACHE_MISS (not None) when absent/expired, so a
        legitimately-cached None (e.g. an artist with no listener count) is
        distinguishable from "never fetched"."""
        entry = self._cache.get(key)
        if entry is None:
            return _CACHE_MISS
        expires_at, value = entry
        if expires_at < time.monotonic():
            del self._cache[key]
            return _CACHE_MISS
        return value

    def _cache_set(self, key: tuple, value: object) -> None:
        self._cache[key] = (time.monotonic() + _CACHE_TTL_SECONDS, value)

    async def get_similar_artists(self, artist_name: str, limit: int = 10) -> list[SimilarArtist]:
        cache_key = ("similar", artist_name, limit)
        cached = self._cache_get(cache_key)
        if cached is not _CACHE_MISS:
            return cached

        data = await self._call("artist.getsimilar", {"artist": artist_name, "limit": str(limit)})
        result = []
        if data is not None:
            raw = data.get("similarartists", {}).get("artist", [])
            for item in raw:
                try:
                    result.append(SimilarArtist(name=item["name"], match=float(item.get("match", 0))))
                except (KeyError, ValueError, TypeError):
                    continue
        self._cache_set(cache_key, result)
        return result

    async def get_top_tags(self, artist_name: str, limit: int = 5) -> list[ArtistTag]:
        cache_key = ("tags", artist_name, limit)
        cached = self._cache_get(cache_key)
        if cached is not _CACHE_MISS:
            return cached

        data = await self._call("artist.gettoptags", {"artist": artist_name})
        result = []
        if data is not None:
            raw = data.get("toptags", {}).get("tag", [])
            for item in raw[:limit]:
                try:
                    result.append(ArtistTag(name=item["name"].lower(), count=int(item.get("count", 0))))
                except (KeyError, ValueError, TypeError):
                    continue
        self._cache_set(cache_key, result)
        return result

    async def get_listener_count(self, artist_name: str) -> int | None:
        cache_key = ("listeners", artist_name)
        cached = self._cache_get(cache_key)
        if cached is not _CACHE_MISS:
            return cached

        data = await self._call("artist.getinfo", {"artist": artist_name})
        result = None
        if data is not None:
            try:
                result = int(data["artist"]["stats"]["listeners"])
            except (KeyError, ValueError, TypeError):
                result = None
        self._cache_set(cache_key, result)
        return result

    async def _call(self, method: str, params: dict) -> dict | None:
        query = {"method": method, "api_key": self.api_key, "format": "json", **params}
        async with self._semaphore:
            try:
                async with httpx.AsyncClient(timeout=10.0) as client:
                    response = await client.get(BASE_URL, params=query)
                response.raise_for_status()
                body = response.json()
                if "error" in body:
                    # Last.fm returns HTTP 200 with an {"error": ..., "message": ...}
                    # body for e.g. "artist not found" - not an exception, just no data.
                    logger.info("Last.fm %s returned error for %s: %s", method, params, body.get("message"))
                    return None
                return body
            except httpx.HTTPError as e:
                logger.warning("Last.fm %s request failed for %s: %s", method, params, e)
                return None
