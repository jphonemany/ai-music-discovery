# User Stories & Requirements

## 1. User stories

**Auth & onboarding**
- As a new user, I can log in with my Spotify account so the app can access my listening data without ever seeing my Spotify password.
- As a user, I can log out and know my active session/tokens are invalidated.
- As a user, I can see clearly which Spotify data the app is requesting and why before I authorize it.

**Taste profile**
- As a user, I can see a "Taste DNA" page summarizing my top genres, artists, and tracks with plain-language explanations, not just raw numbers.
- As a user, I can see how mainstream vs. niche my taste is, with the calculation explained.
- As a user, I can see how my taste has changed over the time ranges Spotify exposes (short/medium/long term).

**Recommendations**
- As a user, I can request new music recommendations and see *why* each one was picked, in terms of specific artists/genres/signals, not a generic blurb.
- As a user, I can give feedback (like/dislike/already know/too similar/too unfamiliar/more like this/less of this genre) on a recommendation and see that feedback influence future recommendations.

**Natural-language playlists**
- As a user, I can type a free-text mood/scenario ("rainy Tokyo night") and get a candidate playlist built from that description.
- As a user, I can preview, remove, and regenerate individual tracks, and adjust discovery/diversity/familiarity/length before saving.
- As a user, I can save the resulting playlist directly to my Spotify account.

**Playlist analysis**
- As a user, I can pick one of my existing playlists and get a health score with concrete, actionable improvement suggestions.

**Clustering & comparisons**
- As a user, I can see my taste grouped into named clusters based on real patterns in my data, not arbitrary labels.
- As a user, I can compare short-term vs. long-term taste, or two playlists/artists, and see what specifically changed.

**Dashboard**
- As a user, I land on a single dashboard that surfaces my profile summary, top scores, a recommendation feed, playlist health cards, and recent activity, without it looking like a Spotify clone.

**Privacy/control**
- As a user, I can delete my stored data and revoke the app's Spotify access from within the app.

## 2. Functional requirements

| ID | Requirement |
|---|---|
| FR-1 | System shall authenticate users via Spotify OAuth 2.0 Authorization Code + PKCE. |
| FR-2 | System shall store and refresh Spotify tokens server-side only, encrypted at rest. |
| FR-3 | System shall ingest and persist top artists/tracks (3 ranges), recently played, saved tracks, and playlists, with pagination and dedup. |
| FR-4 | System shall compute documented taste metrics (genre diversity, artist concentration, discovery, familiarity) with formulas shown in `docs/recommendation-design.md`. |
| FR-5 | System shall generate ranked recommendations using a hybrid, weighted scoring formula combining similarity, taste match, novelty, popularity, and a repetition penalty. |
| FR-6 | System shall attach structured evidence (matched artists/genres, scores) to every recommendation, and render a natural-language explanation derived only from that evidence. |
| FR-7 | System shall parse free-text prompts into structured preferences (mood, energy, genres, vocal preference, novelty/familiarity targets). |
| FR-8 | System shall let users preview, edit, and regenerate a generated playlist before saving, and save it to Spotify on request. |
| FR-9 | System shall analyze a selected playlist and produce a documented 0–100 health score with strengths/weaknesses/suggestions. |
| FR-10 | System shall cluster the user's taste using engineered feature vectors, report a silhouette score, and decline to force clusters when data is insufficient. |
| FR-11 | System shall record recommendation feedback and adjust future scoring weights/candidate pools accordingly. |
| FR-12 | System shall support comparisons between taste snapshots, playlists, and artists, quantifying what changed. |
| FR-13 | System shall periodically persist taste snapshots for trend/comparison features. |
| FR-14 | System shall provide a delete-account/delete-data workflow and a way to revoke Spotify access. |
| FR-15 | System shall degrade gracefully (documented fallback) when Ollama, Last.fm, MusicBrainz, or the recommendation service are unavailable. |

## 3. Non-functional requirements

| Category | Requirement |
|---|---|
| Security | No secrets in frontend code or logs; tokens encrypted at rest; CORS locked to known origins; input validation on every endpoint; OAuth state + PKCE verified server-side; duplicate-callback protection. |
| Privacy | Data collection, storage, retention, and deletion documented in the README; no data about other users derived or exposed; LLM calls (Ollama) stay local, no listening data sent to a third-party LLM API. |
| Reliability | Spotify rate-limit (`429`) responses handled with backoff/retry and surfaced via the documented error envelope; recommendation-service downtime degrades to cached/last-known recommendations rather than a hard failure. |
| Performance | Recommendation generation and playlist analysis are measured (see `docs/project-metrics.md`) and cached where it demonstrably helps (Last.fm artist metadata and embeddings, playlist analysis by `snapshot_id`, taste profile for a bounded TTL - all added/measured in Stage 13). |
| Testability | Every backend service/controller layer and every Python scoring/clustering function has unit tests; no untested "trust me" business logic in the scoring path. Repository-layer coverage (Stage 13) is deliberately scoped to repos with non-trivial derived queries (date comparisons, composite ownership checks, ordering) rather than every single-field lookup - a wrong method name there fails to boot the Spring context in any test, so the marginal value of testing it separately is low. |
| Maintainability | DTOs at every API boundary, no entities leaking to the frontend, weights/formulas centralized in config, no magic numbers without a comment pointing at the design doc. |
| Portability | Whole stack runs via `docker-compose up` with only Spotify API credentials required from the developer. |
| Honesty of output | No fabricated precision: any score without a documented formula, or computed from insufficient data, must say so instead of guessing (FR-10, FR-4). |

## 4. Out of scope (v1)

- Audio playback / Spotify Web Playback SDK.
- Cross-user collaborative filtering at scale (documented as a future improvement, see API assessment doc §6).
- Public multi-tenant deployment (Development Mode constraint, see API assessment doc §4).
- Mobile app (responsive web only).
