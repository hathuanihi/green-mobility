"use client";

import React, { useEffect, useState } from "react";
import Link from "next/link";
import { useParams } from "next/navigation";
import { ArrowLeft, AlertTriangle, MapPinOff } from "lucide-react";
import Header from "@/components/layout/Header";
import ReplayMapCanvas from "@/components/replay/ReplayMapCanvas";
import ReplayTelemetryChart from "@/components/replay/ReplayTelemetryChart";
import ReplayControls from "@/components/replay/ReplayControls";
import { useTripReplay } from "@/hooks/useTripReplay";
import { TripReplayData, fetchTripReplay } from "@/lib/replayService";
import {
  getFraudAlertTitle,
  getDetectionSourceLabel,
  getResolutionStatusLabel,
} from "@/lib/fraudLabels";

export default function TripReplayPage() {
  const params = useParams();
  const tripId = String(params?.id || "");
  const [replay, setReplay] = useState<TripReplayData | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [showRawGps, setShowRawGps] = useState(true);

  const player = useTripReplay(replay?.points.length || 0);

  useEffect(() => {
    if (!tripId) return;
    fetchTripReplay(tripId)
      .then(setReplay)
      .catch((e) => setError(e?.response?.data?.message || "Không tải được dữ liệu Replay"));
  }, [tripId]);

  if (error) {
    return (
      <div className="max-w-4xl mx-auto py-12 text-center space-y-4">
        <p className="text-rose-400 text-sm">{error}</p>
        <Link href="/trips" className="text-emerald-400 text-xs underline">
          Quay lại danh sách chuyến đi
        </Link>
      </div>
    );
  }

  if (!replay) {
    return <div className="p-12 text-center text-slate-400 text-sm">Đang tải dữ liệu hành trình GPS…</div>;
  }

  return (
    <div className="space-y-5 max-w-7xl mx-auto pb-12">
      <div className="flex items-center gap-3">
        <Link
          href="/trips"
          className="p-2 rounded-xl bg-slate-900 border border-slate-800 text-slate-300 hover:text-white"
        >
          <ArrowLeft className="w-4 h-4" />
        </Link>
        <Header
          title={`GPS Replay — ${replay.tripCode}`}
          description={`${replay.pickupAddress} → ${replay.dropoffAddress}`}
        />
      </div>

      <div className="grid grid-cols-2 md:grid-cols-5 gap-3 text-xs">
        <div className="p-3.5 rounded-xl bg-slate-900/60 border border-slate-800">
          <p className="text-slate-400">Số điểm GPS</p>
          <p className="text-lg font-bold text-white">{replay.stats.totalPoints}</p>
        </div>
        <div className="p-3.5 rounded-xl bg-slate-900/60 border border-slate-800">
          <p className="text-slate-400">Tốc độ TB / Max</p>
          <p className="text-lg font-bold text-cyan-400">
            {replay.stats.avgSpeedKmh} / {replay.stats.maxSpeedKmh} <span className="text-[10px]">km/h</span>
          </p>
        </div>
        <div className="p-3.5 rounded-xl bg-slate-900/60 border border-slate-800">
          <p className="text-slate-400">Pin đầu → cuối</p>
          <p className="text-lg font-bold text-emerald-400">
            {replay.stats.batteryStart ?? "—"}% → {replay.stats.batteryEnd ?? "—"}%
          </p>
        </div>
        <div className="p-3.5 rounded-xl bg-slate-900/60 border border-slate-800">
          <p className="text-slate-400">Điểm Mock GPS</p>
          <p className={`text-lg font-bold ${replay.stats.mockPointCount > 0 ? "text-rose-400" : "text-slate-300"}`}>
            {replay.stats.mockPointCount}
          </p>
        </div>
        <div className="p-3.5 rounded-xl bg-slate-900/60 border border-slate-800">
          <p className="text-slate-400">CO₂ giảm</p>
          <p className="text-lg font-bold text-emerald-400">{replay.stats.co2SavedGrams} g</p>
        </div>
      </div>

      {!replay.stats.hasTelemetry ? (
        <div className="p-10 rounded-2xl bg-slate-900/60 border border-dashed border-slate-800 text-center space-y-2">
          <MapPinOff className="w-8 h-8 text-slate-500 mx-auto" />
          <p className="text-sm text-slate-300">Chuyến đi này chưa có chuỗi tọa độ GPS chi tiết trong MongoDB.</p>
          <p className="text-xs text-slate-500">Vẫn hiển thị tuyến dự kiến trên bản đồ bên dưới.</p>
        </div>
      ) : null}

      <ReplayMapCanvas replay={replay} currentIndex={player.currentIndex} showRawGps={showRawGps} />

      <ReplayControls
        totalPoints={replay.points.length}
        currentIndex={player.currentIndex}
        isPlaying={player.isPlaying}
        speed={player.speed}
        showRawGps={showRawGps}
        onTogglePlay={player.togglePlay}
        onReset={player.reset}
        onSeek={player.setCurrentIndex}
        onSpeedChange={player.setSpeed}
        onToggleRaw={() => setShowRawGps((v) => !v)}
      />

      <ReplayTelemetryChart points={replay.points} currentIndex={player.currentIndex} />

      {replay.fraudMarkers.length > 0 && (
        <div className="p-4 rounded-2xl bg-rose-950/20 border border-rose-500/30 space-y-2">
          <h3 className="flex items-center gap-2 text-sm font-bold text-rose-300">
            <AlertTriangle className="w-4 h-4" /> Cảnh báo Gian lận Gắn với Chuyến đi ({replay.fraudMarkers.length})
          </h3>
          {replay.fraudMarkers.map((m) => (
            <div key={m.alertId} className="text-xs text-rose-200/90 flex items-center justify-between">
              <span>
                <strong>{getFraudAlertTitle(m.alertType)}</strong> • Nguồn:{" "}
                {getDetectionSourceLabel(m.detectionSource)} • Mức rủi ro: {m.riskScore}%
              </span>
              <span className="text-[11px] font-medium px-2 py-0.5 rounded bg-rose-500/20">
                {getResolutionStatusLabel(m.resolutionStatus)}
              </span>
            </div>
          ))}
        </div>
      )}
    </div>
  );
}
