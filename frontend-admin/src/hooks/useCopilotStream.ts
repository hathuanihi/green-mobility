"use client";

import { useCallback, useRef, useState } from "react";
import { API_BASE_URL } from "@/lib/api";
import {
  CopilotChartPayload,
  CopilotMessageItem,
  CopilotToolTraceItem,
} from "@/lib/copilotService";

export function useCopilotStream() {
  const [messages, setMessages] = useState<CopilotMessageItem[]>([]);
  const [sessionId, setSessionId] = useState<string | null>(null);
  const [isStreaming, setIsStreaming] = useState(false);
  const [activeTools, setActiveTools] = useState<string[]>([]);
  const [error, setError] = useState<string | null>(null);
  const abortRef = useRef<AbortController | null>(null);

  const sendMessage = useCallback(
    async (text: string, onSessionCreated?: (id: string, title: string) => void) => {
      const prompt = text.trim();
      if (!prompt || isStreaming) return;

      setError(null);
      setIsStreaming(true);
      setActiveTools([]);

      const userTempId = `u-${Date.now()}`;
      const aiTempId = `a-${Date.now() + 1}`;

      setMessages((prev) => [
        ...prev,
        {
          id: userTempId,
          role: "USER",
          content: prompt,
          toolCalls: [],
          charts: [],
          groundedLiveData: false,
          createdAt: new Date().toISOString(),
        },
        {
          id: aiTempId,
          role: "ASSISTANT",
          content: "",
          toolCalls: [],
          charts: [],
          groundedLiveData: true,
          createdAt: new Date().toISOString(),
        },
      ]);

      abortRef.current?.abort();
      const controller = new AbortController();
      abortRef.current = controller;

      try {
        const token =
          typeof window !== "undefined" ? localStorage.getItem("gm_admin_token") : null;
        const headers: Record<string, string> = {
          "Content-Type": "application/json",
          Accept: "text/event-stream",
        };
        if (token) headers.Authorization = `Bearer ${token}`;

        const res = await fetch(`${API_BASE_URL}/admin/copilot/chat/stream`, {
          method: "POST",
          headers,
          body: JSON.stringify({ sessionId, message: prompt }),
          signal: controller.signal,
        });

        if (!res.ok || !res.body) {
          throw new Error(`HTTP ${res.status}: Không thể kết nối AI Copilot`);
        }

        const reader = res.body.getReader();
        const decoder = new TextDecoder("utf-8");
        let buffer = "";

        const handleEvent = (eventName: string, rawData: string) => {
          if (!rawData) return;
          let payload: any;
          try {
            payload = JSON.parse(rawData);
          } catch {
            return;
          }

          if (eventName === "session" && payload.sessionId) {
            setSessionId(payload.sessionId);
            onSessionCreated?.(payload.sessionId, payload.title || prompt);
          } else if (eventName === "tool_start" && payload.toolName) {
            setActiveTools((prev) =>
              prev.includes(payload.toolName) ? prev : [...prev, payload.toolName]
            );
          } else if (eventName === "tool_result" && payload.toolName) {
            setActiveTools((prev) => prev.filter((t) => t !== payload.toolName));
            const trace: CopilotToolTraceItem = {
              toolName: payload.toolName,
              summary: payload.summary || "",
              durationMs: payload.durationMs || 0,
            };
            setMessages((prev) =>
              prev.map((m) =>
                m.id === aiTempId ? { ...m, toolCalls: [...m.toolCalls, trace] } : m
              )
            );
          } else if (eventName === "chart_data" && payload.chart) {
            const chart = payload.chart as CopilotChartPayload;
            setMessages((prev) =>
              prev.map((m) =>
                m.id === aiTempId ? { ...m, charts: [...m.charts, chart] } : m
              )
            );
          } else if (eventName === "token" && typeof payload.delta === "string") {
            setMessages((prev) =>
              prev.map((m) =>
                m.id === aiTempId ? { ...m, content: m.content + payload.delta } : m
              )
            );
          } else if (eventName === "done") {
            setMessages((prev) =>
              prev.map((m) =>
                m.id === aiTempId
                  ? {
                      ...m,
                      id: payload.messageId || m.id,
                      modelUsed: payload.modelUsed,
                      latencyMs: payload.latencyMs,
                      groundedLiveData: payload.groundedLiveData ?? true,
                    }
                  : m
              )
            );
          } else if (eventName === "error") {
            setError(payload.message || "Lỗi xử lý AI Copilot");
          }
        };

        while (true) {
          const { value, done } = await reader.read();
          if (done) break;
          buffer += decoder.decode(value, { stream: true });

          const blocks = buffer.split(/\r?\n\r?\n/);
          buffer = blocks.pop() || "";

          for (const block of blocks) {
            const lines = block.split(/\r?\n/);
            let evt = "message";
            const dataLines: string[] = [];
            for (const line of lines) {
              if (line.startsWith("event:")) evt = line.slice(6).trim();
              else if (line.startsWith("data:")) dataLines.push(line.slice(5).trim());
            }
            if (dataLines.length > 0) {
              handleEvent(evt, dataLines.join("\n"));
            }
          }
        }
      } catch (e: any) {
        if (e?.name !== "AbortError") {
          setError(e?.message || "Không thể kết nối AI Copilot");
          setMessages((prev) =>
            prev.map((m) =>
              m.id === aiTempId && !m.content
                ? { ...m, content: `Lỗi kết nối AI Copilot: ${e?.message || "Vui lòng thử lại"}` }
                : m
            )
          );
        }
      } finally {
        setIsStreaming(false);
        setActiveTools([]);
      }
    },
    [isStreaming, sessionId]
  );

  const resetChat = useCallback(() => {
    abortRef.current?.abort();
    setSessionId(null);
    setMessages([]);
    setActiveTools([]);
    setError(null);
    setIsStreaming(false);
  }, []);

  const loadSession = useCallback((id: string, history: CopilotMessageItem[]) => {
    abortRef.current?.abort();
    setSessionId(id);
    setMessages(history);
    setActiveTools([]);
    setError(null);
    setIsStreaming(false);
  }, []);

  return {
    messages,
    sessionId,
    isStreaming,
    activeTools,
    error,
    sendMessage,
    resetChat,
    loadSession,
  };
}
