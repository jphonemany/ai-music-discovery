import { useSearchParams } from "react-router-dom";
import { loginUrl } from "../api/auth";

const AUTH_ERROR_MESSAGES: Record<string, string> = {
  access_denied: "You declined Spotify access, so we couldn't log you in.",
  oauth_state_invalid: "Your login link expired or was already used. Please try logging in again.",
};

export function Login() {
  const [searchParams] = useSearchParams();
  const authError = searchParams.get("authError");

  return (
    <main className="page">
      <h1>Sign in</h1>
      <p>Log in with your Spotify account to let the app read your listening history.</p>
      {authError && (
        <p className="auth-error">
          {AUTH_ERROR_MESSAGES[authError] ?? "Something went wrong logging in with Spotify. Please try again."}
        </p>
      )}
      <a className="spotify-button" href={loginUrl()}>
        Log in with Spotify
      </a>
    </main>
  );
}
