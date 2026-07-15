# Recommendation & Analysis System Design

Every formula below is the actual formula that will ship — none of this is placeholder. Weights are named constants sourced from `recommendation_weights` (global default row, optionally overridden per user), never inlined magic numbers.

## 1. Signals actually available (post API-assessment)

| Signal | Source | Notes |
|---|---|---|
| Genre tags | Spotify `artists.genres` (supplementary) + Last.fm `artist.getTopTags` (primary) | Combined, deduped multiset per artist. |
| Mood/style tags | Last.fm `track.getTopTags` / `artist.getTopTags` | Replaces Spotify audio-features for mood/energy heuristics. |
| Popularity | Spotify track/artist `popularity` (0-100) | Still returned today; used for mainstream/niche and novelty scoring. |
| Similar artists | Last.fm `artist.getSimilar` | Replaces Spotify's deprecated related-artists. |
| User library adjacency | User's own saved tracks + playlists (Spotify) | Substitutes for cross-user collaborative filtering (not available — see API assessment §6). |
| Semantic similarity | Sentence-transformer embeddings of `name + genres + tags + description`, indexed in ChromaDB | Powers "similar to X but calmer" style requests and NL prompt matching. |
| User feedback | `recommendation_feedback` table | Adjusts weights and candidate filtering over time (Stage 11). |

## 2. Feature vector (per artist/track, used for both ranking and clustering)

```
vector = concat(
  genre_multi_hot,          # over the corpus's observed genre vocabulary
  tag_weighted_vector,      # Last.fm tag -> weight, same vocabulary treatment
  normalized_popularity,    # popularity / 100
  embedding_vector          # sentence-transformer output, e.g. 384-dim for MiniLM
)
```
Genre/tag vocabularies are built from the corpus actually observed for a given user (their library + candidate pool), not a fixed global taxonomy, so the vector stays meaningful at the data volumes a single-user app will realistically have.

## 3. Hybrid recommendation score

```
recommendationScore =
    similarityWeight   * contentSimilarity
  + tasteWeight         * userPreferenceMatch
  + discoveryWeight     * noveltyScore
  + popularityWeight    * popularityScore
  - repetitionWeight    * artistRepetitionPenalty
```

Default weights (stored in `recommendation_weights`, global row, editable without a redeploy): `similarityWeight=0.35`, `tasteWeight=0.30`, `discoveryWeight=0.15`, `popularityWeight=0.10`, `repetitionWeight=0.10`. The four additive terms sum to 0.90, not a clean 1.0 (the penalty is subtractive and not part of that sum either way) — a deliberate, documented starting point, not derived from data yet. Only the *ratio* between the four additive weights determines their relative influence on the score, so the exact total isn't load-bearing; §10's feedback loop preserves whatever that total is per user rather than normalizing it to 1.0.

Component definitions:
- **contentSimilarity** = cosine similarity between the candidate's feature vector and the centroid of the user's top-N (e.g. top 20) artist/track vectors. Range [0,1] after clamping negative cosine to 0.
- **userPreferenceMatch** = weighted overlap between the candidate's genre/tag set and the user's genre/tag frequency distribution (from their listening history), i.e. `Σ candidate_tag_weight * user_tag_frequency[tag]`, normalized to [0,1] by dividing by the maximum possible score in the current candidate batch.
- **noveltyScore** = `1 - familiarityScore(candidate_artist)`, where `familiarityScore` = 1 if the artist is already in the user's top artists/saved tracks, else a decay based on how "adjacent" the candidate is to known artists via Last.fm similarity depth (1 hop = 0.5, 2 hops = 0.75, unconnected = 1.0 novelty). This directly implements "find music outside my usual genres without making the recommendations feel random" — novelty is capped by adjacency, not random.
- **popularityScore** = `1 - abs(candidate_popularity - user_avg_top_popularity) / 100`, i.e. reward candidates near the user's own typical popularity band rather than just favoring globally popular tracks — avoids the generic "just recommend famous stuff" failure mode.
- **artistRepetitionPenalty** = fraction of already-selected candidates in the current batch that share the candidate's primary artist, applied during greedy re-ranking (not just a static per-artist number) so a session doesn't return five tracks by the same artist even if that artist scores highest individually.

