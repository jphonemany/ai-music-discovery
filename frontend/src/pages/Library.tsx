import { useEffect, useState } from "react";
import {
  getTopArtists,
  getTopTracks,
  getRecentlyPlayed,
  getPlaylists,
  getPlaylistDetail,
  analyzePlaylist,
  type Artist,
  type Track,
  type RecentlyPlayedItem,
  type PlaylistSummary,
  type PlaylistDetail,
  type PlaylistHealthReport,
  type TimeRange,
} from "../api/library";

const RANGE_LABELS: Record<TimeRange, string> = {
  short_term: "Last 4 weeks",
  medium_term: "Last 6 months",
  long_term: "All time",
};

export function Library() {
  const [range, setRange] = useState<TimeRange>("medium_term");
  const [artists, setArtists] = useState<Artist[] | null>(null);
  const [tracks, setTracks] = useState<Track[] | null>(null);
  const [recent, setRecent] = useState<RecentlyPlayedItem[] | null>(null);
  const [playlists, setPlaylists] = useState<PlaylistSummary[] | null>(null);
  const [selectedPlaylist, setSelectedPlaylist] = useState<PlaylistDetail | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [healthReport, setHealthReport] = useState<PlaylistHealthReport | null>(null);
  const [analyzing, setAnalyzing] = useState(false);
  const [analyzeError, setAnalyzeError] = useState<string | null>(null);
  const [playlistDetailError, setPlaylistDetailError] = useState<string | null>(null);
  const [playlistsError, setPlaylistsError] = useState<string | null>(null);

  useEffect(() => {
    setLoading(true);
    setError(null);
    Promise.all([getTopArtists(range), getTopTracks(range)])
      .then(([a, t]) => {
        setArtists(a);
        setTracks(t);
      })
      .catch((err) => {
        console.error("Failed to load top artists/tracks:", err);
        const detail = err?.response
          ? `HTTP ${err.response.status}: ${err.response.data?.message ?? err.response.data?.code ?? JSON.stringify(err.response.data)}`
          : err?.message ?? String(err);
        setError(`Couldn't load top artists/tracks. ${detail}`);
      })
      .finally(() => setLoading(false));
  }, [range]);

  useEffect(() => {
    getRecentlyPlayed().then(setRecent).catch(() => setRecent([]));
    setPlaylistsError(null);
    getPlaylists()
      .then(setPlaylists)
      .catch((err) => {
        console.error("Failed to load playlists:", err);
        const detail = err?.response
          ? `HTTP ${err.response.status}: ${err.response.data?.message ?? err.response.data?.code ?? JSON.stringify(err.response.data)}`
          : err?.message ?? String(err);
        setPlaylistsError(`Couldn't load playlists. ${detail}`);
        setPlaylists([]);
      });
  }, []);

  async function openPlaylist(id: number) {
    setSelectedPlaylist(null);
    setHealthReport(null);
    setAnalyzeError(null);
    setPlaylistDetailError(null);
    try {
      const detail = await getPlaylistDetail(id);
      setSelectedPlaylist(detail);
    } catch (err: any) {
      console.error("Failed to load playlist detail:", err);
      const detail = err?.response
        ? `HTTP ${err.response.status}: ${err.response.data?.message ?? err.response.data?.code ?? JSON.stringify(err.response.data)}`
        : err?.message ?? String(err);
      setPlaylistDetailError(`Couldn't open this playlist. ${detail}`);
    }
  }

  async function analyzeSelectedPlaylist() {
    if (!selectedPlaylist) return;
    setAnalyzing(true);
    setAnalyzeError(null);
    try {
      const report = await analyzePlaylist(selectedPlaylist.playlist.id);
      setHealthReport(report);
    } catch (err: any) {
      console.error("Failed to analyze playlist:", err);
      const detail = err?.response
        ? `HTTP ${err.response.status}: ${err.response.data?.message ?? err.response.data?.code ?? JSON.stringify(err.response.data)}`
        : err?.message ?? String(err);
      setAnalyzeError(`Couldn't analyze this playlist. ${detail}`);
    } finally {
      setAnalyzing(false);
    }
  }

  return (
    <main className="page page-wide">
      <h1>Your Library</h1>
      <p>Live data pulled from your Spotify account and persisted locally (Stage 4).</p>

      {error && <p className="auth-error">{error}</p>}

      <div className="range-tabs">
        {(Object.keys(RANGE_LABELS) as TimeRange[]).map((r) => (
          <button
            key={r}
            type="button"
            className={r === range ? "range-tab active" : "range-tab"}
            onClick={() => setRange(r)}
          >
            {RANGE_LABELS[r]}
          </button>
        ))}
      </div>

      <section className="status-card">
        <h2>Top Artists</h2>
        {loading && <p>Loading...</p>}
        <ul className="entity-list">
          {artists?.map((a) => (
            <li key={a.id} className="entity-row">
              {a.imageUrl && <img className="thumb" src={a.imageUrl} alt="" />}
              <div>
                <div className="entity-title">{a.name}</div>
                <div className="entity-subtitle">{a.genres.slice(0, 3).join(", ") || "No genre data"}</div>
              </div>
            </li>
          ))}
        </ul>
        {artists?.length === 0 && (
          <p>
            Spotify has no top-artist data for this time range yet. This is normal for a new account or one without
            much recent listening activity, and isn't an error.
          </p>
        )}
      </section>

      <section className="status-card">
        <h2>Top Tracks</h2>
        <ul className="entity-list">
          {tracks?.map((t) => (
            <li key={t.id} className="entity-row">
              {t.imageUrl && <img className="thumb" src={t.imageUrl} alt="" />}
              <div>
                <div className="entity-title">{t.title}</div>
                <div className="entity-subtitle">
                  {t.artistName} {t.albumName ? `· ${t.albumName}` : ""}
                </div>
              </div>
            </li>
          ))}
        </ul>
        {tracks?.length === 0 && (
          <p>
            Spotify has no top-track data for this time range yet. This is normal for a new account or one without
            much recent listening activity, and isn't an error.
          </p>
        )}
      </section>

      <section className="status-card">
        <h2>Recently Played</h2>
        <ul className="entity-list">
          {recent?.map((item, i) => (
            <li key={`${item.track.id}-${i}`} className="entity-row">
              {item.track.imageUrl && <img className="thumb" src={item.track.imageUrl} alt="" />}
              <div>
                <div className="entity-title">{item.track.title}</div>
                <div className="entity-subtitle">
                  {item.track.artistName} · {new Date(item.playedAt).toLocaleString()}
                </div>
              </div>
            </li>
          ))}
          {recent?.length === 0 && <p>No recent listening activity found.</p>}
        </ul>
      </section>

      <section className="status-card">
        <h2>Playlists</h2>
        {playlistsError && <p className="auth-error">{playlistsError}</p>}
        <ul className="entity-list">
          {playlists?.map((p) => (
            <li key={p.id} className="entity-row clickable" onClick={() => openPlaylist(p.id)}>
              <div>
                <div className="entity-title">{p.name}</div>
                <div className="entity-subtitle">{p.description || "No description"}</div>
              </div>
            </li>
          ))}
        </ul>

        {playlistDetailError && <p className="auth-error">{playlistDetailError}</p>}

        {selectedPlaylist && (
          <div className="playlist-detail">
            <h3>{selectedPlaylist.playlist.name}</h3>

            <button type="button" onClick={analyzeSelectedPlaylist} disabled={analyzing}>
              {analyzing ? "Analyzing..." : "Analyze Health"}
            </button>
            {analyzeError && <p className="auth-error">{analyzeError}</p>}

            {healthReport && (
              <div className="health-report">
                <h4>Health Score: {healthReport.healthScore}/100</h4>
                <ul className="entity-list">
                  <li className="entity-row">
                    <div>
                      <div className="entity-title">Genre Consistency</div>
                      <div className="entity-subtitle">
                        {healthReport.genreConsistencyScore !== null
                          ? `${healthReport.genreConsistencyScore}/100 - ${healthReport.topGenres.join(", ") || "no top genres"}`
                          : healthReport.genreConsistencyNote}
                      </div>
                    </div>
                  </li>
                  <li className="entity-row">
                    <div>
                      <div className="entity-title">Artist Repetition</div>
                      <div className="entity-subtitle">{healthReport.artistRepetitionScore}/100</div>
                    </div>
                  </li>
                  <li className="entity-row">
                    <div>
                      <div className="entity-title">Popularity Balance</div>
                      <div className="entity-subtitle">
                        {healthReport.popularityBalanceScore !== null
                          ? `${healthReport.popularityBalanceScore}/100`
                          : healthReport.popularityBalanceNote}
                      </div>
                    </div>
                  </li>
                  <li className="entity-row">
                    <div>
                      <div className="entity-title">Duplicates</div>
                      <div className="entity-subtitle">
                        {healthReport.duplicateRateScore}/100 ({healthReport.duplicateCount} found)
                      </div>
                    </div>
                  </li>
                  <li className="entity-row">
                    <div>
                      <div className="entity-title">Discovery Balance</div>
                      <div className="entity-subtitle">{healthReport.discoveryBalanceScore}/100</div>
                    </div>
                  </li>
                </ul>

                {healthReport.strengths.length > 0 && (
                  <>
                    <h4>Strengths</h4>
                    <ul>
                      {healthReport.strengths.map((s, i) => (
                        <li key={i}>{s}</li>
                      ))}
                    </ul>
                  </>
                )}

                {healthReport.weaknesses.length > 0 && (
                  <>
                    <h4>Weaknesses</h4>
                    <ul>
                      {healthReport.weaknesses.map((w, i) => (
                        <li key={i}>{w}</li>
                      ))}
                    </ul>
                  </>
                )}

                {healthReport.suggestions.length > 0 && (
                  <>
                    <h4>Suggestions</h4>
                    <ul>
                      {healthReport.suggestions.map((s, i) => (
                        <li key={i}>{s}</li>
                      ))}
                    </ul>
                  </>
                )}
              </div>
            )}

            <ol className="entity-list">
              {selectedPlaylist.tracks.map((t, i) => (
                <li key={`${t.id}-${i}`} className="entity-row">
                  <div>
                    <div className="entity-title">{t.title}</div>
                    <div className="entity-subtitle">{t.artistName}</div>
                  </div>
                </li>
              ))}
            </ol>
          </div>
        )}
      </section>
    </main>
  );
}
