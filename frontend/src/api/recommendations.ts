import { apiClient } from "./client";
import type { Track } from "./library";

export interface Recommendation {
  id: number;
  track: Track;
  recommendationScore: number;
  similarityScore: number;
  tasteMatch: number;
  noveltyScore: number;
  popularityScore: number;
  repetitionPenalty: number;
  confidenceScore: number;
  matchedSeedArtist: string | null;
  matchedTags: string[];
  hopDistance: number | null;
  explanation: string | null;
  context: string;
  generatedAt: string;
}

export async function getRecommendations(): Promise<Recommendation[]> {
  const { data } = await apiClient.get<Recommendation[]>("/api/recommendations");
  return data;
}

export async function generateRecommendations(): Promise<Recommendation[]> {
  const { data } = await apiClient.post<Recommendation[]>("/api/recommendations/generate");
  return data;
}
