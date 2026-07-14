import { useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { checkBackendHealth, type ServiceHealth } from "../api/health";
import { getAuthStatus, logout, loginUrl, type AuthStatus } from "../api/auth";

export function Dashboard() {
  const [backendHealth, setBackendHealth] = useState<ServiceHealth | null>(null);
  const [authStatus, setAuthStatus] = useState<AuthStatus | null>(null);

  useEffect(() => {
    checkBackendHealth().then(setBackendHealth);
    getAuthStatus().then(setAuthStatus);
  }, []);

  async function handleLogout() {
    await logout();
    setAuthStatus({ authenticated: false, user: null });
  }

  return (
    <main className="page">
      <h1>AI Music Discovery & Playlist Analyzer</h1>
      <p>Stage 8 — Taste analysis, recommendations, AI explanations, and NL playlist generation are live. Saving playlists and analysis land in later stages.</p>

      <section className="status-card">
        <h2>Account</h2>
        {authStatus === null ? (
          <p>Checking session...</p>
        ) : authStatus.authenticated && authStatus.user ? (
          <div className="account-row">
            {authStatus.user.imageUrl && (
              <img className="avatar" src={authStatus.user.imageUrl} alt="" />
            )}
            <p>
              Signed in as <strong>{authStatus.user.displayName ?? authStatus.user.spotifyUserId}</strong>
            </p>
            <Link to="/library">View your library</Link>
            <Link to="/taste">View your Taste DNA</Link>
            <button type="button" onClick={handleLogout}>
              Log out
            </button>
          </div>
        ) : (
          <p>
            Not signed in. <Link to="/login">Log in with Spotify</Link> to continue, or use the button below.
          </p>
        )}
        {!authStatus?.authenticated && (
          <a className="spotify-button" href={loginUrl()}>
            Log in with Spotify
          </a>
        )}
      </section>

      <section className="status-card">
        <h2>System status</h2>
        {backendHealth ? (
          <p>
            <span className={`dot ${backendHealth.status === "UP" ? "up" : "down"}`} />
            {backendHealth.name}: {backendHealth.status}
            {backendHealth.detail ? ` (${backendHealth.detail})` : ""}
          </p>
        ) : (
          <p>Checking backend health...</p>
        )}
      </section>
    </main>
  );
}
