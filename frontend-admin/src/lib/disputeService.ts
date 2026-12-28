import apiClient from "./api";
import { ApiResponse } from "@/types";

export interface TripDisputeItem {
  id: string;
  disputeCode: string;
  tripId: string;
  tripCode?: string;
  reporterId: string;
  reporterRole: "CUSTOMER" | "DRIVER";
  category: string;
  description: string;
  evidenceUrls: string[];
  status:
    | "OPEN"
    | "INVESTIGATING"
    | "RESOLVED_REFUNDED"
    | "RESOLVED_COMPENSATED"
    | "RESOLVED_NO_ACTION"
    | "REJECTED";
  priority: "LOW" | "MEDIUM" | "HIGH" | "URGENT";
  assignedAdminId?: string;
  resolutionAction?: string;
  resolutionNote?: string;
  refundAmountVnd: number;
  compensationEcoPoints: number;
  refundPaymentId?: string;
  compensationLedgerTxId?: string;
  resolvedAt?: string;
  createdAt: string;
}

export interface DisputeStats {
  total: number;
  openCount: number;
  investigatingCount: number;
  resolvedRefundedCount: number;
  resolvedCompensatedCount: number;
  rejectedCount: number;
}

export interface AdminDisputeDetail {
  dispute: TripDisputeItem;
  trip?: {
    id: string;
    tripCode: string;
    fareAmount: number;
    discountAmount: number;
    finalAmount: number;
    paymentMethod: string;
    paymentStatus: string;
    tripStatus: string;
    vehicleType: string;
  };
  fraudAlerts: {
    id: string;
    alertType: string;
    riskScore: number;
    detectionSource: string;
    mlAnomalyScore?: number;
    resolutionStatus: string;
    details: string;
  }[];
}

export async function fetchDisputes(filters?: {
  status?: string;
  priority?: string;
  category?: string;
}): Promise<TripDisputeItem[]> {
  const params = new URLSearchParams();
  if (filters?.status && filters.status !== "ALL") params.set("status", filters.status);
  if (filters?.priority && filters.priority !== "ALL") params.set("priority", filters.priority);
  if (filters?.category && filters.category !== "ALL") params.set("category", filters.category);
  const qs = params.toString() ? `?${params.toString()}` : "";
  const res = await apiClient.get<ApiResponse<TripDisputeItem[]>>(`/admin/disputes${qs}`);
  return res.data.data || [];
}

export async function fetchDisputeStats(): Promise<DisputeStats> {
  const res = await apiClient.get<ApiResponse<DisputeStats>>("/admin/disputes/stats");
  return res.data.data;
}

export async function fetchDisputeDetail(id: string): Promise<AdminDisputeDetail> {
  const res = await apiClient.get<ApiResponse<AdminDisputeDetail>>(`/admin/disputes/${id}`);
  return res.data.data;
}

export async function assignDispute(id: string): Promise<TripDisputeItem> {
  const res = await apiClient.post<ApiResponse<TripDisputeItem>>(`/admin/disputes/${id}/assign`);
  return res.data.data;
}

export async function resolveDispute(
  id: string,
  payload: {
    resolutionStatus: "RESOLVED_REFUNDED" | "RESOLVED_COMPENSATED" | "RESOLVED_NO_ACTION" | "REJECTED";
    resolutionNote: string;
    refundAmountVnd?: number;
    compensationEcoPoints?: number;
  }
): Promise<TripDisputeItem> {
  const idemKey = `dsp-res-${id}-${Date.now()}`;
  const res = await apiClient.post<ApiResponse<TripDisputeItem>>(
    `/admin/disputes/${id}/resolve`,
    payload,
    { headers: { "Idempotency-Key": idemKey } }
  );
  return res.data.data;
}
