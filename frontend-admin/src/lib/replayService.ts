import apiClient from "./api";
import { ApiResponse } from "@/types";

export interface ReplayPoint {
  lat: number;
  lng: number;
  rawLat?: number | null;
  rawLng?: number | null;
  speedKmh: number;
  bearing?: number | null;
  accuracyM?: number | null;
  batteryPercent?: number | null;
  isMockLocation: boolean;
  phase?: string;
  timestamp: string;
}

export interface ReplayFraudMarker {
  alertId: string;
  alertType: string;
  detectionSource: string;
  riskScore: number;
  mlAnomalyScore?: number;
  resolutionStatus: string;
  details: string;
  createdAt: string;
}

export interface TripReplayData {
  tripId: string;
  tripCode: string;
  status: string;
  vehicleType: string;
  pickupAddress: string;
  pickupLat: number;
  pickupLng: number;
  dropoffAddress: string;
  dropoffLat: number;
  dropoffLng: number;
  plannedPolyline: string;
  startedAt?: string;
  completedAt?: string;
  stats: {
    totalPoints: number;
    hasTelemetry: boolean;
    maxSpeedKmh: number;
    avgSpeedKmh: number;
    mockPointCount: number;
    batteryStart?: number | null;
    batteryEnd?: number | null;
    estimatedDistanceKm: number;
    actualDistanceKm: number;
    co2SavedGrams: number;
  };
  points: ReplayPoint[];
  fraudMarkers: ReplayFraudMarker[];
}

export async function fetchTripReplay(tripId: string): Promise<TripReplayData> {
  const res = await apiClient.get<ApiResponse<TripReplayData>>(`/admin/trips/${tripId}/replay`);
  return res.data.data;
}

export async function fetchCarbonHeatmap(period = "MONTHLY"): Promise<GeoJSON.FeatureCollection> {
  const res = await apiClient.get<ApiResponse<GeoJSON.FeatureCollection>>(
    `/admin/analytics/heatmap?period=${encodeURIComponent(period)}`
  );
  return res.data.data || { type: "FeatureCollection", features: [] };
}
