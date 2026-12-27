"use client";

import React, { useEffect, useRef, useState } from "react";
import ReactMarkdown from "react-markdown";
import remarkGfm from "remark-gfm";
import { Bot, User, Send, RefreshCw, Sparkles } from "lucide-react";
import { useCopilotStream } from "@/hooks/useCopilotStream";
import {
  CopilotSessionItem,
  deleteCopilotSession,
  fetchCopilotMessages,
  fetchCopilotSessions,
} from "@/lib/copilotService";
import CopilotSessionList from "@/components/copilot/CopilotSessionList";
import CopilotToolTrace from "@/components/copilot/CopilotToolTrace";
import CopilotInlineChart from "@/components/copilot/CopilotInlineChart";

const SUGGESTED = [
  "Tổng quan KPI ESG và lượng CO₂ cắt giảm toàn hệ thống",
  "Phân bố CO₂ cắt giảm theo quận TP.HCM",
  "Kiểm toán sổ cái kép 3 tiền tệ và cảnh báo gian lận ML Isolation Forest",
  "Tổng hợp biểu giá động, khuyến mãi và khiếu nại đang mở",
];

export default function AiCopilotPage() {
  const [sessions, setSessions] = useState<CopilotSessionItem[]>([]);
  const [input, setInput] = useState("");
  const endRef = useRef<HTMLDivElement>(null);
  const { messages, sessionId, isStreaming, activeTools, sendMessage, resetChat, loadSession } =
    useCopilotStream();

  const refreshSessions = async () => {
    try {
      setSessions(await fetchCopilotSessions());
    } catch {
      // ignore initial auth timing
    }
  };

  useEffect(() => {
    refreshSessions();
  }, []);

  useEffect(() => {
    endRef.current?.scrollIntoView({ behavior: "smooth" });
  }, [messages, isStreaming]);

  const handleSelectSession = async (id: string) => {
    const history = await fetchCopilotMessages(id);
    loadSession(id, history);
  };

  const handleDeleteSession = async (id: string) => {
    await deleteCopilotSession(id);
    if (sessionId === id) resetChat();
    refreshSessions();
  };

  const handleSend = async (prompt?: string) => {
    const text = prompt ?? input;
    if (!text.trim() || isStreaming) return;
    if (!prompt) setInput("");
    await sendMessage(text, () => {
      refreshSessions();
    });
  };

  return (
    <div className="flex flex-col h-[calc(100vh-5rem)] max-w-7xl mx-auto space-y-4">
      <div className="flex items-center justify-between border-b border-slate-800 pb-4 shrink-0">
        <div className="flex items-center gap-3">
          <div className="w-10 h-10 rounded-xl bg-emerald-500/20 border border-emerald-500/30 flex items-center justify-center text-emerald-400">
            <Bot className="w-5 h-5" />
          </div>
          <div>
            <div className="flex items-center gap-2">
              <h1 className="font-extrabold text-lg text-white">AI Operations Copilot</h1>
              <span className="px-2 py-0.5 rounded-full text-[10px] font-semibold bg-emerald-500/10 text-emerald-400 border border-emerald-500/20">
                Function Calling • 11 Read-Only Tools • SSE
              </span>
            </div>
            <p className="text-xs text-slate-400">
              Trợ lý phân tích dữ liệu sống & biểu đồ nội tuyến trực tiếp từ Spring Boot Backend
            </p>
          </div>
        </div>
        <button
          onClick={() => resetChat()}
          className="flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-slate-800 hover:bg-slate-700 text-xs text-slate-300"
        >
          <RefreshCw className="w-3.5 h-3.5" /> Phiên mới
        </button>
      </div>

      <div className="flex-1 flex gap-4 min-h-0">
        <CopilotSessionList
          sessions={sessions}
          activeSessionId={sessionId}
          onSelect={handleSelectSession}
          onNew={() => resetChat()}
          onDelete={handleDeleteSession}
        />

        <div className="flex-1 flex flex-col min-w-0 gap-3">
          <div className="flex-1 overflow-y-auto rounded-2xl bg-slate-900/40 border border-slate-800 p-4 space-y-4">
            {messages.length === 0 && (
              <div className="grid grid-cols-1 md:grid-cols-2 gap-3 pt-4">
                {SUGGESTED.map((s) => (
                  <button
                    key={s}
                    onClick={() => handleSend(s)}
                    className="text-left p-4 rounded-xl bg-slate-900 border border-slate-800 hover:border-emerald-500/40 text-xs text-slate-300 transition flex items-start gap-2.5"
                  >
                    <Sparkles className="w-4 h-4 text-emerald-400 shrink-0 mt-0.5" />
                    <span>{s}</span>
                  </button>
                ))}
              </div>
            )}

            {messages.map((m, i) => {
              const isUser = m.role === "USER";
              return (
                <div key={m.id} className={`flex gap-3 ${isUser ? "flex-row-reverse" : ""}`}>
                  <div
                    className={`w-8 h-8 rounded-xl shrink-0 flex items-center justify-center border ${
                      isUser
                        ? "bg-emerald-500/20 border-emerald-500/30 text-emerald-300"
                        : "bg-slate-800 border-slate-700 text-emerald-400"
                    }`}
                  >
                    {isUser ? <User className="w-4 h-4" /> : <Bot className="w-4 h-4" />}
                  </div>
                  <div
                    className={`max-w-[85%] rounded-2xl p-3.5 text-sm ${
                      isUser
                        ? "bg-emerald-600 text-white"
                        : "bg-slate-900 border border-slate-800 text-slate-200"
                    }`}
                  >
                    {!isUser && (
                      <CopilotToolTrace
                        activeTools={i === messages.length - 1 ? activeTools : []}
                        completedTools={m.toolCalls}
                      />
                    )}
                    <div className="prose prose-invert prose-sm max-w-none">
                      <ReactMarkdown remarkPlugins={[remarkGfm]}>
                        {m.content || (isStreaming ? "Đang truy xuất dữ liệu…" : "")}
                      </ReactMarkdown>
                    </div>
                    {!isUser &&
                      m.charts.map((c, idx) => <CopilotInlineChart key={idx} chart={c} />)}
                    {!isUser && m.modelUsed && (
                      <p className="text-[10px] text-slate-500 font-mono mt-2 pt-1.5 border-t border-slate-800">
                        {m.modelUsed} {m.latencyMs != null ? `• ${m.latencyMs}ms` : ""}
                      </p>
                    )}
                  </div>
                </div>
              );
            })}
            <div ref={endRef} />
          </div>

          <form
            onSubmit={(e) => {
              e.preventDefault();
              handleSend();
            }}
            className="flex gap-2 bg-slate-900 border border-slate-800 rounded-2xl p-2"
          >
            <input
              value={input}
              onChange={(e) => setInput(e.target.value)}
              disabled={isStreaming}
              placeholder="Hỏi AI Copilot về ESG, sổ cái, gian lận ML, giá cước hoặc khiếu nại…"
              className="flex-1 bg-transparent px-3 py-2 text-sm text-white placeholder:text-slate-500 focus:outline-none"
            />
            <button
              type="submit"
              disabled={!input.trim() || isStreaming}
              className="flex items-center gap-1.5 px-4 py-2 rounded-xl bg-emerald-500 hover:bg-emerald-400 disabled:opacity-40 text-slate-950 font-bold text-xs"
            >
              <Send className="w-3.5 h-3.5" /> Gửi
            </button>
          </form>
        </div>
      </div>
    </div>
  );
}
