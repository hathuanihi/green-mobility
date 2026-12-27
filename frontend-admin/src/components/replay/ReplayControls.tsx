"use client";

import React from "react";
import { Pause, Play, RotateCcw } from "lucide-react";

export default function ReplayControls({
  totalPoints,
  currentIndex,
  isPlaying,
  speed,
  showRawGps,
  onTogglePlay,
  onReset,
  onSeek,
  onSpeedChange,
  onToggleRaw,
}: {
  totalPoints: number;
  currentIndex: number;
  isPlaying: boolean;
  speed: 1 | 2 | 5 | 10;
  showRawGps: boolean;
  onTogglePlay: () => void;
  onReset: () => void;
  onSeek: (idx: number) => void;
  onSpeedChange: (s: 1 | 2 | 5 | 10) => void;
  onToggleRaw: () => void;
}) {
  return (
    <div className="p-4 rounded-2xl bg-slate-900/60 border border-slate-800 space-y-3">
      <input
        type="range"
        min={0}
        max={Math.max(0, totalPoints - 1)}
        value={currentIndex}
        disabled={totalPoints <= 1}
        onChange={(e) => onSeek(Number(e.target.value))}
        className="w-full accent-emerald-500 cursor-pointer"
      />
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-2">
          <button
            onClick={onTogglePlay}
            disabled={totalPoints <= 1}
            className="flex items-center gap-1.5 px-4 py-2 rounded-xl bg-emerald-500 hover:bg-emerald-400 disabled:opacity-40 text-slate-950 font-bold text-xs"
          >
            {isPlaying ? <Pause className="w-4 h-4" /> : <Play className="w-4 h-4" />}
            {isPlaying ? "Tạm dừng" : "Phát Replay"}
          </button>
          <button
            onClick={onReset}
            className="p-2 rounded-xl bg-slate-800 hover:bg-slate-700 text-slate-300"
            title="Quay lại đầu"
          >
            <RotateCcw className="w-4 h-4" />
          </button>
          <span className="text-xs font-mono text-slate-400 ml-2">
            Điểm {totalPoints > 0 ? currentIndex + 1 : 0} / {totalPoints}
          </span>
        </div>

        <div className="flex items-center gap-3">
          <label className="flex items-center gap-1.5 text-xs text-slate-300 cursor-pointer">
            <input
              type="checkbox"
              checked={showRawGps}
              onChange={onToggleRaw}
              className="accent-amber-500"
            />
            Hiện Raw GPS (so sánh Kalman)
          </label>
          <div className="flex items-center bg-slate-950 border border-slate-800 rounded-xl p-1">
            {([1, 2, 5, 10] as const).map((s) => (
              <button
                key={s}
                onClick={() => onSpeedChange(s)}
                className={`px-2.5 py-1 rounded-lg text-xs font-semibold transition ${
                  speed === s ? "bg-emerald-500 text-slate-950" : "text-slate-400 hover:text-white"
                }`}
              >
                {s}x
              </button>
            ))}
          </div>
        </div>
      </div>
    </div>
  );
}
