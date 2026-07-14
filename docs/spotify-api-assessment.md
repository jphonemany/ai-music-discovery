# Spotify Web API Assessment

Verified 2026-07-12 against developer.spotify.com (live docs), not from training memory alone. Re-verify against the Spotify Developer Dashboard for your app before Stage 3, since Spotify changes this without notice.

## 1. Endpoint availability (verified)

| Endpoint | Status | Notes |
|---|---|---|
| `GET /v1/recommendations` | **Deprecated** | Confirmed via live docs. Do not build the recommendation engine on top of this. |
| `GET /v1/audio-features/{id}` | **Deprecated** | Confirmed. Danceability/energy/valence/tempo/acousticness are not usable as inputs. |
| `GET /v1/audio-analysis/{id}` | Deprecated (same Nov 2024 policy batch as the two above; not independently re-verified this session — confirm before relying on it) | Not used in this design regardless. |
| `GET /v1/artists/{id}/related-artists` | **Deprecated** | Confirmed. Response even marks `genres`, `popularity`, `followers` fields as deprecated within that payload. |
| `GET /v1/artists/{id}` (and the `genres`/`popularity` fields wherever they appear, incl. on `/me/top/artists` and track objects) | Available, individually marked **Deprecated** in the schema, and **confirmed empty in practice as of Stage 5** | Not a someday-future removal — verified against a real account: all 50 of a user's top artists came back with zero genre data, and all 50 top tracks with zero popularity data, from the still-working `/me/top/artists`/`/me/top/tracks` endpoints. The request succeeds; the deprecated fields are just consistently blank. This makes Last.fm-based genre/mood tagging (already planned as the "primary" signal, not just a preference) load-bearing, not optional, for genre diversity and exploration-index scoring — see `docs/recommendation-design.md` §7 and `docs/roadmap.md` Stage 5 notes. |
| `GET /v1/artists?ids=...` (Get Several Artists, batch) | **Deprecated, and actively blocked (403)** | Confirmed both in live docs (marked "Deprecated") and empirically during Stage 4 against a real account: every call 403'd. This is a materially different finding from the single-artist endpoint above — deprecated-but-still-working (`/v1/artists/{id}`) is not the same as deprecated-and-blocked (`/v1/artists?ids=`). The app degrades gracefully when this happens (skips genre backfill for tracks-only-seen artists) rather than failing; see `docs/roadmap.md` Stage 4 notes. Don't rely on this endpoint. |
| `GET /v1/artists/{id}/top-tracks` (Get Artist's Top Tracks) | **Deprecated** | Confirmed during Stage 6. Needed to resolve a Last.fm-recommended artist name to an actual playable Spotify track; since this endpoint is deprecated, `SpotifyApiClient.searchTrackByArtist` uses `/search?q=artist:"{name}"&type=track&limit=1` instead (confirmed not deprecated, works live). |
| `GET /v1/me` , `/me/top/artists`, `/me/top/tracks`, `/me/player/recently-played`, `/me/tracks` (saved), `/me/playlists`, playlist CRUD, `/search` | Available, no deprecation notice found; **confirmed working live** against a real account in Stage 4 (top-artists/top-tracks/recently-played/playlists all returned real data) | Core of the app's data ingestion. |
| `POST /v1/users/{user_id}/playlists` (Create Playlist, old path) | **Deprecated** | Confirmed during Stage 9. The current endpoint is `POST /v1/me/playlists` (same request body: `name` required, `description`/`public`/`collaborative` optional) — no need to know or look up the user's Spotify user ID at all. |
| `POST /v1/playlists/{playlist_id}/tracks` (Add Items to Playlist, old path) | **Deprecated** | Confirmed during Stage 9. The current endpoint is `POST /v1/playlists/{playlist_id}/items` (same body: `{"uris": [...]}`, same `{"snapshot_id": "..."}` response) - easy to miss since both the old and new paths look plausible and neither 404s during casual testing; verify the exact path against live docs, don't assume from memory or older tutorials. |
| Featured Playlists / Category Playlists | Deprecated as of the Nov 2024 policy change (per Spotify's public changelog; not re-fetched this session) | Not used in this design. |
| 30-second `preview_url` on tracks | Available but frequently `null` due to licensing | Treat as optional UI enhancement, never a dependency. |
| Authorization flows | Implicit Grant is marked **Deprecated** | Use Authorization Code with PKCE (already the plan). |

**Practical consequence:** there is no Spotify-provided audio-feature vector, no Spotify-provided "similar artists," and no Spotify-provided recommendation candidates. Every similarity/recommendation/clustering signal in this project has to be built from metadata Spotify *does* still expose (genres, popularity, co-occurrence in the user's own library) plus external sources. This is actually a better portfolio story — it's a real recommender, not a wrapper around Spotify's algorithm — but it changes the ML design materially from a "typical" Spotify project tutorial you may find online, most of which assume `audio-features` still works.

## 2. Historical listening data — real limitation

- `/me/player/recently-played` returns at most the **last 50 tracks**, no deeper pagination. It is not a listening history API.
- There is no API to pull a user's full historical streaming history. Spotify's only source for that is the manual "Extended Streaming History" data export a user requests from their own privacy settings page (a downloadable JSON/ZIP, delivered days later, outside any API). This project will **not** depend on that export; it's noted as a possible optional/manual import path in a later stage, not core functionality.
- Consequence: `listening_events` in the data model is **not** a full history table. It's a table of periodic snapshots built by polling `recently-played` + `top/artists` + `top/tracks` (across `short_term`/`medium_term`/`long_term`) on a schedule, deduplicated. Real listening-pattern analysis only gets more accurate the longer the app is used — this must be stated plainly in the UI ("your data improves over time") rather than implying day-one completeness.

## 3. Fallback data sources — verified status

| Source | Status | Role in this project |
|---|---|---|
| Last.fm API | Active, free API key | Primary source of mood/style **tags** (`track.getTopTags`, `artist.getTopTags`) and artist similarity (`artist.getSimilar`) — the direct replacement for Spotify's deprecated related-artists/audio-features. |
| MusicBrainz API | Active, free, rate-limited (1 req/sec, requires a descriptive User-Agent) | Canonical entity resolution (artist/recording MBIDs) and relationship data (remix-of, member-of, etc.). Not a similarity engine by itself. |
| AcousticBrainz | **Effectively defunct** — the project stopped accepting new submissions and its live API is not operating; only a static historical dataset dump exists. The original spec listed this as a fallback; it is **not usable as a live API** and is dropped from the design. If low-level audio-derived features are ever needed, this would require a static offline dataset join, out of scope for this project. | Not used. |
| ChromaDB (local vector store) | Active, self-hosted | Stores sentence-transformer embeddings of artist/genre/tag/description text for semantic search (used by the natural-language playlist generator and "similar but calmer" style requests). |
| Sentence-Transformers (e.g. `all-MiniLM-L6-v2`) | Active, free, local | Generates the embeddings above. Runs in the Python service, no external API call. |
| Ollama (local LLM) | Active, free, local, optional | Turns structured recommendation evidence into natural-language explanations, and assists parsing free-text playlist prompts into structured preferences. The app must remain fully functional with Ollama absent (template-based explanations, lexicon-based prompt parsing as fallback) per the "no paid API required" constraint. |

## 4. Compliance note — read before building

Spotify's [Developer Policy](https://developer.spotify.com/policy), Section III, verified live 2026-07-12, states:

> "Do not use the Spotify Platform or any Spotify Content to train a machine learning or AI model or otherwise ingest Spotify Content into a machine learning or AI model."

> "Do not analyze the Spotify Content or the Spotify Service for any purpose, including without limitation, creating new or derived listenership metrics, benchmarking, functionality, usage statistics, user metrics, or building profiles of users..."

Taken literally, this text has no stated exception for personal, non-commercial, Development-Mode use — and this project's taste-profile scoring, clustering, and embeddings are exactly "derived metrics" / "user profiles." In practice, a very large number of public "taste analyzer" projects operate this way in Development Mode, and Spotify's own `top-artists`/`top-tracks`/`recently-played` endpoints exist specifically to enable personalization features in third-party apps. Enforcement has historically targeted bulk scraping, ad-profiling, and generative-model training on catalog content — not a single developer's revocable personal dashboard.

**Decision for this project (confirmed with the project owner):** proceed with the full design, but:
- Keep the Spotify app in **Development Mode** (≤25 explicitly authorized users), never request Extended Quota / public distribution without re-reading this policy first.
- Document prominently in the README and in-app privacy notice that this is a personal portfolio/demo project, not a distributed product, data stays local to the user's own deployment, and access is revocable at any time via Spotify's account settings.
- Never resell, publish in aggregate, or expose derived per-user profiles about anyone other than the authenticated user themselves.
- This is not legal advice; if this project is ever taken beyond a personal portfolio piece (e.g. multi-tenant SaaS), Spotify's policy needs a fresh, current read and likely direct contact with Spotify's developer platform team.

## 5. OAuth scopes required (verified names)

Only requesting what's actually used:

| Scope | Used for |
|---|---|
| `user-read-private` | Subscription/account type on profile |
| `user-read-email` | Display account email (optional, not required for core features) |
| `user-top-read` | Top artists/tracks (taste profile input) |
| `user-read-recently-played` | Recently played (taste profile input, familiarity scoring) |
| `user-library-read` | Saved tracks |
| `playlist-read-private` | User's own private playlists (analyzer) |
| `playlist-read-collaborative` | Collaborative playlists (analyzer) |
| `playlist-modify-public` | Save generated playlists (public) |
| `playlist-modify-private` | Save generated playlists (private) |

Not requested: any player-control scopes (`streaming`, `user-modify-playback-state`, etc.) — out of scope, this project does not play audio.

## 6. Net effect on the design vs. the original spec

- Recommendation engine, similarity scoring, and clustering are built from: Spotify genres/popularity (supplementary) + Last.fm tags/similar-artists (primary similarity signal) + sentence-transformer embeddings over that combined text metadata + the user's own playlist co-occurrence.
- "Collaborative signals from public playlist data" is scoped down to **the user's own saved/followed playlists** (Spotify does not provide bulk access to other users' playlists). True cross-user collaborative filtering is documented as a future improvement requiring a licensed offline dataset (e.g. the AIcrowd Spotify Million Playlist Dataset, non-commercial research license) — not included in v1, called out explicitly rather than faked.
- Audio-feature-based mood/energy classification is replaced by Last.fm tag-based mood/energy heuristics + embedding similarity — documented as an approximation, not a measured acoustic property.
