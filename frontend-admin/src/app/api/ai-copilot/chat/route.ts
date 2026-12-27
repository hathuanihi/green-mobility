import { NextRequest, NextResponse } from "next/server";

const BACKEND_BASE_URL =
  process.env.BACKEND_API_URL ||
  process.env.NEXT_PUBLIC_API_BASE_URL ||
  "http://localhost:8080/api/v1";

/**
 * @deprecated Sprint 8 moved AI Operations Copilot to Spring Boot backend (`/api/v1/admin/copilot`).
 * Kept as a thin proxy for backward compatibility with older clients.
 */
export async function POST(req: NextRequest) {
  try {
    const body = await req.json();
    const lastUserMessage = Array.isArray(body?.messages)
      ? [...body.messages].reverse().find((m: any) => m?.role === "user")?.content
      : body?.message;

    const authHeader = req.headers.get("authorization");
    const headers: Record<string, string> = { "Content-Type": "application/json" };
    if (authHeader) headers.Authorization = authHeader;

    const res = await fetch(`${BACKEND_BASE_URL}/admin/copilot/chat`, {
      method: "POST",
      headers,
      body: JSON.stringify({
        sessionId: body?.sessionId || null,
        message: String(lastUserMessage || "Tổng quan ESG"),
      }),
    });

    const json = await res.json();
    if (!res.ok) {
      return NextResponse.json({ error: json?.message || "Backend Copilot error" }, { status: res.status });
    }
    return NextResponse.json({
      reply: json?.data?.reply || "",
      model: json?.data?.modelUsed || "local-live-analytics",
      groundedLiveData: json?.data?.groundedLiveData ?? true,
      charts: json?.data?.charts || [],
      toolCalls: json?.data?.toolCalls || [],
    });
  } catch (err: any) {
    return NextResponse.json(
      { error: "Không thể kết nối Backend Copilot: " + (err?.message || "unknown") },
      { status: 502 }
    );
  }
}
