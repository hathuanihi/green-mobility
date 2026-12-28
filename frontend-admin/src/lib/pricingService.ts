import apiClient from "./api";
import { ApiResponse, VehicleType } from "@/types";

export interface PeakWindow {
  startHour: number;
  endHour: number;
}

export interface FareConfigItem {
  id: string;
  vehicleType: VehicleType;
  baseFareVnd: number;
  baseDistanceKm: number;
  ratePerKmVnd: number;
  ratePerMinuteVnd: number;
  nightSurchargeVnd: number;
  nightStartHour: number;
  nightEndHour: number;
  peakMultiplier: number;
  peakWindows: PeakWindow[];
  minFareVnd: number;
  cancelFeeVnd: number;
  effectiveFrom: string;
  effectiveTo?: string | null;
  isActive: boolean;
  changeReason: string;
  createdAt: string;
}

export interface UpdateFareConfigPayload {
  baseFareVnd: number;
  baseDistanceKm: number;
  ratePerKmVnd: number;
  ratePerMinuteVnd: number;
  nightSurchargeVnd: number;
  nightStartHour: number;
  nightEndHour: number;
  peakMultiplier: number;
  peakWindows: PeakWindow[];
  minFareVnd: number;
  cancelFeeVnd: number;
  changeReason: string;
}

export interface PromoCampaignItem {
  id: string;
  code: string;
  title: string;
  description?: string;
  discountType: "PERCENT" | "FIXED_VND";
  discountValue: number;
  maxDiscountVnd?: number | null;
  minFareVnd: number;
  applicableVehicleTypes: string[];
  maxTotalUses: number;
  usedCount: number;
  maxUsesPerUser: number;
  startsAt: string;
  endsAt: string;
  isActive: boolean;
  createdAt: string;
}

export async function fetchActiveFares(): Promise<FareConfigItem[]> {
  const res = await apiClient.get<ApiResponse<FareConfigItem[]>>("/admin/pricing/fares");
  return res.data.data || [];
}

export async function fetchFareHistory(vehicleType?: string): Promise<FareConfigItem[]> {
  const qs = vehicleType ? `?vehicleType=${encodeURIComponent(vehicleType)}` : "";
  const res = await apiClient.get<ApiResponse<FareConfigItem[]>>(`/admin/pricing/fares/history${qs}`);
  return res.data.data || [];
}

export async function updateFareConfig(
  vehicleType: VehicleType,
  payload: UpdateFareConfigPayload
): Promise<FareConfigItem> {
  const res = await apiClient.put<ApiResponse<FareConfigItem>>(
    `/admin/pricing/fares/${vehicleType}`,
    payload
  );
  return res.data.data;
}

export async function fetchPromos(): Promise<PromoCampaignItem[]> {
  const res = await apiClient.get<ApiResponse<PromoCampaignItem[]>>("/admin/pricing/promos");
  return res.data.data || [];
}

export async function createPromo(payload: {
  code: string;
  title: string;
  description?: string;
  discountType: "PERCENT" | "FIXED_VND";
  discountValue: number;
  maxDiscountVnd?: number | null;
  minFareVnd: number;
  applicableVehicleTypes: string[];
  maxTotalUses: number;
  maxUsesPerUser: number;
  startsAt: string;
  endsAt: string;
}): Promise<PromoCampaignItem> {
  const res = await apiClient.post<ApiResponse<PromoCampaignItem>>("/admin/pricing/promos", payload);
  return res.data.data;
}

export async function togglePromoStatus(id: string, active: boolean): Promise<PromoCampaignItem> {
  const res = await apiClient.patch<ApiResponse<PromoCampaignItem>>(
    `/admin/pricing/promos/${id}/status?active=${active}`
  );
  return res.data.data;
}
