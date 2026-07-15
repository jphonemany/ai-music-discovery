# API Contract (Draft)

All endpoints are on the Spring Boot backend and return JSON. The Python recommendation service is internal-only (not exposed to the frontend); the backend proxies/aggregates it. Exact request/response fields will be finalized per-stage; this is the contract to build against.

## 1. Conventions

- Base path: `/api`
- Auth: session cookie (HTTP-only) issued at login; all endpoints except `/auth/spotify/login` and `/auth/spotify/callback` require an authenticated session.
- Standard error envelope (from the spec, adopted as-is):

```json
{
  "timestamp": "2026-07-12T20:00:00Z",
  "status": 429,
  "code": "SPOTIFY_RATE_LIMITED",
  "message": "Spotify temporarily limited this request.",
  "retryAfterSeconds": 30
}
```

- Error `code` values defined so far: `SPOTIFY_RATE_LIMITED`, `SPOTIFY_TOKEN_EXPIRED`, `SPOTIFY_SCOPE_MISSING`, `SPOTIFY_UPSTREAM_ERROR`, `RECOMMENDATION_SERVICE_UNAVAILABLE`, `INSUFFICIENT_DATA_FOR_CLUSTERING`, `INVALID_PROMPT`, `VALIDATION_ERROR`, `NOT_FOUND`, `UNAUTHORIZED`, `RATE_LIMITED` (this app's own per-IP limit on `/api/auth/spotify/login`, distinct from `SPOTIFY_RATE_LIMITED` which is Spotify's own upstream limit - see `docs/security-oauth.md`). This list is the actual, current mapping - error codes are added here as new cases are handled, not deferred to a separate doc.

## 2. Authentication

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/auth/spotify/login` | Redirects to Spotify's authorize URL (PKCE + state set up server-side). |
| GET | `/api/auth/spotify/callback` | Handles the OAuth redirect, exchanges code, creates session. |
| POST | `/api/auth/logout` | Clears session; does not by itself revoke Spotify access. |
| GET | `/api/auth/status` | `{ authenticated: boolean, user: UserSummaryDto \| null }` |

## 3. User profile

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/users/me` | Profile DTO (display name, image, spotify id, account type). |
| GET | `/api/users/me/top-artists?range=short_term\|medium_term\|long_term` | Top artists for the given range. |
| GET | `/api/users/me/top-tracks?range=...` | Top tracks for the given range. |
| GET | `/api/users/me/recently-played` | Last 50 played tracks. |
| DELETE | `/api/users/me` | Deletes account + all associated data (FR-14); revokes stored tokens. |

## 4. Taste analysis

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/taste/profile` | Full taste profile DTO: scores + explanations (FR-4). |
| GET | `/api/taste/genres` | Genre distribution breakdown for charts. |
| GET | `/api/taste/history` | Time-series of past `taste_snapshots`. |
| POST | `/api/taste/snapshots` | Forces a new snapshot to be captured now (rather than waiting for the scheduled job). |

## 5. Recommendations

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/recommendations` | Current recommendation feed (paginated). |
| POST | `/api/recommendations/generate` | Triggers a new generation pass; body may include a context filter (e.g. mood). |
| POST | `/api/recommendations/{id}/feedback` | Body: `{ feedbackType: "like" \| "dislike" \| "already_know" \| "too_similar" \| "too_unfamiliar" \| "more_like_this" \| "less_of_genre" }` (FR-11). Returns `204 No Content`. |

## 6. Playlist analysis

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/playlists` | The user's Spotify playlists (list). |
| GET | `/api/playlists/{playlistId}` | Playlist detail incl. tracks. |
| POST | `/api/playlists/{playlistId}/analyze` | Returns (or serves cached) health analysis (FR-9). |

## 7. Playlist generation

| Method | Path | Purpose |
|---|---|---|
| POST | `/api/playlists/generate` | Body: `{ prompt: string, controls?: { discoveryLevel, genreDiversity, familiarity, length } }`. Returns a preview candidate list, not yet saved. |
| POST | `/api/playlists/{previewId}/regenerate-track` | Replaces one track in an in-progress preview. |
| POST | `/api/playlists/save-to-spotify` | Body references a preview id; creates the playlist via Spotify and persists it locally (FR-8). |

## 8. Comparisons

| Method | Path | Purpose | Status |
|---|---|---|---|
| GET | `/api/comparisons/snapshots?from={date}&to={date}` | Diff between two of the current user's own stored taste snapshots - score deltas plus new/dropped top genres and artist names. | ✅ Implemented (Stage 12) |
| GET | `/api/comparisons/taste?from=short_term&to=long_term` | Short-term vs long-term diff. | Deferred - not yet built |
| POST | `/api/comparisons/playlists` | Body: `{ playlistIdA, playlistIdB }`. | Deferred - not yet built |
| POST | `/api/comparisons/artists` | Body: `{ artistIdA, artistIdB }`. | Deferred - not yet built |

## 9. Health/ops (added, not in original spec — needed for Stage 2 Docker wiring)

| Method | Path | Purpose |
|---|---|---|
| GET | `/actuator/health` | Spring Boot health check (backend). |
| GET | `/health` | FastAPI health check (recommendation service). |

## 10. Example payloads (illustrative shape, not final)

`GET /api/taste/profile` (excerpt):
```json
{
  "topGenre": "alternative r&b",
  "genreDiversityScore": 72,
  "artistDiversityScore": 61,
  "discoveryScore": null,
  "discoveryScoreNote": "Insufficient history: need at least 2 taste snapshots to compute a discovery rate. Check back after your next snapshot.",
  "explorationIndex": 58,
  "listeningStyle": "Focused genre listener with moderate exploration",
  "topArtistConcentration": 0.24
}
```
Note `discoveryScore: null` with an explanatory note rather than a fabricated number — direct application of the "no fake precision" requirement, see `docs/recommendation-design.md` for exactly when each score is/isn't computable.

`POST /api/recommendations/{id}/feedback` request:
```json
{ "feedbackType": "too_similar" }
```
Response: `204 No Content` on success (the effect is a weight adjustment on the user's own `recommendation_weights` row, not something the response body needs to echo back - see `recommendation-design.md` §10 for the exact rule).

Full OpenAPI/Swagger generation (springdoc-openapi) will be wired in Stage 2 so this draft becomes a live, browsable spec rather than a static doc.
