export function Login() {
  const backendBase = import.meta.env.VITE_API_BASE_URL ?? "http://localhost:8080";

  return (
    <main className="page">
      <h1>Sign in</h1>
      <p>Spotify OAuth login lands in Stage 3. This button is a placeholder wired to the eventual backend route.</p>
      <a className="spotify-button" href={`${backendBase}/api/auth/spotify/login`}>
        Log in with Spotify
      </a>
    </main>
  );
}