## 4. Explanation generation (hallucination-safe)

1. The ranking step above already produces **evidence**, not prose: matched artists, matched genres/tags, the four component scores, and a `confidenceScore` (defined as the normalized margin between this candidate's score and the batch's median score — a low-confidence pick is one that barely made the cut).
2. That evidence is serialized as the `evidence_json` stored on the `recommendations` row — this is the single source of truth.
3. Prose generation (optional, via Ollama) receives **only** that evidence as its prompt context and is explicitly instructed to reference only entities present in it. The backend validates the output post-hoc: every artist/genre name mentioned in the generated text must appear in the evidence payload, or the app falls back to a deterministic template (e.g. `"Recommended because you listen to {matchedArtists}, and this track shares {matchedGenres} with a novelty score of {noveltyScore}."`). This satisfies "do not allow the LLM to invent musical characteristics that are not present in the retrieved data" mechanically, not just as a prompt instruction.
4. If Ollama is not running, the template path is used directly — the app never blocks on the LLM being available.

## 5. Natural-language playlist prompt parsing

Two-tier, matching the "no paid API required" constraint:
1. **Preferred:** Ollama produces the structured JSON (mood/energy/genres/vocalPreference/noveltyLevel/familiarityLevel) from the free-text prompt, validated against a strict schema (reject/retry once on invalid JSON, then fall back to tier 2).
2. **Fallback:** a lexicon + embedding classifier — map known mood/energy keywords via a small curated lexicon (e.g. "rainy", "calm" → reflective/low-energy), and for anything not in the lexicon, embed the prompt and nearest-match it against embedded genre/tag/mood descriptors already indexed in ChromaDB. This keeps prompt parsing functional with zero external LLM dependency, at reduced nuance.

Once structured, preferences map to filters/re-weighting on the same ranking pipeline from §3 (e.g. `vocalPreference: "soft vocals"` filters/boosts candidates whose tag set includes matching Last.fm tags; `noveltyLevel`/`familiarityLevel` directly override `discoveryWeight` for that generation request).

## 6. Clustering ("Taste Clustering")

- Feature vectors: same construction as §2, over the user's top-N artists (N configurable, minimum enforced — see below).
- Algorithm: K-means (k selected by silhouette score over a small candidate range, e.g. k=2..6) as the default; falls back to agglomerative/hierarchical clustering if K-means silhouette is poor (< 0.25) since hierarchical can do better on small, non-spherical sets.
- **Minimum data gate:** clustering is only run if the user has at least 15-20 distinct artists with at least one genre/tag each; below that, the endpoint returns `INSUFFICIENT_DATA_FOR_CLUSTERING` rather than forcing a meaningless 2-cluster split on 6 artists. This is the concrete implementation of "avoid forcing clusters when the data is insufficient."
- Cluster labeling: for each cluster, take the top 2-3 most frequent genre/tag terms weighted by TF-within-cluster vs. TF-across-corpus (a simple TF-IDF-like emphasis), and template a label like `"{modifier} {dominant genre}"` (e.g. "Emotional J-Rock") — generated from actual cluster statistics, never hardcoded per user.

## 7. Taste scores — exact formulas

**What "weighted" means, concretely (Stage 5 decision — Stage 1 left this vague pending confirmation of what Spotify actually returns):** Spotify's top-items endpoints return artists/tracks in **rank order**, not with play counts, so "weight" is derived from rank via reciprocal-rank weighting over the user's medium_term top artists (up to 50): `artistWeight(rank) = (1 / rank) / Σ(1/rank_i)`, normalized to sum to 1 across the returned list. This is a standard, well-known IR weighting (same family as Mean Reciprocal Rank) — rank 1 gets the most weight, decaying smoothly, rather than a flat/arbitrary scheme. A genre's weight is its owning artist's weight split evenly across that artist's genre tags (`genreWeight += artistWeight / genreCount(artist)`, summed across all top artists that have that genre); artists Spotify returns with zero genres (increasingly common — see `spotify-api-assessment.md`) simply don't contribute to genre weighting, they're not excluded from artist diversity. **Top Artist Concentration** (surfaced in the API contract example) is the summed weight of the top 3 artists by this same scheme.

