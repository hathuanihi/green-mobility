import apiClient from "./api";
import { ApiResponse } from "@/types";

export interface CopilotToolTraceItem {
  toolName: string;
  args?: Record<string, unknown>;
  summary: string;
  durationMs: number;
}

export interface CopilotChartPayload {
  chartType: "AREA" | "BAR" | "PIE" | string;
  title: string;
  xKey: string;
  seriesKeys: string[];
  data: Record<string, string | number>[];
}

export interface CopilotSessionItem {
  id: string;
  title: string;
  lastMessageAt: string;
  createdAt: string;
}

export interface CopilotMessageItem {
  id: string;
  role: "USER" | "ASSISTANT";
  content: string;
  modelUsed?: string;
  toolCalls: CopilotToolTraceItem[];
  charts: CopilotChartPayload[];
  groundedLiveData: boolean;
  latencyMs?: number;
  createdAt: string;
}

export async function fetchCopilotSessions(): Promise<CopilotSessionItem[]> {
  const res = await apiClient.get<ApiResponse<CopilotSessionItem[]>>("/admin/copilot/sessions");
  return res.data.data || [];
}

export async function fetchCopilotMessages(sessionId: string): Promise<CopilotMessageItem[]> {
  const res = await apiClient.get<ApiResponse<CopilotMessageItem[]>>(
    `/admin/copilot/sessions/${sessionId}/messages`
  );
  return res.data.data || [];
}

export async function deleteCopilotSession(sessionId: string): Promise<void> {
  await apiClient.delete(`/admin/copilot/sessions/${sessionId}`);
}
