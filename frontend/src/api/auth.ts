import { apiClient } from "./client";

export interface UserSummary {
  id: number;
  spotifyUserId: string;
  displayName: string | null;
  imageUrl: string | null;
}

export interface AuthStatus {
  authenticated: boolean;
  user: UserSummary | null;
}

export async function getAuthStatus(): Promise<AuthStatus> {
  const { data } = await apiClient.get<AuthStatus>("/api/auth/status");
  return data;
}

export async function logout(): Promise<void> {
  await apiClient.post("/api/auth/logout");
}

export function loginUrl(): string {
  const base = import.meta.env.VITE_API_BASE_URL ?? "http://127.0.0.1:8080";
  return `${base}/api/auth/spotify/login`;
}
