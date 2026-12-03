import apiClient from "./api";
import { ApiResponse, LiveTripDto, TodayStatsDto, Trip, TripSimulationStatus } from "@/types";

export async function fetchLiveTrips(): Promise<LiveTripDto[]> {
  const response = await apiClient.get<ApiResponse<LiveTripDto[]>>("/admin/trips/live");
  if (response.data.success && response.data.data) {
    return response.data.data;
  }
  return [];
}

export async function fetchTodayStats(): Promise<TodayStatsDto | null> {
  const response = await apiClient.get<ApiResponse<TodayStatsDto>>("/admin/trips/stats/today");
  if (response.data.success && response.data.data) {
    return response.data.data;
  }
  return null;
}

export async function fetchAllTrips(): Promise<Trip[]> {
  const response = await apiClient.get<ApiResponse<Trip[]>>("/admin/trips");
  if (response.data.success && response.data.data) {
    return response.data.data;
  }
  return [];
}

export async function toggleTripSimulation(tripId: string): Promise<TripSimulationStatus | null> {
  const response = await apiClient.post<ApiResponse<TripSimulationStatus>>(`/trips/${tripId}/simulation/toggle`);
  if (response.data.success && response.data.data) {
    return response.data.data;
  }
  return null;
}

export async function fetchTripSimulation(tripId: string): Promise<TripSimulationStatus | null> {
  const response = await apiClient.get<ApiResponse<TripSimulationStatus>>(`/trips/${tripId}/simulation`);
  if (response.data.success && response.data.data) {
    return response.data.data;
  }
  return null;
}

export interface TripTrackingSnapshot {
  tripId: string;
  status: string;
  tracking?: {
    driverId?: string;
    driverLat?: number;
    driverLng?: number;
    bearing?: number;
    speedKmh?: number;
    batteryPercent?: number;
    etaSeconds?: number;
    distanceRemainingM?: number;
    phase?: string;
    routePolyline?: string;
  };
}

export async function fetchTripTracking(tripId: string): Promise<TripTrackingSnapshot | null> {
  const response = await apiClient.get<ApiResponse<TripTrackingSnapshot>>(`/trips/${tripId}/tracking`);
  if (response.data.success && response.data.data) {
    return response.data.data;
  }
  return null;
}
