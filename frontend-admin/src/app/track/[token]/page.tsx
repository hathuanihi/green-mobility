"use client";

import React, { useEffect, useRef, useState } from "react";
import { useParams } from "next/navigation";
import * as maplibregl from "maplibre-gl";
import { Leaf, ShieldCheck, Star, Clock, AlertCircle } from "lucide-react";
import { API_BASE_URL } from "@/lib/api";
import { getInitialMapStyle, CARTO_DARK_STYLE, isTileAuthOrLoadError } from "@/lib/mapStyle";

interface PublicShareView {
  tripCode: string;
  status: string;
  vehicleType: string;
  vehicleModel: string;
  maskedPlate: string;
  driverDisplayName: string;
  driverRating: number;
  pickupArea: string;
  dropoffArea: string;
  pickupLat: number;
  pickupLng: number;
  dropoffLat: number;
  dropoffLng: number;
  driverLat?: number | null;
  driverLng?: number | null;
  etaSeconds?: number | null;
  estimatedCo2SavedGrams?: number | null;
  expiresAt: string;
}

export default function PublicTrackPage() {
  const params = useParams();
  const token = String(params?.token || "");
  const [view, setView] = useState<PublicShareView | null>(null);
  const [expiredMsg, setExpiredMsg] = useState<string | null>(null);
  const mapElRef = useRef<HTMLDivElement>(null);
  const mapRef = useRef<maplibregl.Map | null>(null);
  const driverMarkerRef = useRef<maplibregl.Marker | null>(null);

  useEffect(() => {
    if (!token) return;
    let active = true;

    const poll = async () => {
      try {
        const res = await fetch(`${API_BASE_URL}/trips/share/${encodeURIComponent(token)}`, {
          cache: "no-store",
        });
        const json = await res.json();
        if (!active) return;
        if (!res.ok) {
          setExpiredMsg(json?.message || "Liên kết chia sẻ hành trình đã hết hạn hoặc không tồn tại.");
          return;
        }
        setExpiredMsg(null);
        setView(json.data);
      } catch {
        if (active) setExpiredMsg("Không thể kết nối máy chủ theo dõi hành trình.");
      }
    };

    poll();
    const timer = setInterval(poll, 5000);
    return () => {
      active = false;
      clearInterval(timer);
    };
  }, [token]);

  useEffect(() => {
    if (!view || !mapElRef.current || mapRef.current) return;
    const { style: initialStyle, isFallback } = getInitialMapStyle();
    let fallbackApplied = isFallback;

    maplibregl.setWorkerUrl("/maplibre/maplibre-gl-worker.mjs");
    const map = new maplibregl.Map({
      container: mapElRef.current,
      style: initialStyle,
      center: [view.driverLng ?? view.pickupLng, view.driverLat ?? view.pickupLat],
      zoom: 13.5,
      attributionControl: false,
    });
    map.on("error", (e) => {
      if (!fallbackApplied && isTileAuthOrLoadError(e)) {
        fallbackApplied = true;
        map.setStyle(CARTO_DARK_STYLE);
      }
    });
    map.on("load", () => {
      new maplibregl.Marker({ color: "#10b981" }).setLngLat([view.pickupLng, view.pickupLat]).addTo(map);
      new maplibregl.Marker({ color: "#ef4444" }).setLngLat([view.dropoffLng, view.dropoffLat]).addTo(map);
    });
    mapRef.current = map;

    return () => {
      driverMarkerRef.current?.remove();
      driverMarkerRef.current = null;
      map.remove();
      mapRef.current = null;
    };
  }, [view?.tripCode]);

  useEffect(() => {
    if (!mapRef.current || view?.driverLat == null || view?.driverLng == null) return;
    if (!driverMarkerRef.current) {
      driverMarkerRef.current = new maplibregl.Marker({ color: "#06b6d4" })
        .setLngLat([view.driverLng, view.driverLat])
        .addTo(mapRef.current);
    } else {
      driverMarkerRef.current.setLngLat([view.driverLng, view.driverLat]);
    }
  }, [view?.driverLat, view?.driverLng]);

  if (expiredMsg) {
    return (
      <div className="min-h-screen bg-slate-950 text-slate-100 flex items-center justify-center p-6">
        <div className="max-w-md w-full rounded-2xl bg-slate-900 border border-slate-800 p-6 text-center space-y-3">
          <AlertCircle className="w-10 h-10 text-amber-400 mx-auto" />
          <h1 className="font-bold text-lg">Liên kết không khả dụng</h1>
          <p className="text-sm text-slate-400">{expiredMsg}</p>
        </div>
      </div>
    );
  }

  if (!view) {
    return (
      <div className="min-h-screen bg-slate-950 text-slate-400 flex items-center justify-center text-sm">
        Đang tải hành trình trực tiếp…
      </div>
    );
  }

  return (
    <div className="min-h-screen bg-slate-950 text-slate-100 p-4 max-w-2xl mx-auto space-y-4">
      <div className="flex items-center justify-between bg-slate-900 border border-slate-800 rounded-2xl p-4">
        <div className="flex items-center gap-2.5">
          <div className="w-9 h-9 rounded-xl bg-emerald-500/20 flex items-center justify-center text-emerald-400">
            <Leaf className="w-5 h-5" />
          </div>
          <div>
            <p className="font-bold text-sm">Green Mobility • Chia sẻ Hành trình</p>
            <p className="text-[11px] text-slate-400 font-mono">{view.tripCode} • {view.status}</p>
          </div>
        </div>
        <span className="inline-flex items-center gap-1 px-2 py-1 rounded-full bg-emerald-500/10 text-emerald-300 text-[10px] font-semibold">
          <ShieldCheck className="w-3 h-3" /> Đã ẩn PII
        </span>
      </div>

      <div ref={mapElRef} className="w-full h-[360px] rounded-2xl border border-slate-800" />

      <div className="bg-slate-900 border border-slate-800 rounded-2xl p-4 space-y-3 text-xs">
        <div className="flex items-center justify-between">
          <div>
            <p className="font-bold text-white text-sm">{view.driverDisplayName}</p>
            <p className="text-slate-400">
              {view.vehicleModel} • <span className="font-mono text-emerald-300">{view.maskedPlate}</span>
            </p>
          </div>
          <div className="flex items-center gap-1 text-amber-400 font-bold">
            <Star className="w-4 h-4 fill-amber-400" /> {view.driverRating.toFixed(1)}
          </div>
        </div>

        <div className="grid grid-cols-2 gap-3 pt-2 border-t border-slate-800">
          <div>
            <p className="text-slate-500">Khu vực đón</p>
            <p className="text-slate-200">{view.pickupArea}</p>
          </div>
          <div>
            <p className="text-slate-500">Khu vực trả</p>
            <p className="text-slate-200">{view.dropoffArea}</p>
          </div>
        </div>

        <div className="flex items-center justify-between pt-2 border-t border-slate-800">
          <span className="inline-flex items-center gap-1 text-cyan-300">
            <Clock className="w-3.5 h-3.5" />
            ETA: {view.etaSeconds != null ? `~${Math.max(1, Math.round(view.etaSeconds / 60))} phút` : "Đang cập nhật"}
          </span>
          <span className="text-emerald-400 font-semibold">
            CO₂ giảm dự kiến: {view.estimatedCo2SavedGrams ?? 0} g
          </span>
        </div>
      </div>
    </div>
  );
}
