"use client";

import React, { useEffect, useRef, useState } from "react";
import Link from "next/link";
import * as maplibregl from "maplibre-gl";
import {
  X,
  Car,
  User,
  Phone,
  Star,
  Leaf,
  AlertCircle,
  CreditCard,
  TrendingUp,
  Play,
  Pause,
  CheckCircle2,
  ExternalLink,
  Navigation,
} from "lucide-react";
import { Trip, TripSimulationStatus } from "@/types";
import { VEHICLE_TYPE_LABELS, isActiveTrip } from "@/constants";
import { formatCurrency, formatDateTime, calculateCarbonEquivalents } from "@/lib/formatters";
import { getInitialMapStyle, CARTO_DARK_STYLE, isTileAuthOrLoadError } from "@/lib/mapStyle";
import { decodePolylineToLngLat, anchorRouteEndpoints, splitRouteAtPosition } from "@/lib/polyline";
import {
  fetchTripSimulation,
  fetchTripTracking,
  toggleTripSimulation,
  TripTrackingSnapshot,
} from "@/lib/tripService";
import TripStatusBadge from "./TripStatusBadge";

interface TripDetailModalProps {
  trip: Trip | null;
  onClose: () => void;
}

export default function TripDetailModal({ trip, onClose }: TripDetailModalProps) {
  const mapContainerRef = useRef<HTMLDivElement>(null);
  const mapRef = useRef<maplibregl.Map | null>(null);
  const endpointMarkersRef = useRef<maplibregl.Marker[]>([]);
  const driverMarkerRef = useRef<{
    marker: maplibregl.Marker;
    el: HTMLDivElement;
    lngLat: [number, number];
    rafId?: number;
  } | null>(null);
  const fittedRef = useRef(false);

  const [tracking, setTracking] = useState<TripTrackingSnapshot | null>(null);
  const [simulation, setSimulation] = useState<TripSimulationStatus | null>(null);
  const [isTogglingSim, setIsTogglingSim] = useState(false);

  const active = trip ? isActiveTrip(trip.status) : false;

  useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") onClose();
    };
    window.addEventListener("keydown", handleKeyDown);
    return () => window.removeEventListener("keydown", handleKeyDown);
  }, [onClose]);

  // Live poll tracking & simulation while modal is open for active trips
  useEffect(() => {
    if (!trip) return;
    fittedRef.current = false;
    setTracking(null);
    setSimulation(null);

    if (!active) return;

    let cancelled = false;
    const poll = async () => {
      try {
        const [tr, sim] = await Promise.all([
          fetchTripTracking(trip.tripId).catch(() => null),
          fetchTripSimulation(trip.tripId).catch(() => null),
        ]);
        if (cancelled) return;
        if (tr) setTracking(tr);
        if (sim) setSimulation(sim);
      } catch {
        // ignore transient poll errors
      }
    };

    poll();
    const interval = setInterval(poll, 1000);
    return () => {
      cancelled = true;
      clearInterval(interval);
    };
  }, [trip?.tripId, active]);

  // Initialize MapLibre GL mini-map inside modal
  useEffect(() => {
    if (!trip || !mapContainerRef.current) return;

    const { style: initialStyle, isFallback } = getInitialMapStyle();
    let fallbackApplied = isFallback;

    let map: maplibregl.Map;
    try {
      maplibregl.setWorkerUrl("/maplibre/maplibre-gl-worker.mjs");
      map = new maplibregl.Map({
        container: mapContainerRef.current,
        style: initialStyle,
        center: [trip.pickupLng || 106.700981, trip.pickupLat || 10.77653],
        zoom: 13.5,
        attributionControl: false,
      });
      map.addControl(new maplibregl.NavigationControl({ showCompass: false }), "top-right");
      map.on("error", (e) => {
        if (!fallbackApplied && isTileAuthOrLoadError(e)) {
          fallbackApplied = true;
          map.setStyle(CARTO_DARK_STYLE);
        }
      });
      mapRef.current = map;
    } catch {
      return;
    }

    return () => {
      if (driverMarkerRef.current) {
        if (driverMarkerRef.current.rafId) cancelAnimationFrame(driverMarkerRef.current.rafId);
        driverMarkerRef.current.marker.remove();
        driverMarkerRef.current = null;
      }
      endpointMarkersRef.current.forEach((m) => m.remove());
      endpointMarkersRef.current = [];
      if (mapRef.current) {
        try {
          mapRef.current.remove();
        } catch {
          // ignore cleanup error
        }
        mapRef.current = null;
      }
    };
  }, [trip?.tripId]);

  // Render anchored connecting route lines + 60fps gliding Driver marker + exact endpoint pins
  useEffect(() => {
    const map = mapRef.current;
    if (!map || !trip) return;

    const updateRouteSources = (
      anchoredCoords: [number, number][],
      currentPos: [number, number] | null,
      lineColor: string
    ): [number, number] | null => {
      const { snappedPos, traveled, remaining } = splitRouteAtPosition(anchoredCoords, currentPos);
      (map.getSource("modal-route-traveled") as maplibregl.GeoJSONSource | undefined)?.setData({
        type: "FeatureCollection",
        features:
          traveled.length >= 2
            ? [{ type: "Feature", properties: {}, geometry: { type: "LineString", coordinates: traveled } }]
            : [],
      });
      (map.getSource("modal-route-remaining") as maplibregl.GeoJSONSource | undefined)?.setData({
        type: "FeatureCollection",
        features:
          remaining.length >= 2
            ? [{ type: "Feature", properties: { color: lineColor }, geometry: { type: "LineString", coordinates: remaining } }]
            : [],
      });
      return snappedPos ?? currentPos;
    };

    const render = () => {
      const emptyFC: GeoJSON.FeatureCollection = { type: "FeatureCollection", features: [] };
      const ensureSource = (id: string) => {
        if (!map.getSource(id)) {
          map.addSource(id, { type: "geojson", data: emptyFC });
        }
      };

      try {
        ensureSource("modal-route-preview");
        ensureSource("modal-route-traveled");
        ensureSource("modal-route-remaining");

        if (!map.getLayer("modal-route-preview-layer")) {
          map.addLayer({
            id: "modal-route-preview-layer",
            type: "line",
            source: "modal-route-preview",
            layout: { "line-join": "round", "line-cap": "round" },
            paint: {
              "line-color": "#06b6d4",
              "line-width": 3,
              "line-opacity": 0.65,
              "line-dasharray": [2, 2],
            },
          });
        }
        if (!map.getLayer("modal-route-traveled-layer")) {
          map.addLayer({
            id: "modal-route-traveled-layer",
            type: "line",
            source: "modal-route-traveled",
            layout: { "line-join": "round", "line-cap": "round" },
            paint: {
              "line-color": "#94a3b8",
              "line-width": 4,
              "line-opacity": 0.55,
              "line-dasharray": [1.5, 1.5],
            },
          });
        }
        if (!map.getLayer("modal-route-casing")) {
          map.addLayer({
            id: "modal-route-casing",
            type: "line",
            source: "modal-route-remaining",
            layout: { "line-join": "round", "line-cap": "round" },
            paint: { "line-color": "#0f172a", "line-width": 8, "line-opacity": 0.9 },
          });
        }
        if (!map.getLayer("modal-route-remaining-layer")) {
          map.addLayer({
            id: "modal-route-remaining-layer",
            type: "line",
            source: "modal-route-remaining",
            layout: { "line-join": "round", "line-cap": "round" },
            paint: {
              "line-color": ["coalesce", ["get", "color"], "#00d285"],
              "line-width": 4.8,
              "line-opacity": 0.95,
            },
          });
        }
      } catch {
        return;
      }

      const liveStatus = tracking?.status || trip.status;
      const isLeg1 = liveStatus === "MATCHED" || liveStatus === "DRIVER_ARRIVING";
      const isInTrip = liveStatus === "IN_TRIP";

      const pickupPos: [number, number] | null =
        trip.pickupLng && trip.pickupLat ? [trip.pickupLng, trip.pickupLat] : null;
      const dropoffPos: [number, number] | null =
        trip.dropoffLng && trip.dropoffLat ? [trip.dropoffLng, trip.dropoffLat] : null;
      const driverLat = simulation?.driverLat ?? tracking?.tracking?.driverLat;
      const driverLng = simulation?.driverLng ?? tracking?.tracking?.driverLng;
      const driverPos: [number, number] | null =
        driverLng != null && driverLat != null ? [driverLng, driverLat] : null;

      const decoded = decodePolylineToLngLat(tracking?.tracking?.routePolyline);
      const anchoredCoords = isLeg1
        ? anchorRouteEndpoints(decoded, driverPos, pickupPos)
        : anchorRouteEndpoints(decoded, pickupPos, dropoffPos);
      const lineColor = isLeg1 ? "#f59e0b" : "#00d285";

      (map.getSource("modal-route-preview") as maplibregl.GeoJSONSource | undefined)?.setData({
        type: "FeatureCollection",
        features:
          !isInTrip && active && pickupPos && dropoffPos
            ? [{ type: "Feature", properties: {}, geometry: { type: "LineString", coordinates: [pickupPos, dropoffPos] } }]
            : [],
      });

      // Endpoint markers centered directly ON route endpoints
      endpointMarkersRef.current.forEach((m) => m.remove());
      endpointMarkersRef.current = [];

      if (pickupPos) {
        const el = document.createElement("div");
        el.style.zIndex = "20";
        el.innerHTML = isLeg1
          ? `<div class="relative flex items-center justify-center">
               <div class="absolute -top-7 left-1/2 -translate-x-1/2 px-2 py-0.5 rounded-full bg-sky-500/95 border border-white text-white text-[10px] font-bold shadow whitespace-nowrap pointer-events-none">👤 Khách (Đón)</div>
               <div class="w-4 h-4 rounded-full bg-sky-400 border-2 border-white shadow-md"></div>
             </div>`
          : `<div class="relative flex items-center justify-center">
               <div class="absolute -top-7 left-1/2 -translate-x-1/2 px-2 py-0.5 rounded-full bg-emerald-600/95 border border-white text-white text-[10px] font-bold shadow whitespace-nowrap pointer-events-none">📍 Điểm đón</div>
               <div class="w-4 h-4 rounded-full bg-emerald-400 border-2 border-white shadow-md"></div>
             </div>`;
        endpointMarkersRef.current.push(
          new maplibregl.Marker({ element: el, anchor: "center" }).setLngLat(pickupPos).addTo(map)
        );
      }

      if (dropoffPos) {
        const el = document.createElement("div");
        el.style.zIndex = "20";
        el.innerHTML = `
          <div class="relative flex items-center justify-center">
            <div class="absolute -top-7 left-1/2 -translate-x-1/2 px-2 py-0.5 rounded-full bg-rose-500/95 border border-white text-white text-[10px] font-bold shadow whitespace-nowrap pointer-events-none">🏁 Điểm trả</div>
            <div class="w-4 h-4 rounded-full bg-rose-500 border-2 border-white shadow-md"></div>
          </div>
        `;
        endpointMarkersRef.current.push(
          new maplibregl.Marker({ element: el, anchor: "center" }).setLngLat(dropoffPos).addTo(map)
        );
      }

      // 60fps gliding driver marker snapped onto route
      if (active && driverPos) {
        const isMoving = simulation?.status === "RUNNING";
        const vehicleEmoji =
          trip.vehicleType === "ELECTRIC_MOTORBIKE"
            ? "🛵"
            : trip.vehicleType === "ELECTRIC_CAR_7SEAT"
            ? "🚙"
            : "🚗";
        const split = splitRouteAtPosition(anchoredCoords, driverPos);
        const targetPos = split.snappedPos ?? driverPos;
        const markerHtml = `
          <div class="relative flex items-center justify-center">
            ${isMoving ? `<div class="w-9 h-9 rounded-full bg-emerald-400/30 animate-ping absolute pointer-events-none"></div>` : ""}
            <div class="w-8 h-8 rounded-full border-2 ${isInTrip ? "bg-emerald-500/40 border-emerald-300" : "bg-amber-500/40 border-amber-300"} flex items-center justify-center shadow-lg">
              <span class="text-xs">${isInTrip ? `${vehicleEmoji}👤` : vehicleEmoji}</span>
            </div>
          </div>
        `;

        if (!driverMarkerRef.current) {
          const el = document.createElement("div");
          el.style.zIndex = "30";
          el.innerHTML = markerHtml;
          const marker = new maplibregl.Marker({ element: el, anchor: "center" })
            .setLngLat(targetPos)
            .addTo(map);
          driverMarkerRef.current = { marker, el, lngLat: targetPos };
          updateRouteSources(anchoredCoords, targetPos, lineColor);
        } else {
          const dm = driverMarkerRef.current;
          dm.el.innerHTML = markerHtml;
          const [fromLng, fromLat] = dm.lngLat;
          const [toLng, toLat] = targetPos;
          const moved = Math.abs(toLng - fromLng) > 1e-6 || Math.abs(toLat - fromLat) > 1e-6;

          if (dm.rafId) {
            cancelAnimationFrame(dm.rafId);
            dm.rafId = undefined;
          }

          if (moved) {
            const startTime = performance.now();
            const durationMs = 880;
            const step = (now: number) => {
              const t = Math.min(1, (now - startTime) / durationMs);
              const curLng = fromLng + (toLng - fromLng) * t;
              const curLat = fromLat + (toLat - fromLat) * t;
              const snapped = updateRouteSources(anchoredCoords, [curLng, curLat], lineColor) ?? [curLng, curLat];
              dm.lngLat = snapped;
              dm.marker.setLngLat(snapped);
              if (t < 1) {
                dm.rafId = requestAnimationFrame(step);
              } else {
                dm.rafId = undefined;
              }
            };
            dm.rafId = requestAnimationFrame(step);
          } else {
            dm.marker.setLngLat(targetPos);
            updateRouteSources(anchoredCoords, targetPos, lineColor);
          }
        }
      } else {
        updateRouteSources(anchoredCoords, null, lineColor);
      }

      if (!fittedRef.current) {
        fittedRef.current = true;
        const bounds = new maplibregl.LngLatBounds();
        if (pickupPos) bounds.extend(pickupPos);
        if (dropoffPos) bounds.extend(dropoffPos);
        if (driverPos) bounds.extend(driverPos);
        anchoredCoords.forEach((c) => bounds.extend(c));
        if (!bounds.isEmpty()) {
          map.fitBounds(bounds, { padding: 52, maxZoom: 15, duration: 400 });
        }
      }
    };

    if (map.isStyleLoaded()) {
      map.resize();
      render();
    } else {
      map.once("load", () => {
        map.resize();
        render();
      });
    }
  }, [trip, tracking, simulation, active]);

  const handleToggleSimulation = async () => {
    if (!trip || isTogglingSim) return;
    setIsTogglingSim(true);
    try {
      const updated = await toggleTripSimulation(trip.tripId);
      if (updated) setSimulation(updated);
    } finally {
      setIsTogglingSim(false);
    }
  };

  if (!trip) return null;

  const { treeDays, ledHours } = calculateCarbonEquivalents(trip.co2SavedGrams);
  const liveStatus = tracking?.status || trip.status;
  const canSimulate =
    liveStatus === "MATCHED" || liveStatus === "DRIVER_ARRIVING" || liveStatus === "IN_TRIP";
  const driverLat = simulation?.driverLat ?? tracking?.tracking?.driverLat;
  const driverLng = simulation?.driverLng ?? tracking?.tracking?.driverLng;
  const customerLat =
    simulation?.customerLat ?? (liveStatus === "IN_TRIP" ? driverLat : trip.pickupLat);
  const customerLng =
    simulation?.customerLng ?? (liveStatus === "IN_TRIP" ? driverLng : trip.pickupLng);

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-slate-950/80 backdrop-blur-sm animate-in fade-in duration-200">
      <div className="relative w-full max-w-3xl max-h-[92vh] overflow-y-auto bg-slate-900 border border-slate-800 rounded-2xl shadow-2xl p-6 text-slate-200">
        {/* Header */}
        <div className="flex items-center justify-between border-b border-slate-800 pb-4 mb-5">
          <div className="flex items-center gap-3">
            <div className="w-10 h-10 rounded-xl bg-emerald-500/10 border border-emerald-500/30 flex items-center justify-center text-emerald-400">
              <TrendingUp className="w-5 h-5" />
            </div>
            <div>
              <div className="flex items-center gap-2">
                <h3 className="text-lg font-bold text-white tracking-tight">{trip.tripCode}</h3>
                <TripStatusBadge status={liveStatus as Trip["status"]} size="sm" />
              </div>
              <p className="text-xs text-slate-400">
                Khởi tạo lúc: {formatDateTime(trip.requestedAt)}
              </p>
            </div>
          </div>
          <div className="flex items-center gap-2">
            {active && (
              <Link
                href={`/trips/live-tracking?tripId=${trip.tripId}`}
                onClick={onClose}
                className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-emerald-500/15 hover:bg-emerald-500/25 border border-emerald-500/40 text-emerald-300 text-xs font-semibold transition"
              >
                <Navigation className="w-3.5 h-3.5" />
                <span>Mở Live Tracking</span>
                <ExternalLink className="w-3 h-3" />
              </Link>
            )}
            <button
              onClick={onClose}
              className="p-2 rounded-lg text-slate-400 hover:text-white hover:bg-slate-800 transition"
            >
              <X className="w-5 h-5" />
            </button>
          </div>
        </div>

        <div className="space-y-5">
          {/* Embedded Live Tracking Map with Route Connectors ("điểm nối tương ứng") */}
          <div className="rounded-2xl overflow-hidden border border-slate-800 bg-slate-950">
            <div className="px-4 py-2.5 bg-slate-900/80 border-b border-slate-800 flex items-center justify-between text-xs">
              <div className="flex items-center gap-2">
                <span
                  className={`w-2 h-2 rounded-full ${
                    active ? "bg-emerald-400 animate-pulse" : "bg-cyan-400"
                  }`}
                />
                <span className="font-bold text-white">
                  {active ? "Bản đồ Live Tracking & Điểm nối lộ trình" : "Lộ trình chuyến đi"}
                </span>
              </div>
              {active && simulation && (
                <span className="font-mono text-[11px] text-emerald-400 font-semibold">
                  {Math.round((simulation.progress ?? 0) * 100)}% • ETA{" "}
                  {simulation.remainingEtaSeconds === 0
                    ? "0 phút"
                    : `${Math.max(1, Math.ceil(simulation.remainingEtaSeconds / 60))} phút`}
                </span>
              )}
            </div>

            <div ref={mapContainerRef} className="w-full h-[270px]" />

            {/* Live Coordinates + Play/Pause Controls inside Modal */}
            {active && (
              <div className="p-3.5 bg-slate-900/90 border-t border-slate-800 space-y-2.5 text-xs">
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-2 text-[11px]">
                  <div className="flex items-center justify-between bg-slate-950/70 px-3 py-1.5 rounded-lg border border-slate-800">
                    <span className="text-slate-400">
                      {trip.vehicleType === "ELECTRIC_MOTORBIKE"
                        ? "🛵"
                        : trip.vehicleType === "ELECTRIC_CAR_7SEAT"
                        ? "🚙"
                        : "🚗"}{" "}
                      Tài xế:
                    </span>
                    <span className="font-mono text-slate-200">
                      {driverLat != null && driverLng != null
                        ? `${driverLat.toFixed(5)}, ${driverLng.toFixed(5)}`
                        : "Đang đồng bộ..."}
                    </span>
                  </div>
                  <div className="flex items-center justify-between bg-slate-950/70 px-3 py-1.5 rounded-lg border border-slate-800">
                    <span className="text-slate-400">
                      👤 Khách ({liveStatus === "IN_TRIP" ? "cùng xe" : "điểm đón"}):
                    </span>
                    <span className="font-mono text-sky-300">
                      {customerLat != null && customerLng != null
                        ? `${customerLat.toFixed(5)}, ${customerLng.toFixed(5)}`
                        : "—"}
                    </span>
                  </div>
                </div>

                {canSimulate && (
                  <div className="flex items-center gap-3">
                    <div className="flex-1 space-y-1">
                      <div className="flex items-center justify-between text-[11px]">
                        <span className="text-slate-400">Mô phỏng di chuyển (1 phút = 1 giây)</span>
                        <span className="font-mono text-emerald-400">
                          {simulation?.totalDemoSeconds
                            ? `${simulation.elapsedDemoSeconds.toFixed(1)}s / ${simulation.totalDemoSeconds.toFixed(1)}s`
                            : "Sẵn sàng"}
                        </span>
                      </div>
                      <div className="w-full h-1.5 rounded-full bg-slate-800 overflow-hidden">
                        <div
                          className="h-full bg-emerald-400 transition-all duration-300"
                          style={{ width: `${Math.round((simulation?.progress ?? 0) * 100)}%` }}
                        />
                      </div>
                    </div>

                    {simulation?.status === "ARRIVED_DESTINATION" ? (
                      <span className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl bg-emerald-500/15 border border-emerald-500/30 text-emerald-300 text-xs font-semibold shrink-0">
                        <CheckCircle2 className="w-4 h-4" />
                        <span>Đã tới đích</span>
                      </span>
                    ) : (
                      <button
                        onClick={handleToggleSimulation}
                        disabled={isTogglingSim}
                        className={`inline-flex items-center gap-1.5 px-4 py-2 rounded-xl text-xs font-bold transition shrink-0 ${
                          simulation?.status === "RUNNING"
                            ? "bg-amber-500 hover:bg-amber-400 text-slate-950"
                            : "bg-emerald-500 hover:bg-emerald-400 text-slate-950"
                        }`}
                      >
                        {simulation?.status === "RUNNING" ? (
                          <>
                            <Pause className="w-3.5 h-3.5" />
                            <span>Tạm dừng</span>
                          </>
                        ) : (
                          <>
                            <Play className="w-3.5 h-3.5" />
                            <span>{(simulation?.progress ?? 0) > 0 ? "Tiếp tục" : "Chạy mô phỏng"}</span>
                          </>
                        )}
                      </button>
                    )}
                  </div>
                )}
              </div>
            )}
          </div>

          {/* Route Section */}
          <div className="bg-slate-950/50 border border-slate-800/80 rounded-xl p-4">
            <h4 className="text-xs font-semibold text-slate-400 uppercase tracking-wider mb-3">
              Lộ trình di chuyển
            </h4>
            <div className="space-y-3 relative pl-6 before:absolute before:left-2.5 before:top-2 before:bottom-2 before:w-0.5 before:bg-gradient-to-b before:from-emerald-400 before:to-cyan-500">
              <div className="relative">
                <span className="absolute -left-6 top-1 w-3 h-3 rounded-full bg-emerald-400 border-2 border-slate-900" />
                <p className="text-xs text-slate-400 font-medium">Điểm đón khách</p>
                <p className="text-sm font-semibold text-white">{trip.pickupAddress}</p>
              </div>
              <div className="relative">
                <span className="absolute -left-6 top-1 w-3 h-3 rounded-full bg-cyan-400 border-2 border-slate-900" />
                <p className="text-xs text-slate-400 font-medium">Điểm trả khách</p>
                <p className="text-sm font-semibold text-white">{trip.dropoffAddress}</p>
              </div>
            </div>
            <div className="mt-4 pt-3 border-t border-slate-800 flex items-center justify-between text-xs text-slate-300">
              <span>
                Quãng đường: <strong className="text-emerald-400 font-semibold">{trip.estimatedDistanceKm} km</strong>
              </span>
              <span>
                Thời gian dự kiến: <strong className="text-cyan-400 font-semibold">{trip.estimatedDurationMinutes} phút</strong>
              </span>
              <span>
                Phương tiện: <strong className="text-slate-100">{VEHICLE_TYPE_LABELS[trip.vehicleType] || trip.vehicleType}</strong>
              </span>
            </div>
          </div>

          {/* Driver Information (if assigned) */}
          {trip.driver ? (
            <div className="bg-slate-950/50 border border-slate-800/80 rounded-xl p-4">
              <h4 className="text-xs font-semibold text-slate-400 uppercase tracking-wider mb-3">
                Tài xế tiếp nhận
              </h4>
              <div className="flex items-center justify-between">
                <div className="flex items-center gap-3">
                  <div className="w-12 h-12 rounded-xl bg-slate-800 border border-slate-700 flex items-center justify-center text-slate-300 overflow-hidden">
                    {trip.driver.avatarUrl ? (
                      <img src={trip.driver.avatarUrl} alt={trip.driver.fullName} className="w-full h-full object-cover" />
                    ) : (
                      <User className="w-6 h-6" />
                    )}
                  </div>
                  <div>
                    <h5 className="font-bold text-white text-sm">{trip.driver.fullName}</h5>
                    <p className="text-xs text-slate-400 flex items-center gap-1.5 mt-0.5">
                      <Phone className="w-3 h-3 text-emerald-400" />
                      {trip.driver.phoneNumber}
                    </p>
                    <div className="flex items-center gap-1 mt-1 text-xs text-amber-400">
                      <Star className="w-3 h-3 fill-amber-400" />
                      <span>{trip.driver.ratingAvg?.toFixed(2) || "5.00"}</span>
                    </div>
                  </div>
                </div>

                <div className="text-right">
                  <div className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-lg bg-emerald-500/10 border border-emerald-500/20 text-emerald-400 text-xs font-medium">
                    <Car className="w-3.5 h-3.5" />
                    <span>{trip.driver.vehicleModel}</span>
                  </div>
                  <p className="text-xs font-mono font-bold text-slate-300 mt-1">
                    {trip.driver.licensePlate}
                  </p>
                </div>
              </div>
            </div>
          ) : (
            <div className="p-3 bg-slate-950/30 border border-dashed border-slate-800 rounded-xl text-center text-xs text-slate-400">
              {trip.status === "SEARCHING"
                ? "Matching Engine đang quét tìm tài xế xe điện gần nhất..."
                : "Chưa có tài xế nhận cuốc xe này."}
            </div>
          )}

          {/* Green Impact Card */}
          <div className="bg-gradient-to-br from-emerald-950/40 via-slate-900 to-teal-950/30 border border-emerald-500/20 rounded-xl p-4">
            <div className="flex items-center gap-2 mb-3 text-emerald-400">
              <Leaf className="w-4 h-4" />
              <h4 className="text-xs font-bold uppercase tracking-wider">Hóa đơn Tác động Môi trường</h4>
            </div>
            <div className="grid grid-cols-3 gap-3 text-center">
              <div className="p-2.5 bg-slate-900/80 rounded-lg border border-emerald-500/10">
                <p className="text-xs text-slate-400">CO2 Giảm được</p>
                <p className="text-base font-extrabold text-emerald-400 mt-0.5">
                  +{trip.co2SavedGrams} <span className="text-xs font-normal">g</span>
                </p>
              </div>
              <div className="p-2.5 bg-slate-900/80 rounded-lg border border-emerald-500/10">
                <p className="text-xs text-slate-400">Cây xanh tương đương</p>
                <p className="text-base font-extrabold text-teal-400 mt-0.5">
                  ~{treeDays} <span className="text-xs font-normal">ngày</span>
                </p>
              </div>
              <div className="p-2.5 bg-slate-900/80 rounded-lg border border-emerald-500/10">
                <p className="text-xs text-slate-400">Bóng đèn LED 10W</p>
                <p className="text-base font-extrabold text-amber-400 mt-0.5">
                  ~{ledHours} <span className="text-xs font-normal">giờ</span>
                </p>
              </div>
            </div>
          </div>

          {/* Financial & Payment */}
          <div className="flex items-center justify-between p-4 bg-slate-950/50 border border-slate-800 rounded-xl">
            <div className="flex items-center gap-2 text-xs text-slate-400">
              <CreditCard className="w-4 h-4 text-slate-400" />
              <span>Thanh toán: <strong className="text-slate-200">{trip.paymentMethod}</strong></span>
              <span className="px-2 py-0.5 text-[10px] rounded bg-slate-800 text-slate-300 font-mono">
                {trip.paymentStatus}
              </span>
            </div>
            <div className="text-right">
              <p className="text-xs text-slate-400">Tổng cước chuyến đi</p>
              <p className="text-lg font-bold text-emerald-400">
                {formatCurrency(trip.finalAmountVnd)}
              </p>
            </div>
          </div>

          {/* Cancellation Notice (if cancelled) */}
          {trip.status === "CANCELLED" && (
            <div className="p-3 bg-rose-950/20 border border-rose-500/30 rounded-xl text-xs text-rose-300 flex items-start gap-2">
              <AlertCircle className="w-4 h-4 text-rose-400 shrink-0 mt-0.5" />
              <div>
                <strong className="font-semibold">Cuốc xe đã bị hủy bởi: {trip.cancelledBy || "Hệ thống"}</strong>
                <p className="text-rose-400/80 mt-0.5">Lý do: {trip.cancelReason || "Không xác định"}</p>
              </div>
            </div>
          )}
        </div>

        {/* Footer */}
        <div className="mt-6 pt-4 border-t border-slate-800 flex justify-end gap-3">
          <Link
            href={`/trips/${trip.tripId}/replay`}
            onClick={onClose}
            className="px-4 py-2 text-sm font-semibold rounded-xl bg-cyan-500/15 hover:bg-cyan-500/25 text-cyan-300 border border-cyan-500/30 transition inline-flex items-center gap-1.5"
          >
            <TrendingUp className="w-4 h-4" />
            <span>Tua lại GPS Replay</span>
          </Link>
          {active && (
            <Link
              href={`/trips/live-tracking?tripId=${trip.tripId}`}
              onClick={onClose}
              className="px-4 py-2 text-sm font-semibold rounded-xl bg-emerald-500 hover:bg-emerald-400 text-slate-950 transition inline-flex items-center gap-1.5"
            >
              <Navigation className="w-4 h-4" />
              <span>Xem Live Tracking toàn màn hình</span>
            </Link>
          )}
          <button
            onClick={onClose}
            className="px-5 py-2 text-sm font-semibold rounded-xl bg-slate-800 hover:bg-slate-700 text-slate-200 transition"
          >
            Đóng
          </button>
        </div>
      </div>
    </div>
  );
}
