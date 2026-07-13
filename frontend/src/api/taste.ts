import { apiClient } from "./client";

export interface TasteProfile {
  topGenre: string | null;
  genreDiversityScore: number | null;
  genreDiversityScoreNote: string | null;
  artistDiversityScore: number | null;
  explorationIndex: number | null;
  explorationIndexNote: string | null;
  discoveryScore: number | null;
  discoveryScoreNote: string | null;
  familiarityScore: number | null;
  familiarityScoreNote: string | null;
  listeningStyle: string | null;
  topArtistConcentration: number | null;
}

export interface GenreWeight {
  genre: string;
  weight: number;
}

export interface TasteSnapshotSummary {
  snapshotDate: string;
  genreDiversityScore: number | null;
  artistDiversityScore: number | null;
  discoveryScore: number | null;
  familiarityScore: number | null;
}

export async function getTasteProfile(): Promise<TasteProfile> {
  const { data } = await apiClient.get<TasteProfile>("/api/taste/profile");
  return data;
}

export async function getGenreDistribution(): Promise<GenreWeight[]> {
  const { data } = await apiClient.get<GenreWeight[]>("/api/taste/genres");
  return data;
}

export async function getTasteHistory(): Promise<TasteSnapshotSummary[]> {
  const { data } = await apiClient.get<TasteSnapshotSummary[]>("/api/taste/history");
  return data;
}
