import { useEffect, useState } from "react";
import { checkBackendHealth, type ServiceHealth } from "../api/health";

export function Dashboard() {
  const [backendHealth, setBackendHealth] = useState<ServiceHealth | null>(null);

  useEffect(() => {
    checkBackendHealth().then(setBackendHealth);
  }, []);

  return (
    <main className="page">
      <h1>AI Music Discovery & Playlist Analyzer</h1>
      <p>Stage 2 scaffold — dashboard, taste profile, recommendations, and playlist tools land in later stages.</p>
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
