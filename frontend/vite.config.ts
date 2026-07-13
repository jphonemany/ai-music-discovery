import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// https://vite.dev/config/
export default defineConfig({
  plugins: [react()],
  server: {
    // Must be 127.0.0.1, not the default localhost/::1 binding: the backend's
    // session cookie is scoped to host 127.0.0.1 (Spotify forces that redirect_uri
    // host, see docs/security-oauth.md), and localhost/127.0.0.1 are different
    // "sites" for SameSite cookie purposes even on the same machine. Serving the
    // frontend from a different host than the backend's cookie would silently
    // drop the session on every API call after login.
    host: '127.0.0.1',
  },
})
