import { useEffect, useState } from "react";
import {
  getTasteProfile,
  getGenreDistribution,
  getTasteHistory,
  compareSnapshots,
  forceSnapshot,
  type TasteProfile,
  type GenreWeight,
  type TasteSnapshotSummary,
  type TasteComparison,
} from "../api/taste";

function ScoreCard({ label, value, note }: { label: string; value: number | null; note?: string | null }) {
  return (
    <div className="score-card">
      <div className="score-value">{value === null ? "—" : value}</div>
      <div className="score-label">{label}</div>
      {value === null && note && <div className="score-note">{note}</div>}
    </div>
  );
}

function DeltaRow({ label, value }: { label: string; value: number | null }) {
  const display = value === null ? "—" : value > 0 ? `+${value}` : `${value}`;
  const className = value === null ? "" : value > 0 ? "delta-up" : value < 0 ? "delta-down" : "delta-flat";
  return (
    <div className="delta-row">
      <span>{label}</span>
      <span className={className}>{display}</span>
    </div>
  );
}

export function TasteDna() {
  const [profile, setProfile] = useState<TasteProfile | null>(null);
  const [genres, setGenres] = useState<GenreWeight[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [history, setHistory] = useState<TasteSnapshotSummary[] | null>(null);
  const [capturing, setCapturing] = useState(false);
  const [fromDate, setFromDate] = useState("");
  const [toDate, setToDate] = useState("");
  const [comparison, setComparison] = useState<TasteComparison | null>(null);
  const [comparing, setComparing] = useState(false);
  const [comparisonError, setComparisonError] = useState<string | null>(null);

  function loadHistory() {
    getTasteHistory()
      .then((h) => {
        setHistory(h);
        // History is newest-first; default to comparing the oldest available
        // snapshot against the newest, since that's the most informative pair.
        if (h.length >= 2) {
          setToDate((prev) => prev || h[0].snapshotDate);
          setFromDate((prev) => prev || h[h.length - 1].snapshotDate);
        }
      })
      .catch((err) => console.error("Failed to load taste history:", err));
  }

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
    loadHistory();
  }, []);

  async function handleCaptureSnapshot() {
    setCapturing(true);
    try {
      await forceSnapshot();
      loadHistory();
    } catch (err) {
      console.error("Failed to capture snapshot:", err);
    } finally {
      setCapturing(false);
    }
  }

  async function handleCompare() {
    setComparing(true);
    setComparisonError(null);
    setComparison(null);
    try {
      const result = await compareSnapshots(fromDate, toDate);
      setComparison(result);
    } catch (err) {
      console.error("Failed to compare snapshots:", err);
      const detail = (err as { response?: { data?: { message?: string; code?: string } } })?.response?.data;
      setComparisonError(`Couldn't compare those snapshots. ${detail?.message ?? detail?.code ?? String(err)}`);
    } finally {
      setComparing(false);
    }
  }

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

          <section className="status-card">
            <h2>Taste history</h2>
            <p>
              A snapshot of these scores is captured at most once per day (Stage 5), so comparing needs snapshots
              from at least two different days.
            </p>
            <button type="button" onClick={handleCaptureSnapshot} disabled={capturing}>
              {capturing ? "Capturing..." : "Capture today's snapshot now"}
            </button>

            {history && history.length > 0 && (
              <table className="history-table">
                <thead>
                  <tr>
                    <th>Date</th>
                    <th>Genre Div.</th>
                    <th>Artist Div.</th>
                    <th>Discovery</th>
                    <th>Familiarity</th>
                  </tr>
                </thead>
                <tbody>
                  {history.map((h) => (
                    <tr key={h.snapshotDate}>
                      <td>{h.snapshotDate}</td>
                      <td>{h.genreDiversityScore ?? "—"}</td>
                      <td>{h.artistDiversityScore ?? "—"}</td>
                      <td>{h.discoveryScore ?? "—"}</td>
                      <td>{h.familiarityScore ?? "—"}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}

            {history && history.length < 2 ? (
              <p>Need at least two days of snapshots to compare. Come back tomorrow.</p>
            ) : (
              history && (
                <div className="comparison-controls">
                  <label>
                    From
                    <select value={fromDate} onChange={(e) => setFromDate(e.target.value)}>
                      {history.map((h) => (
                        <option key={h.snapshotDate} value={h.snapshotDate}>
                          {h.snapshotDate}
                        </option>
                      ))}
                    </select>
                  </label>
                  <label>
                    To
                    <select value={toDate} onChange={(e) => setToDate(e.target.value)}>
                      {history.map((h) => (
                        <option key={h.snapshotDate} value={h.snapshotDate}>
                          {h.snapshotDate}
                        </option>
                      ))}
                    </select>
                  </label>
                  <button type="button" onClick={handleCompare} disabled={comparing}>
                    {comparing ? "Comparing..." : "Compare"}
                  </button>
                </div>
              )
            )}

            {comparisonError && <p className="auth-error">{comparisonError}</p>}

            {comparison && (
              <div className="comparison-result">
                <h3>
                  {comparison.fromDate} → {comparison.toDate}
                </h3>
                <DeltaRow label="Genre Diversity" value={comparison.genreDiversityScoreDelta} />
                <DeltaRow label="Artist Diversity" value={comparison.artistDiversityScoreDelta} />
                <DeltaRow label="Discovery Rate" value={comparison.discoveryScoreDelta} />
                <DeltaRow label="Familiarity" value={comparison.familiarityScoreDelta} />

                {comparison.newGenres.length > 0 && (
                  <p>New genres: {comparison.newGenres.join(", ")}</p>
                )}
                {comparison.droppedGenres.length > 0 && (
                  <p>Dropped genres: {comparison.droppedGenres.join(", ")}</p>
                )}
                {comparison.newArtistNames.length > 0 && (
                  <p>New top artists: {comparison.newArtistNames.join(", ")}</p>
                )}
                {comparison.droppedArtistNames.length > 0 && (
                  <p>No longer in top artists: {comparison.droppedArtistNames.join(", ")}</p>
                )}
                {comparison.newGenres.length === 0
                  && comparison.droppedGenres.length === 0
                  && comparison.newArtistNames.length === 0
                  && comparison.droppedArtistNames.length === 0 && (
                  <p>No genre or top-artist changes between these two snapshots.</p>
                )}
              </div>
            )}
          </section>
        </>
      )}
    </main>
  );
}
