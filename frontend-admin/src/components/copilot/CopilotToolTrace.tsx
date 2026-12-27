"use client";

import React from "react";
import { CheckCircle2, Loader2 } from "lucide-react";
import { CopilotToolTraceItem } from "@/lib/copilotService";

export default function CopilotToolTrace({
  activeTools,
  completedTools,
}: {
  activeTools?: string[];
  completedTools: CopilotToolTraceItem[];
}) {
  if ((!activeTools || activeTools.length === 0) && completedTools.length === 0) {
    return null;
  }

  return (
    <div className="flex flex-wrap gap-1.5 mb-2">
      {activeTools?.map((tool) => (
        <span
          key={tool}
          className="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[10px] font-mono bg-amber-500/10 text-amber-300 border border-amber-500/20"
        >
          <Loader2 className="w-3 h-3 animate-spin" />
          {tool}…
        </span>
      ))}
      {completedTools.map((t, idx) => (
        <span
          key={`${t.toolName}-${idx}`}
          title={t.summary}
          className="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[10px] font-mono bg-emerald-500/10 text-emerald-300 border border-emerald-500/20"
        >
          <CheckCircle2 className="w-3 h-3" />
          {t.toolName} ({t.durationMs}ms)
        </span>
      ))}
    </div>
  );
}
