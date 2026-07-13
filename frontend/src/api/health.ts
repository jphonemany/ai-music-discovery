import { apiClient } from "./client";

export interface ServiceHealth {
  name: string;
  status: "UP" | "DOWN";
  detail?: string;
}

export async function checkBackendHealth(): Promise<ServiceHealth> {
  try {
    const { data } = await apiClient.get("/actuator/health");
    return { name: "Backend (Spring Boot)", status: data.status === "UP" ? "UP" : "DOWN" };
  } catch (err) {
    return { name: "Backend (Spring Boot)", status: "DOWN", detail: (err as Error).message };
  }
}
