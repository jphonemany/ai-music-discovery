import { useState } from "react";
import { generatePlaylist, type PlaylistPreview } from "../api/playlists";

function scorePercent(value: number): string {
  return `${Math.round(value * 100)}%`;
}

export function GeneratePlaylist() {
  const [prompt, setPrompt] = useState("");
  const [discoveryLevel, setDiscoveryLevel] = useState(0.5);
  const [length, setLength] = useState(20);
  const [preview, setPreview] = useState<PlaylistPreview | null>(null);
  const [generating, setGenerating] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function handleGenerate() {
    if (!prompt.trim()) {
      setError("Describe the playlist you want first.");
      return;
    }
    setGenerating(true);
    setError(null);
    try {
      const result = await generatePlaylist(prompt, { discoveryLevel, length });
      setPreview(result);
    } catch (err) {
      console.error("Failed to generate playlist:", err);
      const detail =
        (err as { response?: { data?: { message?: string; code?: string } } })?.response?.data;
      setError(`Couldn't generate a playlist. ${detail?.message ?? detail?.code ?? String(err)}`);
    } finally {
      setGenerating(false);
    }
  }

  return (
    <main className="page page-wide">
      <h1>Generate a Playlist</h1>
      <p>
        Describe a mood, activity, or vibe in plain language (recommendation-design.md §5, Stage 8). A local Ollama
        model parses it into structured preferences, with a keyword+embedding fallback if Ollama is unavailable.
        This produces a preview only - saving to Spotify lands in a later stage.
      </p>

      {error && <p className="auth-error">{error}</p>}

      <section className="status-card">
        <label htmlFor="prompt-input" className="entity-title">
          What are you in the mood for?
        </label>
        <textarea
          id="prompt-input"
          className="prompt-textarea"
          placeholder='e.g. "something upbeat for a rainy day, mostly k-pop, help me discover new artists"'
          value={prompt}
          onChange={(e) => setPrompt(e.target.value)}
          rows={3}
        />

        <div className="playlist-controls">
          <label>
            Discovery level: {scorePercent(discoveryLevel)}
            <input
              type="range"
              min={0}
              max={1}
              step={0.05}
              value={discoveryLevel}
              onChange={(e) => setDiscoveryLevel(Number(e.target.value))}
            />
          </label>
          <label>
            Length
            <input
              type="number"
              min={5}
              max={50}
              value={length}
              onChange={(e) => setLength(Number(e.target.value))}
            />
          </label>
        </div>

        <button type="button" className="spotify-button" onClick={handleGenerate} disabled={generating}>
          {generating ? "Generating..." : "Generate Playlist"}
        </button>
      </section>

      {preview && (
        <>
          <section className="status-card">
            <h2>What I understood</h2>
            <p>
              Mood: <strong>{preview.parsedPreferences.mood ?? "—"}</strong> · Energy:{" "}
              <strong>{preview.parsedPreferences.energy ?? "—"}</strong>
              {preview.parsedPreferences.genres.length > 0 && (
                <> · Genres: <strong>{preview.parsedPreferences.genres.join(", ")}</strong></>
              )}
              {preview.parsedPreferences.vocalPreference && (
                <> · Vocals: <strong>{preview.parsedPreferences.vocalPreference}</strong></>
              )}
              {" · "}Novelty: <strong>{scorePercent(preview.parsedPreferences.noveltyLevel)}</strong>
            </p>
          </section>

          <section className="status-card">
            <h2>Preview ({preview.tracks.length} tracks)</h2>
            {preview.tracks.length === 0 && <p>No matching tracks found - try a different prompt.</p>}
            <ul className="entity-list">
              {preview.tracks.map((t, i) => (
                <li key={`${t.track.id}-${i}`} className="entity-row recommendation-row">
                  {t.track.imageUrl && <img className="thumb" src={t.track.imageUrl} alt="" />}
                  <div className="recommendation-body">
                    <div className="entity-title">{t.track.title}</div>
                    <div className="entity-subtitle">{t.track.artistName}</div>
                    {t.matchedSeedArtist && (
                      <div className="recommendation-evidence">
                        Because you listen to <strong>{t.matchedSeedArtist}</strong>
                        {t.matchedTags.length > 0 && <> · shares {t.matchedTags.slice(0, 3).join(", ")}</>}
                      </div>
                    )}
                  </div>
                  <div className="recommendation-score">{scorePercent(t.recommendationScore)}</div>
                </li>
              ))}
            </ul>
          </section>
        </>
      )}
    </main>
  );
}
