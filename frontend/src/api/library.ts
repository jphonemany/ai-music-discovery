import { apiClient } from "./client";

export interface Artist {
  id: number;
  spotifyArtistId: string;
  name: string;
  genres: string[];
  popularity: number | null;
  imageUrl: string | null;
  externalUrl: string | null;
}

export interface Track {
  id: number;
  spotifyTrackId: string;
  title: string;
  artistName: string;
  albumName: string | null;
  popularity: number | null;
  durationMs: number | null;
  explicit: boolean;
  imageUrl: string | null;
  externalUrl: string | null;
  previewUrl: string | null;
}

export interface RecentlyPlayedItem {
  track: Track;
  playedAt: string;
}

export interface PlaylistSummary {
  id: number;
  spotifyPlaylistId: string;
  name: string;
  description: string | null;
  isGenerated: boolean;
}

export interface PlaylistDetail {
  playlist: PlaylistSummary;
  tracks: Track[];
}

export type TimeRange = "short_term" | "medium_term" | "long_term";

export interface PlaylistHealthReport {
  healthScore: number;
  genreConsistencyScore: number | null;
  genreConsistencyNote: string | null;
  topGenres: string[];
  artistRepetitionScore: number;
  popularityBalanceScore: number | null;
  popularityBalanceNote: string | null;
  duplicateRateScore: number;
  duplicateCount: number;
  discoveryBalanceScore: number;
  strengths: string[];
  weaknesses: string[];
  suggestions: string[];
}

export async function getTopArtists(range: TimeRange): Promise<Artist[]> {
  const { data } = await apiClient.get<Artist[]>("/api/users/me/top-artists", { params: { range } });
  return data;
}

export async function getTopTracks(range: TimeRange): Promise<Track[]> {
  const { data } = await apiClient.get<Track[]>("/api/users/me/top-tracks", { params: { range } });
  return data;
}

export async function getRecentlyPlayed(): Promise<RecentlyPlayedItem[]> {
  const { data } = await apiClient.get<RecentlyPlayedItem[]>("/api/users/me/recently-played");
  return data;
}

export async function getPlaylists(): Promise<PlaylistSummary[]> {
  const { data } = await apiClient.get<PlaylistSummary[]>("/api/playlists");
  return data;
}

export async function getPlaylistDetail(id: number): Promise<PlaylistDetail> {
  const { data } = await apiClient.get<PlaylistDetail>(`/api/playlists/${id}`);
  return data;
}

export async function analyzePlaylist(id: number): Promise<PlaylistHealthReport> {
  const { data } = await apiClient.post<PlaylistHealthReport>(`/api/playlists/${id}/analyze`);
  return data;
}
