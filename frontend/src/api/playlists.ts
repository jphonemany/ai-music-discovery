import { apiClient } from "./client";
import type { Track } from "./library";

export interface PlaylistPreferences {
  mood: string | null;
  energy: string | null;
  genres: string[];
  vocalPreference: string | null;
  noveltyLevel: number;
  familiarityLevel: number;
}

export interface PlaylistTrackPreview {
  track: Track;
  recommendationScore: number;
  similarityScore: number;
  tasteMatch: number;
  noveltyScore: number;
  popularityScore: number;
  confidenceScore: number;
  matchedSeedArtist: string | null;
  matchedTags: string[];
}

export interface PlaylistPreview {
  prompt: string;
  parsedPreferences: PlaylistPreferences;
  tracks: PlaylistTrackPreview[];
}

export interface PlaylistControls {
  discoveryLevel?: number;
  familiarity?: number;
  length?: number;
}

export async function generatePlaylist(prompt: string, controls?: PlaylistControls): Promise<PlaylistPreview> {
  const { data } = await apiClient.post<PlaylistPreview>("/api/playlists/generate", { prompt, controls });
  return data;
}
