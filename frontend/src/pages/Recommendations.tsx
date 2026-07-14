import { useEffect, useState } from "react";
import {
  getRecommendations,
  generateRecommendations,
  submitFeedback,
  type Recommendation,
  type FeedbackType,
} from "../api/recommendations";

function scorePercent(value: number): string {
  return `${Math.round(value * 100)}%`;
}

const FEEDBACK_OPTIONS: { type: FeedbackType; label: string }[] = [
  { type: "like", label: "Like" },
  { type: "more_like_this", label: "More like this" },
  { type: "dislike", label: "Dislike" },
  { type: "already_know", label: "Already know it" },
  { type: "too_similar", label: "Too similar" },
  { type: "too_unfamiliar", label: "Too unfamiliar" },
  { type: "less_of_genre", label: "Less of this genre" },
];

function RecommendationCard({ rec }: { rec: Recommendation }) {
  const [submitting, setSubmitting] = useState<FeedbackType | null>(null);
  const [submitted, setSubmitted] = useState<FeedbackType | null>(null);
  const [feedbackError, setFeedbackError] = useState<string | null>(null);

  async function handleFeedback(type: FeedbackType) {
    setSubmitting(type);
    setFeedbackError(null);
    try {
      await submitFeedback(rec.id, type);
      setSubmitted(type);
    } catch (err) {
      console.error("Failed to submit feedback:", err);
      const detail = (err as { response?: { data?: { message?: string; code?: string } } })?.response?.data;
      setFeedbackError(`Couldn't submit feedback. ${detail?.message ?? detail?.code ?? String(err)}`);
    } finally {
      setSubmitting(null);
    }
  }

  return (
    <li className="entity-row recommendation-row">
      {rec.track.imageUrl && <img className="thumb" src={rec.track.imageUrl} alt="" />}
      <div className="recommendation-body">
        <div className="entity-title">{rec.track.title}</div>
        <div className="entity-subtitle">{rec.track.artistName}</div>
        {rec.explanation ? (
          <div className="recommendation-evidence">{rec.explanation}</div>
        ) : (
          rec.matchedSeedArtist && (
            <div className="recommendation-evidence">
              Because you listen to <strong>{rec.matchedSeedArtist}</strong>
              {rec.matchedTags.length > 0 && <> · shares {rec.matchedTags.slice(0, 3).join(", ")}</>}
            </div>
          )
        )}
        <div className="recommendation-subscores">
          <span>Similarity {scorePercent(rec.similarityScore)}</span>
          <span>Taste match {scorePercent(rec.tasteMatch)}</span>
          <span>Novelty {scorePercent(rec.noveltyScore)}</span>
          <span>Confidence {scorePercent(rec.confidenceScore)}</span>
        </div>
        {feedbackError && <p className="auth-error">{feedbackError}</p>}
        {submitted ? (
          <div className="recommendation-feedback-done">Thanks for your feedback!</div>
        ) : (
          <div className="recommendation-feedback">
            {FEEDBACK_OPTIONS.map((option) => (
              <button
                key={option.type}
                type="button"
                className="feedback-button"
                disabled={submitting !== null}
                onClick={() => handleFeedback(option.type)}
              >
                {submitting === option.type ? "..." : option.label}
              </button>
            ))}
          </div>
        )}
      </div>
      <div className="recommendation-score">{scorePercent(rec.recommendationScore)}</div>
    </li>
  );
}

export function Recommendations() {
  const [recommendations, setRecommendations] = useState<Recommendation[] | null>(null);
  const [loading, setLoading] = useState(true);
  const [generating, setGenerating] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    getRecommendations()
      .then(setRecommendations)
      .catch((err) => {
        console.error("Failed to load recommendations:", err);
        setError("Couldn't load your recommendations. Are you logged in?");
      })
      .finally(() => setLoading(false));
  }, []);

  async function handleGenerate() {
    setGenerating(true);
    setError(null);
    try {
      const fresh = await generateRecommendations();
      setRecommendations(fresh);
    } catch (err) {
      console.error("Failed to generate recommendations:", err);
      const detail =
        (err as { response?: { data?: { message?: string; code?: string } } })?.response?.data;
      setError(`Couldn't generate recommendations. ${detail?.message ?? detail?.code ?? String(err)}`);
    } finally {
      setGenerating(false);
    }
  }

  return (
    <main className="page page-wide">
      <h1>Recommendations</h1>
      <p>
        Candidate generation via Last.fm similar-artist expansion, scored by the hybrid formula in
        docs/recommendation-design.md §3 (Stage 6), with plain-language explanations from a local Ollama model,
        hallucination-checked against your known artists (§4, Stage 7). A generation pass calls Last.fm, Spotify,
        and Ollama live - the first explanation can take longer while the model loads.
      </p>

      {error && <p className="auth-error">{error}</p>}

      <button type="button" className="spotify-button" onClick={handleGenerate} disabled={generating}>
        {generating ? "Generating..." : "Generate recommendations"}
      </button>

      <section className="status-card">
        <h2>Your recommendations</h2>
        {loading && <p>Loading...</p>}
        {!loading && recommendations?.length === 0 && (
          <p>No recommendations yet - click "Generate recommendations" to create your first batch.</p>
        )}
        <ul className="entity-list">
          {recommendations?.map((rec) => (
            <RecommendationCard key={rec.id} rec={rec} />
          ))}
        </ul>
      </section>
    </main>
  );
}
