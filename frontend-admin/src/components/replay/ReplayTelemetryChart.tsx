"use client";

import React from "react";
import {
  ResponsiveContainer,
  ComposedChart,
  Area,
  Line,
  XAxis,
  YAxis,
  Tooltip,
  CartesianGrid,
  ReferenceLine,
} from "recharts";
import { ReplayPoint } from "@/lib/replayService";

export default function ReplayTelemetryChart({
  points,
  currentIndex,
}: {
  points: ReplayPoint[];
  currentIndex: number;
}) {
  if (points.length === 0) return null;

  const data = points.map((p, idx) => ({
    idx,
    time: new Date(p.timestamp).toLocaleTimeString("vi-VN", { hour12: false }),
    speedKmh: p.speedKmh,
    batteryPercent: p.batteryPercent ?? null,
  }));

  const currentLabel = data[currentIndex]?.time;

  return (
    <div className="p-4 rounded-2xl bg-slate-900/60 border border-slate-800">
      <h3 className="text-sm font-bold text-white mb-3">
        Biểu đồ Tốc độ (km/h) & Mức Pin (%) theo Thời gian
      </h3>
      <div className="h-56 w-full">
        <ResponsiveContainer width="100%" height="100%">
          <ComposedChart data={data}>
            <CartesianGrid strokeDasharray="3 3" stroke="#1e293b" />
            <XAxis dataKey="time" tick={{ fill: "#94a3b8", fontSize: 10 }} />
            <YAxis yAxisId="left" tick={{ fill: "#38bdf8", fontSize: 10 }} />
            <YAxis yAxisId="right" orientation="right" domain={[0, 100]} tick={{ fill: "#10b981", fontSize: 10 }} />
            <Tooltip
              contentStyle={{ backgroundColor: "#0f172a", border: "1px solid #334155", fontSize: 11 }}
            />
            {currentLabel && (
              <ReferenceLine yAxisId="left" x={currentLabel} stroke="#f59e0b" strokeWidth={2} />
            )}
            <Area
              yAxisId="left"
              type="monotone"
              dataKey="speedKmh"
              name="Tốc độ (km/h)"
              stroke="#38bdf8"
              fill="#38bdf8"
              fillOpacity={0.18}
            />
            <Line
              yAxisId="right"
              type="monotone"
              dataKey="batteryPercent"
              name="Pin (%)"
              stroke="#10b981"
              dot={false}
              strokeWidth={2}
            />
          </ComposedChart>
        </ResponsiveContainer>
      </div>
    </div>
  );
}
