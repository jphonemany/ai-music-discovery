import { useEffect, useState } from "react";
import { getTasteProfile, getGenreDistribution, type TasteProfile, type GenreWeight } from "../api/taste";

function ScoreCard({ label, value, note }: { label: string; value: number | null; note?: string | null }) {
  return (
    <div className="score-card">
      <div className="score-value">{value === null ? "—" : value}</div>
      <div className="score-label">{label}</div>
      {value === null && note && <div className="score-note">{note}</div>}
    </div>
  );
}

export function TasteDna() {
  const [profile, setProfile] = useState<TasteProfile | null>(null);
  const [genres, setGenres] = useState<GenreWeight[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    Promise.all([getTasteProfile(), getGenreDistribution()])
      .then(([p, g]) => {
        setProfile(p);
        setGenres(g);
      })
      .catch((err) => {
        console.error("Failed to load taste profile:", err);
        setError("Couldn't load your taste profile. Are you logged in?");
      });
  }, []);

  const maxWeight = genres && genres.length > 0 ? Math.max(...genres.map((g) => g.weight)) : 1;

  return (
    <main className="page page-wide">
      <h1>Your Taste DNA</h1>
      <p>Computed live from your top artists/tracks and recent listening (Stage 5). Every score below has a documented formula — see docs/recommendation-design.md §7.</p>

      {error && <p className="auth-error">{error}</p>}

      {profile && (
        <>
          <section className="status-card">
            <h2>Listening style</h2>
            <p className="listening-style">
              {profile.listeningStyle ?? "Not enough data yet to determine a listening style."}
            </p>
            {profile.topGenre && (
              <p>
                Top genre: <strong>{profile.topGenre}</strong>
                {profile.topArtistConcentration !== null && (
                  <> · Top 3 artists make up {(profile.topArtistConcentration * 100).toFixed(0)}% of your weighted taste</>
                )}
              </p>
            )}
          </section>

          <section className="score-grid">
            <ScoreCard
              label="Genre Diversity"
              value={profile.genreDiversityScore}
              note={profile.genreDiversityScoreNote}
            />
            <ScoreCard label="Artist Diversity" value={profile.artistDiversityScore} />
            <ScoreCard
              label="Exploration Index"
              value={profile.explorationIndex}
              note={profile.explorationIndexNote}
            />
            <ScoreCard
              label="Discovery Rate"
              value={profile.discoveryScore}
              note={profile.discoveryScoreNote}
            />
            <ScoreCard
              label="Familiarity"
              value={profile.familiarityScore}
              note={profile.familiarityScoreNote}
            />
          </section>

          <section className="status-card">
            <h2>Genre distribution</h2>
            {genres && genres.length > 0 ? (
              <div className="genre-bars">
                {genres.slice(0, 10).map((g) => (
                  <div key={g.genre} className="genre-bar-row">
                    <div className="genre-bar-label">{g.genre}</div>
                    <div className="genre-bar-track">
                      <div
                        className="genre-bar-fill"
                        style={{ width: `${(g.weight / maxWeight) * 100}%` }}
                      />
                    </div>
                    <div className="genre-bar-value">{(g.weight * 100).toFixed(0)}%</div>
                  </div>
                ))}
              </div>
            ) : (
              <p>{profile.genreDiversityScoreNote ?? "No genre data available yet."}</p>
            )}
          </section>
        </>
      )}
    </main>
  );
}
