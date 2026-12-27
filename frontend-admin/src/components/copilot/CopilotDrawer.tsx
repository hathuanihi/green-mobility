"use client";

import React, { useState } from "react";
import Link from "next/link";
import { usePathname } from "next/navigation";
import ReactMarkdown from "react-markdown";
import remarkGfm from "remark-gfm";
import { Bot, Send, X, ExternalLink, Sparkles } from "lucide-react";
import { useCopilotStream } from "@/hooks/useCopilotStream";
import CopilotToolTrace from "./CopilotToolTrace";
import CopilotInlineChart from "./CopilotInlineChart";

export default function CopilotDrawer() {
  const pathname = usePathname();
  const [open, setOpen] = useState(false);
  const [input, setInput] = useState("");
  const { messages, isStreaming, activeTools, sendMessage, resetChat } = useCopilotStream();

  // Hide floating button on the full-page AI Copilot screen
  if (pathname?.startsWith("/ai-copilot")) return null;

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!input.trim() || isStreaming) return;
    const text = input;
    setInput("");
    await sendMessage(text);
  };

  return (
    <>
      {!open && (
        <button
          onClick={() => setOpen(true)}
          className="fixed bottom-6 right-6 z-40 flex items-center gap-2 px-4 py-3 rounded-full bg-emerald-500 hover:bg-emerald-400 text-slate-950 font-bold text-xs shadow-xl shadow-emerald-950/50 transition"
          title="Mở nhanh AI Operations Copilot"
        >
          <Bot className="w-4 h-4" />
          <span>AI Copilot</span>
        </button>
      )}

      {open && (
        <div className="fixed bottom-5 right-5 z-50 w-[400px] max-w-[92vw] h-[560px] max-h-[82vh] flex flex-col rounded-2xl bg-slate-950 border border-emerald-500/30 shadow-2xl overflow-hidden">
          <div className="flex items-center justify-between px-4 py-3 bg-slate-900 border-b border-slate-800">
            <div className="flex items-center gap-2">
              <div className="w-7 h-7 rounded-lg bg-emerald-500/20 flex items-center justify-center text-emerald-400">
                <Sparkles className="w-4 h-4" />
              </div>
              <div>
                <p className="text-xs font-bold text-white">AI Operations Copilot</p>
                <p className="text-[10px] text-emerald-400">11 Read-Only Tools • SSE Live</p>
              </div>
            </div>
            <div className="flex items-center gap-1">
              <Link
                href="/ai-copilot"
                onClick={() => setOpen(false)}
                className="p-1.5 text-slate-400 hover:text-emerald-400 rounded-lg hover:bg-slate-800"
                title="Mở toàn màn hình"
              >
                <ExternalLink className="w-3.5 h-3.5" />
              </Link>
              <button
                onClick={() => resetChat()}
                className="px-2 py-1 text-[10px] text-slate-400 hover:text-white rounded-lg hover:bg-slate-800"
              >
                Mới
              </button>
              <button
                onClick={() => setOpen(false)}
                className="p-1.5 text-slate-400 hover:text-white rounded-lg hover:bg-slate-800"
              >
                <X className="w-4 h-4" />
              </button>
            </div>
          </div>

          <div className="flex-1 overflow-y-auto p-3 space-y-3 text-xs">
            {messages.length === 0 && (
              <div className="text-slate-400 bg-slate-900/60 border border-slate-800 rounded-xl p-3 space-y-2">
                <p>Hỏi nhanh số liệu ESG, kiểm toán sổ cái, cảnh báo ML, giá cước hoặc khiếu nại!</p>
                <div className="flex flex-wrap gap-1.5">
                  {["Tổng quan ESG", "Kiểm toán sổ cái", "Cảnh báo gian lận ML"].map((q) => (
                    <button
                      key={q}
                      onClick={() => sendMessage(q)}
                      className="px-2 py-1 rounded-lg bg-emerald-500/10 border border-emerald-500/30 text-emerald-300 text-[10px] hover:bg-emerald-500/20"
                    >
                      {q}
                    </button>
                  ))}
                </div>
              </div>
            )}

            {messages.map((m, i) => (
              <div
                key={m.id}
                className={`rounded-xl p-2.5 ${
                  m.role === "USER"
                    ? "bg-emerald-600 text-white ml-8"
                    : "bg-slate-900 border border-slate-800 text-slate-200 mr-4"
                }`}
              >
                {m.role === "ASSISTANT" && (
                  <CopilotToolTrace
                    activeTools={i === messages.length - 1 ? activeTools : []}
                    completedTools={m.toolCalls}
                  />
                )}
                <ReactMarkdown remarkPlugins={[remarkGfm]}>{m.content || (isStreaming ? "…" : "")}</ReactMarkdown>
                {m.role === "ASSISTANT" &&
                  m.charts.map((c, idx) => <CopilotInlineChart key={idx} chart={c} />)}
              </div>
            ))}
          </div>

          <form onSubmit={submit} className="p-2.5 bg-slate-900 border-t border-slate-800 flex gap-2">
            <input
              value={input}
              onChange={(e) => setInput(e.target.value)}
              placeholder="Nhập câu hỏi phân tích…"
              disabled={isStreaming}
              className="flex-1 bg-slate-950 border border-slate-800 rounded-xl px-3 py-2 text-xs text-slate-100 placeholder:text-slate-500 focus:outline-none focus:border-emerald-500/50"
            />
            <button
              type="submit"
              disabled={!input.trim() || isStreaming}
              className="px-3 py-2 rounded-xl bg-emerald-500 hover:bg-emerald-400 disabled:opacity-40 text-slate-950 font-semibold"
            >
              <Send className="w-3.5 h-3.5" />
            </button>
          </form>
        </div>
      )}
    </>
  );
}
