"use client";

import React from "react";
import { MessageSquare, Plus, Trash2 } from "lucide-react";
import { CopilotSessionItem } from "@/lib/copilotService";

export default function CopilotSessionList({
  sessions,
  activeSessionId,
  onSelect,
  onNew,
  onDelete,
}: {
  sessions: CopilotSessionItem[];
  activeSessionId: string | null;
  onSelect: (id: string) => void;
  onNew: () => void;
  onDelete: (id: string) => void;
}) {
  return (
    <div className="w-60 shrink-0 hidden lg:flex flex-col rounded-2xl bg-slate-900/60 border border-slate-800 p-3">
      <button
        onClick={onNew}
        className="w-full flex items-center justify-center gap-1.5 px-3 py-2 mb-3 rounded-xl bg-emerald-500/15 hover:bg-emerald-500/25 text-emerald-300 border border-emerald-500/30 text-xs font-semibold transition"
      >
        <Plus className="w-3.5 h-3.5" />
        Phiên mới
      </button>

      <div className="flex-1 overflow-y-auto space-y-1">
        {sessions.length === 0 ? (
          <p className="text-[11px] text-slate-500 text-center py-4">Chưa có lịch sử phiên</p>
        ) : (
          sessions.map((s) => {
            const active = s.id === activeSessionId;
            return (
              <div
                key={s.id}
                className={`group flex items-center justify-between gap-1 px-2.5 py-2 rounded-xl text-xs cursor-pointer transition ${
                  active
                    ? "bg-emerald-500/15 text-emerald-300 border border-emerald-500/30"
                    : "text-slate-400 hover:bg-slate-800/70 hover:text-slate-200 border border-transparent"
                }`}
                onClick={() => onSelect(s.id)}
              >
                <div className="flex items-center gap-2 min-w-0">
                  <MessageSquare className="w-3.5 h-3.5 shrink-0" />
                  <span className="truncate">{s.title}</span>
                </div>
                <button
                  type="button"
                  onClick={(e) => {
                    e.stopPropagation();
                    onDelete(s.id);
                  }}
                  className="opacity-0 group-hover:opacity-100 text-slate-500 hover:text-rose-400 p-0.5"
                  title="Xóa phiên"
                >
                  <Trash2 className="w-3 h-3" />
                </button>
              </div>
            );
          })
        )}
      </div>
    </div>
  );
}
