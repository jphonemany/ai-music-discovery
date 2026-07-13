import axios from "axios";

// Must be 127.0.0.1, not localhost: Spotify's OAuth redirect_uri (and thus the
// session cookie Set-Cookie) is scoped to 127.0.0.1 (see docs/security-oauth.md).
// Browsers treat localhost and 127.0.0.1 as different hosts for cookies, so
// calling localhost:8080 here would silently drop the session on every request.
export const apiClient = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL ?? "http://127.0.0.1:8080",
  withCredentials: true,
});