- **Genre Diversity Score (0-100):** normalized Shannon entropy over the weighted genre distribution above. `H = -Σ p_i * log2(p_i)`; `H_max = log2(N)` where `N` = distinct genres observed. `score = round(100 * H / H_max)`. If `N ≤ 1`, score = 0 (no diversity possible), not undefined. If the user has zero top artists with genre data at all (e.g. Spotify returned no top-items data for this account — a real, confirmed-possible case, see `roadmap.md` Stage 4 notes), the score is `null` with an explanatory note, not a fabricated 0.
- **Artist Diversity Score (0-100):** `100 * (1 - HHI)` where `HHI = Σ (share_i)²` (Herfindahl-Hirschman Index) over each artist's reciprocal-rank weight share above. High concentration → low score. `null` with a note if there are zero top artists.
- **Exploration Index (0-100, computable from day one):** `100 - average(popularity of top tracks)` — how far the user's taste sits from mainstream, using Spotify's still-available track `popularity` field (0-100) averaged across medium_term top tracks. Explicitly labeled as a mainstream-vs-niche measure, not a "you discovered something new" measure. `null` with a note if there are zero top tracks.
- **Personal Discovery Rate (0-100, requires ≥2 taste snapshots):** `100 * (new_unique_artists_this_period / total_unique_artists_this_period)`, comparing the current top-artist Spotify-ID set against the set stored in the most recent *prior* `taste_snapshots.preference_data_json`. Returns `null` + an explanatory note (see API contract example) when no prior snapshot exists — this is the "no fake precision" rule applied directly, since it is mathematically undefined without a prior baseline. A new snapshot is captured automatically at most once per calendar day (on the first `GET /api/taste/profile` call that day), so this naturally accumulates a real trend line the more the app is used, without requiring the user to manually trigger it every time.
- **Familiarity/Repeat-Listening Score (0-100):** `100 * (recently_played_tracks_already_in_top_list / total_recently_played_sampled)`, where "top list" is the same medium_term top tracks used above. `null` with a note if the user has zero recently-played tracks (also a real, confirmed-possible case — Spotify's recently-played can legitimately be empty).
- **Listening style label:** a small deterministic rule table over genre diversity and exploration index (the two scores computable from day one, unlike discovery rate): both axes bucketed into low (`<40`)/medium (`40-69`)/high (`≥70`), producing labels like "Focused genre listener with mainstream taste" (low/low) through "Eclectic explorer with adventurous taste" (high/high) — 9 combinations total, all in a lookup table in code, not LLM-generated, since it's a direct function of already-computed numbers. If either input score is `null` (insufficient data), the label is `null` too rather than guessing.

## 8. Playlist health score

```
healthScore =
    w_genre  * genreConsistency
  + w_artist * (1 - artistRepetitionHHI)
  + w_pop    * popularityBalance
  + w_dup    * (1 - duplicateRate)
  + w_disc   * discoveryBalance
```
Default weights: `w_genre=0.25, w_artist=0.25, w_pop=0.15, w_dup=0.20, w_disc=0.15` (sum to 1.0, same "documented, configurable" treatment as §3).

- **genreConsistency:** normalized entropy of the playlist's genre distribution, but scored against a *target band* rather than "more entropy = better" — a playlist that is 100% one genre scores low (no thematic breadth), and a playlist where every track is a different genre also scores low (no coherence); the score peaks when the top 2-3 genres cover roughly 60-80% of tracks. Implemented as a triangular scoring function around that band, documented with the exact band constants in the Python service's config.
- **artistRepetitionHHI:** same Herfindahl calculation as §7, applied to the playlist's artist distribution.
- **popularityBalance:** `1 - (stddev(track popularity) / 50)`, clamped to [0,1] — rewards playlists with a reasonably consistent popularity band over wildly erratic ones (extremely obscure track next to a top-40 hit, repeatedly), since that's a common "feels inconsistent" complaint in the target use case.
- **duplicateRate:** fraction of tracks flagged as duplicate/near-duplicate. Exact duplicates by `spotify_track_id`; near-duplicates by embedding cosine similarity above a threshold (e.g. 0.97) between two tracks' feature vectors *and* matching primary artist (guards against false positives between unrelated songs that merely share generic tags).
- **discoveryBalance:** same triangular-band idea as genre consistency, applied to the mix of familiar (in user's top/saved) vs. unfamiliar tracks in the playlist — peaks around a configurable target ratio (default 60% familiar / 40% new) rather than rewarding either extreme.

Strengths/weaknesses/suggestions in the report are generated by thresholding each sub-score against documented cutoffs (e.g. `artistRepetitionHHI` implying "38% of tracks come from three artists" is a direct readout of the underlying distribution, not a separate invented number) — every sentence in a playlist report traces back to a specific computed value.

## 9. What's deferred to later stages (not designed in detail yet)

- ~~Redis vs. application-level caching decision~~ — decided in Stage 13: application-level (in-process), not Redis. Single-instance deployment, so a distributed cache adds infrastructure with no corresponding benefit here. See `docs/project-metrics.md` for the real measured numbers this decision was based on, and the caching implementation itself in `recommendation-service/app/lastfm_client.py` (Last.fm results, 24h TTL), `recommendation-service/app/embeddings.py` (`embed_text`, `lru_cache`), and the backend's `TasteAnalysisService` (`@Cacheable`, 5min TTL via Caffeine).

## 10. Feedback → weight adjustment (Stage 11)

Each `recommendation_feedback` event applies a small, fixed delta (`STEP = 0.02`) to one or two of the four *additive* weights from §3 (similarity/taste/discovery/popularity — `repetitionWeight` is never touched by feedback; none of these seven feedback types map to within-batch artist repetition):

| `feedback_type` | weight(s) adjusted | delta |
|---|---|---|
| `like`, `more_like_this` | `similarityWeight`, `tasteWeight` | `+STEP/2` each |
| `dislike` | `similarityWeight`, `tasteWeight` | `-STEP/2` each |
| `already_know`, `too_similar` | `discoveryWeight` | `+STEP` |
| `too_unfamiliar` | `discoveryWeight` | `-STEP` |
| `less_of_genre` | *(none)* | recorded only, no weight change (see below) |

After applying the delta, each of the four weights is clamped to `[0.05, 0.60]`, then all four are renormalized to preserve their **pre-adjustment total** — not forced to a hardcoded `1.0`. (The seeded defaults from `V4__recommendations.sql` actually sum to `0.90`, not `1.0` despite §3's older wording above; preserving whatever the real total is avoids silently "fixing" that unrelated drift as a side effect of a feedback click.) Only the *ratio* between the four weights determines their relative influence on `recommendationScore`, so the exact total doesn't need to be 1.0 for the formula to behave correctly.

`less_of_genre` deliberately applies no weight delta. FR-11 describes feedback as adjusting "weights *and* candidate filtering" — but none of the five scalar weights represents "genre," and candidate filtering isn't built yet (no stage schedules it). Rather than fabricate a weight mapping that doesn't really correspond to the feedback, the event is still persisted (so a future stage can use it for actual filtering) with no scoring effect - the same "no fake precision" principle used for `popularityBalance`/`genreConsistency` in §8 when a signal is genuinely unavailable.

A user's first-ever feedback event creates their per-user `recommendation_weights` row by cloning the current global default row's values (never mutating the shared global row itself); every later feedback event adjusts that same per-user row in place. `RecommendationService.currentWeights()` (§3's per-user-then-global-fallback lookup, used by `generate()`) picks the per-user row up automatically the moment it exists — no separate wiring needed.

Deliberately *not* implemented in v1: any time-decay of past feedback (a `like` from six months ago counts exactly as much as one from five minutes ago), and any "which score component actually drove this recommendation" inference (the delta mapping is a fixed per-feedback-type direction, not derived from the specific recommendation's own `similarityScore`/`noveltyScore`/etc.) — both are legitimate refinements, but a bounded, deterministic, easily-tested rule was judged the right first version over a more adaptive one with more moving parts.
