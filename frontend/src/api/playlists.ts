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
  id: number;
  prompt: string;
  parsedPreferences: PlaylistPreferences;
  tracks: PlaylistTrackPreview[];
}

export interface PlaylistControls {
  discoveryLevel?: number;
  familiarity?: number;
  length?: number;
}

export interface SavedPlaylist {
  id: number;
  spotifyPlaylistId: string;
  name: string;
  description: string | null;
  isGenerated: boolean;
}

export async function generatePlaylist(prompt: string, controls?: PlaylistControls): Promise<PlaylistPreview> {
  const { data } = await apiClient.post<PlaylistPreview>("/api/playlists/generate", { prompt, controls });
  return data;
}

export async function regenerateTrack(previewId: number, position: number): Promise<PlaylistPreview> {
  const { data } = await apiClient.post<PlaylistPreview>(
    `/api/playlists/${previewId}/regenerate-track`, { position });
  return data;
}

export async function saveToSpotify(previewId: number): Promise<SavedPlaylist> {
  const { data } = await apiClient.post<SavedPlaylist>("/api/playlists/save-to-spotify", { previewId });
  return data;
}
