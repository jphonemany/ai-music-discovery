import { useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { checkBackendHealth, type ServiceHealth } from "../api/health";
import { getAuthStatus, logout, deleteAccount, loginUrl, type AuthStatus } from "../api/auth";

const SPOTIFY_APPS_SETTINGS_URL = "https://www.spotify.com/account/apps/";

export function Dashboard() {
  const [backendHealth, setBackendHealth] = useState<ServiceHealth | null>(null);
  const [authStatus, setAuthStatus] = useState<AuthStatus | null>(null);
  const [confirmingDelete, setConfirmingDelete] = useState(false);
  const [deleting, setDeleting] = useState(false);
  const [deleteError, setDeleteError] = useState<string | null>(null);
  const [deleted, setDeleted] = useState(false);

  useEffect(() => {
    checkBackendHealth().then(setBackendHealth);
    getAuthStatus().then(setAuthStatus);
  }, []);

  async function handleLogout() {
    await logout();
    setAuthStatus({ authenticated: false, user: null });
  }

  async function handleDeleteAccount() {
    setDeleting(true);
    setDeleteError(null);
    try {
      await deleteAccount();
      setAuthStatus({ authenticated: false, user: null });
      setConfirmingDelete(false);
      setDeleted(true);
    } catch (err) {
      console.error("Failed to delete account:", err);
      setDeleteError("Couldn't delete your account. Please try again.");
    } finally {
      setDeleting(false);
    }
  }

  return (
    <main className="page">
      <h1>AI Music Discovery & Playlist Analyzer</h1>
      <p>
        Login, data ingestion, Taste DNA, a Last.fm-powered recommendation feed with explanations and personalized
        feedback, natural-language playlist generation, saving playlists to Spotify, and a playlist health analyzer
        all work end to end against a real Spotify account.
      </p>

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
        ) : deleted ? (
          <p>
            Your account and all associated data have been deleted. This app can't revoke Spotify's own access grant
            for you - visit <a href={SPOTIFY_APPS_SETTINGS_URL} target="_blank" rel="noreferrer">your Spotify account's app settings</a> to
            do that directly.
          </p>
        ) : (
          <p>
            Not signed in. <Link to="/login">Log in with Spotify</Link> to continue, or use the button below.
          </p>
        )}
        {!authStatus?.authenticated && !deleted && (
          <a className="spotify-button" href={loginUrl()}>
            Log in with Spotify
          </a>
        )}
      </section>

      {authStatus?.authenticated && (
        <section className="status-card danger-zone">
          <h2>Delete account</h2>
          <p>
            Permanently deletes your account and everything tied to it - listening history, playlists analyses,
            taste snapshots, recommendations, and feedback. This cannot be undone.
          </p>
          {!confirmingDelete ? (
            <button type="button" className="danger-button" onClick={() => setConfirmingDelete(true)}>
              Delete my account
            </button>
          ) : (
            <div className="delete-confirm">
              <p>
                Are you sure? This deletes everything permanently. It does <strong>not</strong> revoke Spotify's own
                access grant - you'll be shown a link to do that separately once this completes.
              </p>
              <div className="delete-confirm-actions">
                <button type="button" className="danger-button" onClick={handleDeleteAccount} disabled={deleting}>
                  {deleting ? "Deleting..." : "Yes, delete everything"}
                </button>
                <button type="button" onClick={() => setConfirmingDelete(false)} disabled={deleting}>
                  Cancel
                </button>
              </div>
            </div>
          )}
          {deleteError && <p className="auth-error">{deleteError}</p>}
        </section>
      )}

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
