"use client";

import React from "react";
import {
  ResponsiveContainer,
  AreaChart,
  Area,
  BarChart,
  Bar,
  PieChart,
  Pie,
  Cell,
  XAxis,
  YAxis,
  Tooltip,
  CartesianGrid,
} from "recharts";
import { CopilotChartPayload } from "@/lib/copilotService";

const COLORS = ["#10b981", "#06b6d4", "#f59e0b", "#8b5cf6", "#ec4899"];

export default function CopilotInlineChart({ chart }: { chart: CopilotChartPayload }) {
  if (!chart?.data || chart.data.length === 0) return null;

  return (
    <div className="mt-3 p-3 rounded-xl bg-slate-950/70 border border-slate-800">
      <p className="text-xs font-semibold text-emerald-400 mb-2">{chart.title}</p>
      <div className="h-52 w-full">
        <ResponsiveContainer width="100%" height="100%">
          {chart.chartType === "AREA" ? (
            <AreaChart data={chart.data}>
              <CartesianGrid strokeDasharray="3 3" stroke="#1e293b" />
              <XAxis dataKey={chart.xKey || "label"} tick={{ fill: "#94a3b8", fontSize: 10 }} />
              <YAxis tick={{ fill: "#94a3b8", fontSize: 10 }} />
              <Tooltip
                contentStyle={{ backgroundColor: "#0f172a", border: "1px solid #334155", fontSize: 11 }}
              />
              {chart.seriesKeys.map((key, idx) => (
                <Area
                  key={key}
                  type="monotone"
                  dataKey={key}
                  stroke={COLORS[idx % COLORS.length]}
                  fill={COLORS[idx % COLORS.length]}
                  fillOpacity={0.18}
                />
              ))}
            </AreaChart>
          ) : chart.chartType === "PIE" ? (
            <PieChart>
              <Pie
                data={chart.data}
                dataKey={chart.seriesKeys[0] || "value"}
                nameKey={chart.xKey || "label"}
                cx="50%"
                cy="50%"
                outerRadius={70}
                label={({ name }) => name}
              >
                {chart.data.map((_, idx) => (
                  <Cell key={idx} fill={COLORS[idx % COLORS.length]} />
                ))}
              </Pie>
              <Tooltip
                contentStyle={{ backgroundColor: "#0f172a", border: "1px solid #334155", fontSize: 11 }}
              />
            </PieChart>
          ) : (
            <BarChart data={chart.data}>
              <CartesianGrid strokeDasharray="3 3" stroke="#1e293b" />
              <XAxis dataKey={chart.xKey || "label"} tick={{ fill: "#94a3b8", fontSize: 10 }} />
              <YAxis tick={{ fill: "#94a3b8", fontSize: 10 }} />
              <Tooltip
                contentStyle={{ backgroundColor: "#0f172a", border: "1px solid #334155", fontSize: 11 }}
              />
              {chart.seriesKeys.map((key, idx) => (
                <Bar key={key} dataKey={key} fill={COLORS[idx % COLORS.length]} radius={[4, 4, 0, 0]} />
              ))}
            </BarChart>
          )}
        </ResponsiveContainer>
      </div>
    </div>
  );
}
