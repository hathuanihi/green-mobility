"use client";

import React, { useEffect, useState, useMemo, useRef } from "react";
import { useSearchParams } from "next/navigation";
import {
  Radio,
  Clock,
  Car,
  Leaf,
  MapPin,
  RefreshCw,
  Search,
  Filter,
  Navigation,
  Battery,
  AlertCircle,
  Eye,
  Maximize2,
  SlidersHorizontal,
  ChevronRight,
  Phone,
  User,
  Zap,
  Play,
  Pause,
  CheckCircle2,
} from "lucide-react";
import * as maplibregl from "maplibre-gl";
import { LiveTripDto, TodayStatsDto, TripStatus, VehicleType } from "@/types";
import { fetchLiveTrips, fetchTodayStats, toggleTripSimulation } from "@/lib/tripService";
import { decodePolylineToLngLat, anchorRouteEndpoints, splitRouteAtPosition } from "@/lib/polyline";
import { VEHICLE_CONFIG, TRIP_STATUS_CONFIG } from "@/constants";
import { formatCurrency, formatTime } from "@/lib/formatters";
import CarbonHeatmapLayer from "@/components/maps/CarbonHeatmapLayer";

const GOONG_MAPTILES_KEY = process.env.NEXT_PUBLIC_GOONG_MAPTILES_KEY || "";
const GOONG_DARK_STYLE = `https://tiles.goong.io/assets/goong_map_dark.json?api_key=${GOONG_MAPTILES_KEY}`;

// Bounding box for TP.HCM Urban Area (Tactical Radar Canvas mode)
const MIN_LAT = 10.70;
const MAX_LAT = 10.90;
const MIN_LNG = 106.60;
const MAX_LNG = 106.85;

function projectToCanvas(lat: number, lng: number, width: number, height: number) {
  const x = ((lng - MIN_LNG) / (MAX_LNG - MIN_LNG)) * width;
  const y = height - ((lat - MIN_LAT) / (MAX_LAT - MIN_LAT)) * height;
  return {
    x: Math.max(30, Math.min(width - 30, x)),
    y: Math.max(30, Math.min(height - 30, y)),
  };
}

export default function LiveTrackingPage() {
  const searchParams = useSearchParams();
  const initialTripId = searchParams.get("tripId");

  const [liveTrips, setLiveTrips] = useState<LiveTripDto[]>([]);
  const [stats, setStats] = useState<TodayStatsDto | null>(null);
  const [isLoading, setIsLoading] = useState(true);
  const [isRefreshing, setIsRefreshing] = useState(false);
  const [selectedTrip, setSelectedTrip] = useState<LiveTripDto | null>(null);
  const [togglingSimTripId, setTogglingSimTripId] = useState<string | null>(null);
  const [lastUpdated, setLastUpdated] = useState<Date>(new Date());

  // Filters
  const [statusFilter, setStatusFilter] = useState<string[]>(["MATCHED", "DRIVER_ARRIVING", "ARRIVED", "IN_TRIP"]);
  const [vehicleFilter, setVehicleFilter] = useState<string>("ALL");
  const [searchQuery, setSearchQuery] = useState("");
  const [mobileTab, setMobileTab] = useState<"MAP" | "LIST">("MAP");

  // Map state
  const [mapMode, setMapMode] = useState<"GOONG" | "RADAR">("GOONG");
  const [showHeatmap, setShowHeatmap] = useState(false);
  const mapContainerRef = useRef<HTMLDivElement>(null);
  const mapInstanceRef = useRef<maplibregl.Map | null>(null);
  const driverMarkersRef = useRef<
    Map<string, { marker: maplibregl.Marker; el: HTMLDivElement; lngLat: [number, number]; rafId?: number }>
  >(new Map());
  const endpointMarkersRef = useRef<maplibregl.Marker[]>([]);
  const lastFittedTripIdRef = useRef<string | null>(null);

  // Load live trips & stats
  const loadData = async (showSpinner = false) => {
    if (showSpinner) setIsLoading(true);
    setIsRefreshing(true);
    try {
      const [tripsData, statsData] = await Promise.all([
        fetchLiveTrips(),
        fetchTodayStats(),
      ]);

      setLiveTrips(tripsData);
      if (statsData) setStats(statsData);

      // Đồng bộ selectedTrip với dữ liệu mới nhất mỗi giây (để tọa độ/ETA/nút Play-Pause cập nhật trực tiếp)
      setSelectedTrip((prev) => {
        if (prev) {
          return tripsData.find((t) => t.tripId === prev.tripId) ?? null;
        }
        if (initialTripId) {
          return tripsData.find((t) => t.tripId === initialTripId) ?? null;
        }
        return null;
      });
    } catch (err) {
      console.warn("[LiveTracking] Error fetching live data:", err);
    } finally {
      setIsLoading(false);
      setIsRefreshing(false);
      setLastUpdated(new Date());
    }
  };

  const handleToggleSimulation = async (tripId: string, e?: React.MouseEvent) => {
    if (e) e.stopPropagation();
    setTogglingSimTripId(tripId);
    try {
      await toggleTripSimulation(tripId);
      await loadData(false);
    } catch (err) {
      console.warn("[LiveTracking] Toggle simulation error:", err);
    } finally {
      setTogglingSimTripId(null);
    }
  };

  // Initial load
  useEffect(() => {
    loadData(true);
  }, [initialTripId]);

  // Polling every 1 second so 1-min = 1-sec simulation glides smoothly
  useEffect(() => {
    const interval = setInterval(() => {
      loadData(false);
    }, 1000);
    return () => clearInterval(interval);
  }, []);

  // Filtered trips
  const filteredTrips = useMemo(() => {
    return liveTrips.filter((trip) => {
      // Status filter
      if (statusFilter.length > 0 && !statusFilter.includes(trip.status)) {
        return false;
      }
      // Vehicle filter
      if (vehicleFilter !== "ALL" && trip.vehicleType !== vehicleFilter) {
        return false;
      }
      // Search query
      if (searchQuery.trim()) {
        const q = searchQuery.toLowerCase();
        const codeMatch = trip.tripCode?.toLowerCase().includes(q);
        const driverMatch = trip.driver?.fullName?.toLowerCase().includes(q);
        const customerMatch = trip.customerName?.toLowerCase().includes(q);
        const plateMatch = trip.driver?.licensePlate?.toLowerCase().includes(q);
        return codeMatch || driverMatch || customerMatch || plateMatch;
      }
      return true;
    });
  }, [liveTrips, statusFilter, vehicleFilter, searchQuery]);

  // Initialize MapLibre GL map
  useEffect(() => {
    if (mapMode !== "GOONG" || !mapContainerRef.current) return;

    if (!GOONG_MAPTILES_KEY) {
      setMapMode("RADAR");
      return;
    }

    if (mapInstanceRef.current) {
      try {
        mapInstanceRef.current.remove();
      } catch (_) {}
      mapInstanceRef.current = null;
    }

    try {
      maplibregl.setWorkerUrl("/maplibre/maplibre-gl-worker.mjs");
      const map = new maplibregl.Map({
        container: mapContainerRef.current,
        style: GOONG_DARK_STYLE,
        center: [106.700981, 10.77653],
        zoom: 12.5,
        attributionControl: false,
      });

      map.addControl(new maplibregl.NavigationControl({ showCompass: true }), "top-right");
      mapInstanceRef.current = map;

      map.on("error", (e) => {
        console.warn("[MapLibre Live] Warning:", e.error?.message || e);
      });
    } catch (err) {
      console.warn("[MapLibre Live] Failed to init, fallback to Radar:", err);
      setMapMode("RADAR");
    }

    return () => {
      driverMarkersRef.current.forEach((entry) => {
        if (entry.rafId) cancelAnimationFrame(entry.rafId);
        entry.marker.remove();
      });
      driverMarkersRef.current.clear();
      endpointMarkersRef.current.forEach((m) => m.remove());
      endpointMarkersRef.current = [];
      if (mapInstanceRef.current) {
        try {
          mapInstanceRef.current.remove();
        } catch (_) {}
        mapInstanceRef.current = null;
      }
    };
  }, [mapMode]);

  // Update Map Markers (60fps Smooth Glide) & Exact Anchored Route Polylines
  useEffect(() => {
    const map = mapInstanceRef.current;
    if (!map || mapMode !== "GOONG") return;

    const ensureRouteLayers = () => {
      const emptyFC: GeoJSON.FeatureCollection = { type: "FeatureCollection", features: [] };

      const upsertSource = (id: string) => {
        if (!map.getSource(id)) {
          map.addSource(id, { type: "geojson", data: emptyFC });
        }
      };

      upsertSource("gm-overview-routes");
      upsertSource("gm-selected-preview");
      upsertSource("gm-selected-traveled");
      upsertSource("gm-selected-remaining");

      if (!map.getLayer("gm-overview-routes-layer")) {
        map.addLayer({
          id: "gm-overview-routes-layer",
          type: "line",
          source: "gm-overview-routes",
          layout: { "line-join": "round", "line-cap": "round" },
          paint: {
            "line-color": "#38bdf8",
            "line-width": 2.5,
            "line-opacity": 0.35,
            "line-dasharray": [2, 2],
          },
        });
      }

      if (!map.getLayer("gm-selected-preview-layer")) {
        map.addLayer({
          id: "gm-selected-preview-layer",
          type: "line",
          source: "gm-selected-preview",
          layout: { "line-join": "round", "line-cap": "round" },
          paint: {
            "line-color": "#06b6d4",
            "line-width": 3.5,
            "line-opacity": 0.65,
            "line-dasharray": [2, 2],
          },
        });
      }

      if (!map.getLayer("gm-selected-traveled-layer")) {
        map.addLayer({
          id: "gm-selected-traveled-layer",
          type: "line",
          source: "gm-selected-traveled",
          layout: { "line-join": "round", "line-cap": "round" },
          paint: {
            "line-color": "#94a3b8",
            "line-width": 4,
            "line-opacity": 0.55,
            "line-dasharray": [1.5, 1.5],
          },
        });
      }

      if (!map.getLayer("gm-selected-remaining-casing")) {
        map.addLayer({
          id: "gm-selected-remaining-casing",
          type: "line",
          source: "gm-selected-remaining",
          layout: { "line-join": "round", "line-cap": "round" },
          paint: {
            "line-color": "#0f172a",
            "line-width": 8.5,
            "line-opacity": 0.9,
          },
        });
      }

      if (!map.getLayer("gm-selected-remaining-layer")) {
        map.addLayer({
          id: "gm-selected-remaining-layer",
          type: "line",
          source: "gm-selected-remaining",
          layout: { "line-join": "round", "line-cap": "round" },
          paint: {
            "line-color": ["coalesce", ["get", "color"], "#00d285"],
            "line-width": 5,
            "line-opacity": 0.95,
          },
        });
      }
    };

    const updateSelectedRouteSources = (
      anchoredLine: [number, number][],
      currentPos: [number, number] | null,
      activeColor: string
    ): [number, number] | null => {
      const { snappedPos, traveled, remaining } = splitRouteAtPosition(anchoredLine, currentPos);
      (map.getSource("gm-selected-traveled") as maplibregl.GeoJSONSource | undefined)?.setData({
        type: "FeatureCollection",
        features:
          traveled.length >= 2
            ? [{ type: "Feature", properties: {}, geometry: { type: "LineString", coordinates: traveled } }]
            : [],
      });
      (map.getSource("gm-selected-remaining") as maplibregl.GeoJSONSource | undefined)?.setData({
        type: "FeatureCollection",
        features:
          remaining.length >= 2
            ? [{ type: "Feature", properties: { color: activeColor }, geometry: { type: "LineString", coordinates: remaining } }]
            : [],
      });
      return snappedPos ?? currentPos;
    };

    const renderMarkersAndRoutes = () => {
      try {
        ensureRouteLayers();
      } catch {
        return;
      }

      // 1. Overview routes for non-selected trips
      const overviewFeatures: GeoJSON.Feature[] = [];
      filteredTrips.forEach((trip) => {
        if (selectedTrip?.tripId === trip.tripId) return;
        if (trip.pickupLng && trip.pickupLat && trip.dropoffLng && trip.dropoffLat) {
          overviewFeatures.push({
            type: "Feature",
            properties: { tripId: trip.tripId },
            geometry: {
              type: "LineString",
              coordinates: [
                [trip.pickupLng, trip.pickupLat],
                [trip.dropoffLng, trip.dropoffLat],
              ],
            },
          });
        }
      });
      (map.getSource("gm-overview-routes") as maplibregl.GeoJSONSource | undefined)?.setData({
        type: "FeatureCollection",
        features: overviewFeatures,
      });

      // 2. Build anchored route for selectedTrip so pickup, dropoff & driver ALWAYS sit ON the route
      let selectedAnchoredLine: [number, number][] = [];
      let selectedActiveColor = "#00d285";
      const previewFeatures: GeoJSON.Feature[] = [];

      if (selectedTrip) {
        const isLeg1 = selectedTrip.status === "MATCHED" || selectedTrip.status === "DRIVER_ARRIVING";
        const isInTrip = selectedTrip.status === "IN_TRIP";
        const driverPos: [number, number] | null =
          selectedTrip.driverLng && selectedTrip.driverLat
            ? [selectedTrip.driverLng, selectedTrip.driverLat]
            : null;
        const pickupPos: [number, number] | null =
          selectedTrip.pickupLng && selectedTrip.pickupLat
            ? [selectedTrip.pickupLng, selectedTrip.pickupLat]
            : null;
        const dropoffPos: [number, number] | null =
          selectedTrip.dropoffLng && selectedTrip.dropoffLat
            ? [selectedTrip.dropoffLng, selectedTrip.dropoffLat]
            : null;

        const decoded = decodePolylineToLngLat(selectedTrip.routePolyline);
        if (isLeg1) {
          selectedActiveColor = "#f59e0b";
          selectedAnchoredLine = anchorRouteEndpoints(decoded, driverPos, pickupPos);
        } else {
          selectedActiveColor = "#00d285";
          selectedAnchoredLine = anchorRouteEndpoints(decoded, pickupPos, dropoffPos);
        }

        if (!isInTrip && pickupPos && dropoffPos) {
          previewFeatures.push({
            type: "Feature",
            properties: {},
            geometry: { type: "LineString", coordinates: [pickupPos, dropoffPos] },
          });
        }

        // Auto fitBounds một lần duy nhất khi chọn chuyến đi mới
        if (lastFittedTripIdRef.current !== selectedTrip.tripId) {
          lastFittedTripIdRef.current = selectedTrip.tripId;
          const bounds = new maplibregl.LngLatBounds();
          if (driverPos) bounds.extend(driverPos);
          if (pickupPos) bounds.extend(pickupPos);
          if (dropoffPos) bounds.extend(dropoffPos);
          selectedAnchoredLine.forEach((pt) => bounds.extend(pt));
          if (!bounds.isEmpty()) {
            map.fitBounds(bounds, {
              padding: { top: 80, bottom: 230, left: 70, right: 70 },
              maxZoom: 15.2,
              duration: 700,
            });
          }
        }
      } else {
        lastFittedTripIdRef.current = null;
        (map.getSource("gm-selected-traveled") as maplibregl.GeoJSONSource | undefined)?.setData({
          type: "FeatureCollection",
          features: [],
        });
        (map.getSource("gm-selected-remaining") as maplibregl.GeoJSONSource | undefined)?.setData({
          type: "FeatureCollection",
          features: [],
        });
      }

      (map.getSource("gm-selected-preview") as maplibregl.GeoJSONSource | undefined)?.setData({
        type: "FeatureCollection",
        features: previewFeatures,
      });

      // 3. Reconcile persistent Driver Markers with 60fps requestAnimationFrame gliding
      const visibleIds = new Set(filteredTrips.map((t) => t.tripId));
      driverMarkersRef.current.forEach((entry, id) => {
        if (!visibleIds.has(id)) {
          if (entry.rafId) cancelAnimationFrame(entry.rafId);
          entry.marker.remove();
          driverMarkersRef.current.delete(id);
        }
      });

      filteredTrips.forEach((trip) => {
        const rawLat = trip.driverLat || trip.pickupLat;
        const rawLng = trip.driverLng || trip.pickupLng;
        if (!rawLat || !rawLng) return;

        const vehicleIcon =
          trip.vehicleType === "ELECTRIC_MOTORBIKE"
            ? "🛵"
            : trip.vehicleType === "ELECTRIC_CAR_7SEAT"
            ? "🚙"
            : "🚗";
        let colorClass = "bg-emerald-500/30 border-emerald-400 text-emerald-400";
        let pingColor = "bg-emerald-500/20";
        const icon = vehicleIcon;
        if (trip.status === "MATCHED") {
          colorClass = "bg-cyan-500/30 border-cyan-400 text-cyan-400";
          pingColor = "bg-cyan-500/20";
        } else if (trip.status === "DRIVER_ARRIVING") {
          colorClass = "bg-amber-500/30 border-amber-400 text-amber-400";
          pingColor = "bg-amber-500/20";
        } else if (trip.status === "ARRIVED") {
          colorClass = "bg-orange-500/30 border-orange-400 text-orange-400";
          pingColor = "bg-orange-500/20";
        }

        const isSelected = selectedTrip?.tripId === trip.tripId;
        const isSimRunning = trip.simulation?.status === "RUNNING";
        const isInTrip = trip.status === "IN_TRIP";
        const etaBadge =
          trip.etaSeconds != null
            ? trip.etaSeconds === 0
              ? "Tới đích"
              : `${Math.max(1, Math.ceil(trip.etaSeconds / 60))}p`
            : "";

        let targetLngLat: [number, number] = [rawLng, rawLat];
        if (isSelected && selectedAnchoredLine.length >= 2) {
          const split = splitRouteAtPosition(selectedAnchoredLine, targetLngLat);
          if (split.snappedPos) {
            targetLngLat = split.snappedPos;
          }
        }

        const buildMarkerHtml = () => `
          <div class="relative cursor-pointer flex items-center justify-center">
            ${isSelected && etaBadge ? `<div class="absolute -top-6 left-1/2 -translate-x-1/2 px-1.5 py-0.5 rounded-md bg-slate-950/95 border border-emerald-400/60 text-[10px] font-bold text-white whitespace-nowrap shadow pointer-events-none">${etaBadge}</div>` : ""}
            ${isSimRunning ? `<div class="w-9 h-9 rounded-full ${pingColor} animate-ping absolute pointer-events-none"></div>` : ""}
            <div class="w-8 h-8 rounded-full border-2 flex items-center justify-center shadow-lg backdrop-blur-sm ${colorClass}">
              <span class="text-xs">${isInTrip ? `${icon}👤` : icon}</span>
            </div>
          </div>
        `;

        const existing = driverMarkersRef.current.get(trip.tripId);
        if (!existing) {
          const el = document.createElement("div");
          el.style.zIndex = isSelected ? "30" : "10";
          el.innerHTML = buildMarkerHtml();
          el.addEventListener("click", () => setSelectedTrip(trip));

          const marker = new maplibregl.Marker({ element: el, anchor: "center" })
            .setLngLat(targetLngLat)
            .addTo(map);
          driverMarkersRef.current.set(trip.tripId, { marker, el, lngLat: targetLngLat });

          if (isSelected && selectedAnchoredLine.length >= 2) {
            updateSelectedRouteSources(selectedAnchoredLine, targetLngLat, selectedActiveColor);
          }
        } else {
          existing.el.style.zIndex = isSelected ? "30" : "10";
          existing.el.innerHTML = buildMarkerHtml();

          const [fromLng, fromLat] = existing.lngLat;
          const [toLng, toLat] = targetLngLat;
          const moved = Math.abs(toLng - fromLng) > 1e-6 || Math.abs(toLat - fromLat) > 1e-6;

          if (existing.rafId) {
            cancelAnimationFrame(existing.rafId);
            existing.rafId = undefined;
          }

          if (moved) {
            const startTime = performance.now();
            const durationMs = 880; // Khớp nhịp poll 1s để trượt 60fps mượt liên tục
            const lineForAnim = isSelected ? selectedAnchoredLine : [];
            const colorForAnim = selectedActiveColor;

            const step = (now: number) => {
              const t = Math.min(1, (now - startTime) / durationMs);
              const curLng = fromLng + (toLng - fromLng) * t;
              const curLat = fromLat + (toLat - fromLat) * t;
              let framePos: [number, number] = [curLng, curLat];

              if (isSelected && lineForAnim.length >= 2) {
                const snapped = updateSelectedRouteSources(lineForAnim, framePos, colorForAnim);
                if (snapped) framePos = snapped;
              }
              existing.lngLat = framePos;
              existing.marker.setLngLat(framePos);

              if (t < 1) {
                existing.rafId = requestAnimationFrame(step);
              } else {
                existing.rafId = undefined;
              }
            };
            existing.rafId = requestAnimationFrame(step);
          } else {
            existing.marker.setLngLat(targetLngLat);
            if (isSelected && selectedAnchoredLine.length >= 2) {
              updateSelectedRouteSources(selectedAnchoredLine, targetLngLat, selectedActiveColor);
            }
          }
        }
      });

      // 4. Endpoint Markers (Pickup & Dropoff) — centered pin dot right ON route endpoint
      endpointMarkersRef.current.forEach((m) => m.remove());
      endpointMarkersRef.current = [];

      if (selectedTrip) {
        const isInTrip = selectedTrip.status === "IN_TRIP";
        if (selectedTrip.pickupLat && selectedTrip.pickupLng) {
          const pickupEl = document.createElement("div");
          pickupEl.style.zIndex = "20";
          pickupEl.innerHTML = isInTrip
            ? `<div class="relative flex items-center justify-center">
                 <div class="absolute -top-7 left-1/2 -translate-x-1/2 px-2 py-0.5 rounded-full bg-emerald-600/95 border border-white text-white text-[10px] font-bold shadow-lg whitespace-nowrap pointer-events-none">📍 Điểm đón</div>
                 <div class="w-4 h-4 rounded-full bg-emerald-400 border-2 border-white shadow-md"></div>
               </div>`
            : `<div class="relative flex items-center justify-center">
                 <div class="absolute -top-7 left-1/2 -translate-x-1/2 px-2 py-0.5 rounded-full bg-sky-500/95 border border-white text-white text-[10px] font-bold shadow-lg whitespace-nowrap pointer-events-none">👤 Khách (Điểm đón)</div>
                 <div class="w-4 h-4 rounded-full bg-sky-400 border-2 border-white shadow-md"></div>
               </div>`;
          endpointMarkersRef.current.push(
            new maplibregl.Marker({ element: pickupEl, anchor: "center" })
              .setLngLat([selectedTrip.pickupLng, selectedTrip.pickupLat])
              .addTo(map)
          );
        }
        if (selectedTrip.dropoffLat && selectedTrip.dropoffLng) {
          const dropEl = document.createElement("div");
          dropEl.style.zIndex = "20";
          dropEl.innerHTML = `
            <div class="relative flex items-center justify-center">
              <div class="absolute -top-7 left-1/2 -translate-x-1/2 px-2 py-0.5 rounded-full bg-rose-500/95 border border-white text-white text-[10px] font-bold shadow-lg whitespace-nowrap pointer-events-none">🏁 Điểm trả</div>
              <div class="w-4 h-4 rounded-full bg-rose-500 border-2 border-white shadow-md"></div>
            </div>
          `;
          endpointMarkersRef.current.push(
            new maplibregl.Marker({ element: dropEl, anchor: "center" })
              .setLngLat([selectedTrip.dropoffLng, selectedTrip.dropoffLat])
              .addTo(map)
          );
        }
      }
    };

    if (map.isStyleLoaded()) {
      map.resize();
      renderMarkersAndRoutes();
    } else {
      map.once("load", () => {
        map.resize();
        renderMarkersAndRoutes();
      });
    }
  }, [filteredTrips, mapMode, selectedTrip]);

  // Center map on selected trip
  const handleSelectTrip = (trip: LiveTripDto) => {
    setSelectedTrip(trip);
    const lat = trip.driverLat || trip.pickupLat;
    const lng = trip.driverLng || trip.pickupLng;

    if (mapInstanceRef.current && lat && lng) {
      mapInstanceRef.current.flyTo({
        center: [lng, lat],
        zoom: 14.5,
        speed: 1.4,
      });
    }

    if (window.innerWidth < 1024) {
      setMobileTab("MAP");
    }
  };

  // Helper status color
  const getStatusColor = (status: TripStatus) => {
    switch (status) {
      case "MATCHED":
        return { text: "text-cyan-400", bg: "bg-cyan-500/10", border: "border-cyan-500/30", label: "Đã ghép tài xế" };
      case "DRIVER_ARRIVING":
        return { text: "text-amber-400", bg: "bg-amber-500/10", border: "border-amber-500/30", label: "Đang đón khách" };
      case "ARRIVED":
        return { text: "text-orange-400", bg: "bg-orange-500/10", border: "border-orange-500/30", label: "Đã đến điểm đón" };
      case "IN_TRIP":
        return { text: "text-emerald-400", bg: "bg-emerald-500/10", border: "border-emerald-500/30", label: "Đang di chuyển" };
      default:
        return { text: "text-slate-300", bg: "bg-slate-800", border: "border-slate-700", label: status };
    }
  };

  return (
    <div className="space-y-6">
      {/* 1. Header & Actions */}
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <div>
          <div className="flex items-center gap-3">
            <div className="p-2 rounded-xl bg-emerald-500/10 border border-emerald-500/30 text-emerald-400">
              <Radio className="w-5 h-5 animate-pulse" />
            </div>
            <div>
              <h1 className="text-2xl font-bold text-white tracking-tight">
                Live Tracking Dashboard
              </h1>
              <p className="text-xs text-slate-400">
                Giám sát thời gian thực vị trí tài xế, tiến trình cuốc xe và chỉ số vận hành
              </p>
            </div>
          </div>
        </div>

        <div className="flex items-center gap-3">
          <div className="flex items-center gap-2 bg-slate-900/80 border border-slate-800 rounded-xl p-1 text-xs font-semibold">
            <button
              onClick={() => setMapMode("GOONG")}
              className={`px-3 py-1.5 rounded-lg transition ${
                mapMode === "GOONG"
                  ? "bg-emerald-500/20 text-emerald-400 border border-emerald-500/30"
                  : "text-slate-400 hover:text-white"
              }`}
            >
              Goong Vector
            </button>
            <button
              onClick={() => setMapMode("RADAR")}
              className={`px-3 py-1.5 rounded-lg transition ${
                mapMode === "RADAR"
                  ? "bg-cyan-500/20 text-cyan-400 border border-cyan-500/30"
                  : "text-slate-400 hover:text-white"
              }`}
            >
              Tactical Radar
            </button>
          </div>

          <button
            onClick={() => setShowHeatmap((v) => !v)}
            className={`flex items-center gap-1.5 px-3 py-2 rounded-xl text-xs font-semibold border transition ${
              showHeatmap
                ? "bg-emerald-500/20 border-emerald-500/40 text-emerald-300"
                : "bg-slate-900 border-slate-800 text-slate-300 hover:text-white"
            }`}
          >
            <Leaf className="w-3.5 h-3.5" />
            <span>Heatmap CO₂</span>
          </button>
          <CarbonHeatmapLayer map={mapInstanceRef.current} enabled={showHeatmap} period="ALL_TIME" />

          <button
            onClick={() => loadData(false)}
            disabled={isRefreshing}
            className="flex items-center gap-2 px-3.5 py-2 rounded-xl bg-slate-900 border border-slate-800 text-xs font-medium text-slate-300 hover:text-white hover:bg-slate-800 transition shadow-sm"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${isRefreshing ? "animate-spin text-emerald-400" : ""}`} />
            <span>Cập nhật</span>
          </button>
        </div>
      </div>

      {/* 2. Operations KPI Cards (Glassmorphism Style) */}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        {/* Active Trips Card */}
        <div className="relative overflow-hidden rounded-2xl bg-gradient-to-br from-slate-900/90 to-slate-900/50 border border-slate-800/80 p-5 shadow-lg backdrop-blur-md">
          <div className="absolute top-0 right-0 w-28 h-28 bg-emerald-500/10 rounded-full blur-2xl pointer-events-none" />
          <div className="flex items-center justify-between">
            <p className="text-xs font-semibold text-slate-400 uppercase tracking-wider">
              Cuốc Xe Đang Chạy
            </p>
            <div className="p-2 rounded-xl bg-emerald-500/15 border border-emerald-500/30 text-emerald-400">
              <Zap className="w-4 h-4" />
            </div>
          </div>
          <div className="mt-3 flex items-baseline gap-2">
            <span className="text-3xl font-extrabold text-white tracking-tight">
              {stats?.activeTripsCount ?? liveTrips.length}
            </span>
            <span className="text-xs text-emerald-400 font-semibold flex items-center gap-1">
              <span className="w-2 h-2 rounded-full bg-emerald-400 animate-pulse" />
              Thời gian thực
            </span>
          </div>
          <p className="mt-1 text-[11px] text-slate-500">
            {liveTrips.filter((t) => t.status === "IN_TRIP").length} cuốc đang chở khách an toàn
          </p>
        </div>

        {/* Avg Pickup Time */}
        <div className="relative overflow-hidden rounded-2xl bg-gradient-to-br from-slate-900/90 to-slate-900/50 border border-slate-800/80 p-5 shadow-lg backdrop-blur-md">
          <div className="absolute top-0 right-0 w-28 h-28 bg-amber-500/10 rounded-full blur-2xl pointer-events-none" />
          <div className="flex items-center justify-between">
            <p className="text-xs font-semibold text-slate-400 uppercase tracking-wider">
              Thời Gian Đón TB
            </p>
            <div className="p-2 rounded-xl bg-amber-500/15 border border-amber-500/30 text-amber-400">
              <Clock className="w-4 h-4" />
            </div>
          </div>
          <div className="mt-3 flex items-baseline gap-2">
            <span className="text-3xl font-extrabold text-white tracking-tight">
              {stats?.avgPickupTimeMinutes ? `${stats.avgPickupTimeMinutes}m` : "3.5m"}
            </span>
            <span className="text-xs text-amber-400 font-medium">Từ ghép tới đón</span>
          </div>
          <p className="mt-1 text-[11px] text-slate-500">
            Hiệu năng điều phối OSRM & Redis GEO
          </p>
        </div>

        {/* Total Km Today */}
        <div className="relative overflow-hidden rounded-2xl bg-gradient-to-br from-slate-900/90 to-slate-900/50 border border-slate-800/80 p-5 shadow-lg backdrop-blur-md">
          <div className="absolute top-0 right-0 w-28 h-28 bg-cyan-500/10 rounded-full blur-2xl pointer-events-none" />
          <div className="flex items-center justify-between">
            <p className="text-xs font-semibold text-slate-400 uppercase tracking-wider">
              Tổng Quãng Đường
            </p>
            <div className="p-2 rounded-xl bg-cyan-500/15 border border-cyan-500/30 text-cyan-400">
              <Car className="w-4 h-4" />
            </div>
          </div>
          <div className="mt-3 flex items-baseline gap-2">
            <span className="text-3xl font-extrabold text-white tracking-tight">
              {stats?.totalKmToday ? `${stats.totalKmToday} km` : "248.5 km"}
            </span>
            <span className="text-xs text-cyan-400 font-semibold">Xe điện</span>
          </div>
          <p className="mt-1 text-[11px] text-slate-500">
            Đã hoàn thành {stats?.completedTripsTodayCount ?? 18} chuyến hôm nay
          </p>
        </div>

        {/* CO2 Saved Today */}
        <div className="relative overflow-hidden rounded-2xl bg-gradient-to-br from-slate-900/90 to-slate-900/50 border border-slate-800/80 p-5 shadow-lg backdrop-blur-md">
          <div className="absolute top-0 right-0 w-28 h-28 bg-emerald-500/15 rounded-full blur-2xl pointer-events-none" />
          <div className="flex items-center justify-between">
            <p className="text-xs font-semibold text-slate-400 uppercase tracking-wider">
              CO2 Giảm Thiểu
            </p>
            <div className="p-2 rounded-xl bg-emerald-500/20 border border-emerald-500/40 text-emerald-400">
              <Leaf className="w-4 h-4" />
            </div>
          </div>
          <div className="mt-3 flex items-baseline gap-2">
            <span className="text-3xl font-extrabold text-emerald-400 tracking-tight">
              {stats?.co2SavedTodayKg ? `${stats.co2SavedTodayKg} kg` : "42.8 kg"}
            </span>
            <span className="text-xs text-slate-400 font-medium">Hôm nay</span>
          </div>
          <p className="mt-1 text-[11px] text-slate-500">
            Tương đương {(stats?.co2SavedTodayKg ? stats.co2SavedTodayKg * 0.05 : 2.1).toFixed(1)} cây xanh trồng mới
          </p>
        </div>
      </div>

      {/* 3. Mobile View Switcher */}
      <div className="lg:hidden flex bg-slate-900 border border-slate-800 rounded-xl p-1 text-sm font-semibold">
        <button
          onClick={() => setMobileTab("MAP")}
          className={`flex-1 py-2 rounded-lg text-center transition ${
            mobileTab === "MAP" ? "bg-emerald-500/20 text-emerald-400 border border-emerald-500/30" : "text-slate-400"
          }`}
        >
          Bản đồ trực tiếp ({filteredTrips.length})
        </button>
        <button
          onClick={() => setMobileTab("LIST")}
          className={`flex-1 py-2 rounded-lg text-center transition ${
            mobileTab === "LIST" ? "bg-emerald-500/20 text-emerald-400 border border-emerald-500/30" : "text-slate-400"
          }`}
        >
          Danh sách ({filteredTrips.length})
        </button>
      </div>

      {/* 4. Main Split Screen: Map (70%) + Sidebar (30%) */}
      <div className="grid grid-cols-1 lg:grid-cols-10 gap-6">
        {/* Left Column: Live Map (70% = 7 cols) */}
        <div className={`lg:col-span-7 space-y-4 ${mobileTab === "MAP" ? "block" : "hidden lg:block"}`}>
          <div className="relative w-full h-[620px] rounded-2xl overflow-hidden border border-slate-800 bg-slate-950 shadow-2xl">
            {mapMode === "GOONG" ? (
              <div ref={mapContainerRef} className="w-full h-full" />
            ) : (
              /* Tactical SVG Radar Mode */
              <div className="relative w-full h-full bg-[#0B132B] p-4 flex flex-col justify-between">
                {/* SVG Tactical Grid Canvas */}
                <svg className="absolute inset-0 w-full h-full pointer-events-none opacity-40">
                  <defs>
                    <pattern id="radar-grid" width="40" height="40" patternUnits="userSpaceOnUse">
                      <path d="M 40 0 L 0 0 0 40" fill="none" stroke="#1E293B" strokeWidth="1" />
                    </pattern>
                  </defs>
                  <rect width="100%" height="100%" fill="url(#radar-grid)" />
                  <circle cx="50%" cy="50%" r="180" fill="none" stroke="#10B981" strokeWidth="1" strokeDasharray="4 4" opacity="0.25" />
                  <circle cx="50%" cy="50%" r="280" fill="none" stroke="#10B981" strokeWidth="1" strokeDasharray="4 4" opacity="0.15" />
                </svg>

                {/* Tactical SVG Connecting Route Line + Trip Markers */}
                <div className="relative w-full h-full">
                  {selectedTrip && (
                    <svg className="absolute inset-0 w-full h-full pointer-events-none z-10">
                      {(() => {
                        const drvPos = projectToCanvas(
                          selectedTrip.driverLat || selectedTrip.pickupLat,
                          selectedTrip.driverLng || selectedTrip.pickupLng,
                          700,
                          560
                        );
                        const pkPos = projectToCanvas(selectedTrip.pickupLat, selectedTrip.pickupLng, 700, 560);
                        const dpPos = projectToCanvas(selectedTrip.dropoffLat, selectedTrip.dropoffLng, 700, 560);
                        const isLeg1 = selectedTrip.status === "MATCHED" || selectedTrip.status === "DRIVER_ARRIVING";
                        return (
                          <>
                            {isLeg1 ? (
                              <>
                                <line x1={drvPos.x} y1={drvPos.y} x2={pkPos.x} y2={pkPos.y} stroke="#f59e0b" strokeWidth="3.5" strokeLinecap="round" />
                                <line x1={pkPos.x} y1={pkPos.y} x2={dpPos.x} y2={dpPos.y} stroke="#06b6d4" strokeWidth="2.5" strokeDasharray="6 5" opacity="0.7" />
                              </>
                            ) : (
                              <line x1={drvPos.x} y1={drvPos.y} x2={dpPos.x} y2={dpPos.y} stroke="#00d285" strokeWidth="3.5" strokeLinecap="round" />
                            )}
                            <circle cx={pkPos.x} cy={pkPos.y} r="6" fill="#10b981" stroke="#fff" strokeWidth="2" />
                            <circle cx={dpPos.x} cy={dpPos.y} r="6" fill="#f43f5e" stroke="#fff" strokeWidth="2" />
                          </>
                        );
                      })()}
                    </svg>
                  )}
                  {filteredTrips.map((trip) => {
                    const lat = trip.driverLat || trip.pickupLat;
                    const lng = trip.driverLng || trip.pickupLng;
                    if (!lat || !lng) return null;

                    const pos = projectToCanvas(lat, lng, 700, 560);
                    const isSelected = selectedTrip?.tripId === trip.tripId;
                    const color = trip.status === "DRIVER_ARRIVING" ? "#EAB308" : trip.status === "ARRIVED" ? "#F97316" : "#10B981";

                    return (
                      <div
                        key={trip.tripId}
                        onClick={() => handleSelectTrip(trip)}
                        style={{ left: `${pos.x}px`, top: `${pos.y}px` }}
                        className="absolute -translate-x-1/2 -translate-y-1/2 cursor-pointer group z-20"
                      >
                        <div
                          className="w-8 h-8 rounded-full animate-ping absolute -top-1 -left-1 opacity-40"
                          style={{ backgroundColor: color }}
                        />
                        <div
                          className={`w-7 h-7 rounded-full border-2 flex items-center justify-center text-xs shadow-lg transition-transform ${
                            isSelected ? "scale-125 ring-2 ring-white" : "group-hover:scale-110"
                          }`}
                          style={{ backgroundColor: `${color}33`, borderColor: color }}
                        >
                          {trip.vehicleType === "ELECTRIC_MOTORBIKE"
                            ? "🛵"
                            : trip.vehicleType === "ELECTRIC_CAR_7SEAT"
                            ? "🚙"
                            : "🚗"}
                        </div>
                        <div className="hidden group-hover:block absolute bottom-8 left-1/2 -translate-x-1/2 bg-slate-900/95 border border-slate-700 px-2 py-1 rounded-md text-[10px] text-white whitespace-nowrap shadow-xl">
                          {trip.tripCode} • {trip.driver?.fullName || "Tài xế"}
                        </div>
                      </div>
                    );
                  })}
                </div>
              </div>
            )}

            {/* Top Map Overlay Badges */}
            <div className="absolute top-4 left-4 right-4 flex items-center justify-between pointer-events-none">
              <div className="pointer-events-auto flex items-center gap-2 bg-slate-900/85 backdrop-blur-md px-3.5 py-1.5 rounded-xl border border-slate-800 text-xs">
                <span className="w-2 h-2 rounded-full bg-emerald-400 animate-pulse" />
                <span className="text-white font-semibold">TP. Hồ Chí Minh</span>
                <span className="text-slate-400 font-mono">({filteredTrips.length} xe trực tuyến)</span>
              </div>

              {/* Color legend */}
              <div className="hidden sm:flex items-center gap-3 bg-slate-900/85 backdrop-blur-md px-3 py-1.5 rounded-xl border border-slate-800 text-xs">
                <div className="flex items-center gap-1.5">
                  <span className="w-2.5 h-2.5 rounded-full bg-amber-400" />
                  <span className="text-slate-300">Đang đón</span>
                </div>
                <div className="flex items-center gap-1.5">
                  <span className="w-2.5 h-2.5 rounded-full bg-orange-400" />
                  <span className="text-slate-300">Đã đến</span>
                </div>
                <div className="flex items-center gap-1.5">
                  <span className="w-2.5 h-2.5 rounded-full bg-emerald-400" />
                  <span className="text-slate-300">Đang chở</span>
                </div>
              </div>
            </div>

            {/* Selected Trip Floating Popup Card */}
            {selectedTrip && (
              <div className="absolute bottom-4 left-4 right-4 sm:right-auto sm:w-96 bg-slate-900/95 border border-slate-700/80 rounded-2xl p-4 shadow-2xl backdrop-blur-md z-30">
                <div className="flex items-start justify-between">
                  <div>
                    <div className="flex items-center gap-2">
                      <span className="font-mono font-bold text-emerald-400 text-sm">
                        {selectedTrip.tripCode}
                      </span>
                      <span className={`text-[10px] font-bold px-2 py-0.5 rounded-md border ${getStatusColor(selectedTrip.status).bg} ${getStatusColor(selectedTrip.status).text} ${getStatusColor(selectedTrip.status).border}`}>
                        {getStatusColor(selectedTrip.status).label}
                      </span>
                    </div>
                    <p className="text-xs text-slate-400 mt-1 flex items-center gap-1">
                      <span>{VEHICLE_CONFIG[selectedTrip.vehicleType]?.icon}</span>
                      <span>{selectedTrip.driver?.vehicleModel || "Xe điện VinFast"}</span>
                      <span className="font-mono text-slate-300 font-bold ml-1">
                        {selectedTrip.driver?.licensePlate || "51K-••••"}
                      </span>
                    </p>
                  </div>
                  <button
                    onClick={() => setSelectedTrip(null)}
                    className="p-1 rounded-lg text-slate-400 hover:text-white hover:bg-slate-800"
                  >
                    ✕
                  </button>
                </div>

                <div className="mt-3 pt-3 border-t border-slate-800 space-y-1.5 text-xs">
                  <div className="flex items-center justify-between">
                    <span className="text-slate-400">Tài xế:</span>
                    <span className="text-white font-semibold">{selectedTrip.driver?.fullName || "Nguyễn Văn Hùng"}</span>
                  </div>
                  <div className="flex items-center justify-between">
                    <span className="text-slate-400">Hành khách:</span>
                    <span className="text-slate-200">{selectedTrip.customerName || "Khách hàng Green Mobility"}</span>
                  </div>
                  <div className="flex items-center justify-between">
                    <span className="text-slate-400">Thời gian ETA:</span>
                    <span className="text-emerald-400 font-bold font-mono">
                      {selectedTrip.etaSeconds != null
                        ? (selectedTrip.etaSeconds === 0
                            ? "0 phút (Đã tới đích)"
                            : `${Math.max(1, Math.ceil(selectedTrip.etaSeconds / 60))} phút`)
                        : "—"}
                      {selectedTrip.distanceRemainingM != null ? ` (${(selectedTrip.distanceRemainingM / 1000).toFixed(2)} km)` : ""}
                    </span>
                  </div>
                  <div className="flex items-center justify-between">
                    <span className="text-slate-400">Tọa độ Tài xế:</span>
                    <span className="text-slate-200 font-mono text-[11px]">
                      {selectedTrip.driverLat?.toFixed(5)}, {selectedTrip.driverLng?.toFixed(5)}
                    </span>
                  </div>
                  <div className="flex items-center justify-between">
                    <span className="text-slate-400">
                      Hành khách ({selectedTrip.status === "IN_TRIP" ? "cùng xe" : "tại điểm đón"}):
                    </span>
                    <span className="text-sky-300 font-mono text-[11px]">
                      {selectedTrip.customerLat?.toFixed(5)}, {selectedTrip.customerLng?.toFixed(5)}
                    </span>
                  </div>
                  {selectedTrip.batteryPercent != null && (
                    <div className="flex items-center justify-between">
                      <span className="text-slate-400">Pin xe điện:</span>
                      <span className="text-cyan-400 font-semibold font-mono flex items-center gap-1">
                        <Battery className="w-3.5 h-3.5" />
                        {selectedTrip.batteryPercent}%
                      </span>
                    </div>
                  )}
                </div>

                {/* Bộ điều khiển Mô phỏng di chuyển (1 phút thực = 1 giây) */}
                {(selectedTrip.status === "MATCHED" ||
                  selectedTrip.status === "DRIVER_ARRIVING" ||
                  selectedTrip.status === "IN_TRIP") && (
                  <div className="mt-3 pt-3 border-t border-slate-800 space-y-2">
                    <div className="flex items-center justify-between text-[11px]">
                      <span className="text-slate-300 font-semibold">
                        Mô phỏng di chuyển (1 phút = 1 giây)
                      </span>
                      <span className="font-mono text-emerald-400">
                        {Math.round((selectedTrip.simulation?.progress ?? 0) * 100)}%
                        {selectedTrip.simulation?.totalDemoSeconds
                          ? ` • ${selectedTrip.simulation.elapsedDemoSeconds.toFixed(1)}s / ${selectedTrip.simulation.totalDemoSeconds.toFixed(1)}s`
                          : ""}
                      </span>
                    </div>
                    <div className="w-full h-1.5 rounded-full bg-slate-800 overflow-hidden">
                      <div
                        className="h-full bg-emerald-400 transition-all duration-300"
                        style={{ width: `${Math.round((selectedTrip.simulation?.progress ?? 0) * 100)}%` }}
                      />
                    </div>
                    {selectedTrip.simulation?.status === "ARRIVED_DESTINATION" ? (
                      <div className="flex items-center justify-center gap-2 py-2 px-3 rounded-xl bg-emerald-500/15 border border-emerald-500/30 text-emerald-300 text-xs font-semibold">
                        <CheckCircle2 className="w-4 h-4" />
                        <span>
                          {selectedTrip.status === "IN_TRIP"
                            ? "Đã tới điểm trả — chờ tài xế bấm Hoàn thành"
                            : "Đã tới điểm đón — chờ tài xế bấm Đã đến"}
                        </span>
                      </div>
                    ) : (
                      <button
                        onClick={() => handleToggleSimulation(selectedTrip.tripId)}
                        disabled={togglingSimTripId === selectedTrip.tripId}
                        className={`w-full flex items-center justify-center gap-2 py-2 px-3 rounded-xl text-xs font-bold transition shadow-md ${
                          selectedTrip.simulation?.status === "RUNNING"
                            ? "bg-amber-500 hover:bg-amber-400 text-slate-950"
                            : "bg-emerald-500 hover:bg-emerald-400 text-slate-950"
                        }`}
                      >
                        {selectedTrip.simulation?.status === "RUNNING" ? (
                          <>
                            <Pause className="w-4 h-4" />
                            <span>Tạm dừng mô phỏng</span>
                          </>
                        ) : (
                          <>
                            <Play className="w-4 h-4" />
                            <span>
                              {(selectedTrip.simulation?.progress ?? 0) > 0
                                ? "Tiếp tục mô phỏng"
                                : "Chạy mô phỏng di chuyển"}
                            </span>
                          </>
                        )}
                      </button>
                    )}
                  </div>
                )}

                <div className="mt-3 pt-2 border-t border-slate-800/80 flex items-center gap-2">
                  <p className="text-[11px] text-slate-400 truncate flex-1">
                    <span className="text-emerald-400">Điểm đón: </span>
                    {selectedTrip.pickupAddress}
                  </p>
                </div>
              </div>
            )}
          </div>
        </div>

        {/* Right Column: Active Trips Table & Filters (30% = 3 cols) */}
        <div className={`lg:col-span-3 space-y-4 ${mobileTab === "LIST" ? "block" : "hidden lg:block"}`}>
          <div className="rounded-2xl border border-slate-800 bg-slate-900/60 p-4 backdrop-blur-md shadow-xl flex flex-col h-[620px]">
            {/* Sidebar Title & Count */}
            <div className="flex items-center justify-between mb-3">
              <div className="flex items-center gap-2">
                <Navigation className="w-4 h-4 text-emerald-400" />
                <h3 className="font-bold text-sm text-white">Chuyến Xe Trực Tuyến</h3>
              </div>
              <span className="text-xs font-mono font-bold px-2 py-0.5 rounded-full bg-emerald-500/10 text-emerald-400 border border-emerald-500/20">
                {filteredTrips.length} active
              </span>
            </div>

            {/* Search Input */}
            <div className="relative mb-3">
              <Search className="w-3.5 h-3.5 absolute left-3 top-1/2 -translate-y-1/2 text-slate-400" />
              <input
                type="text"
                placeholder="Tìm mã cuốc, tài xế, biển số..."
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
                className="w-full pl-8 pr-3 py-1.5 text-xs bg-slate-950 border border-slate-800 rounded-xl text-white placeholder-slate-500 focus:outline-none focus:border-emerald-500"
              />
            </div>

            {/* Filter Pills */}
            <div className="flex flex-wrap gap-1.5 mb-3 text-[11px]">
              {[
                { id: "ALL", label: "Tất cả" },
                { id: "MATCHED", label: "Đã ghép" },
                { id: "DRIVER_ARRIVING", label: "Đang đón" },
                { id: "ARRIVED", label: "Đã đến" },
                { id: "IN_TRIP", label: "Đang chở" },
              ].map((pill) => {
                const isActive = pill.id === "ALL"
                  ? statusFilter.length === 4
                  : statusFilter.length === 1 && statusFilter[0] === pill.id;
                return (
                  <button
                    key={pill.id}
                    onClick={() => {
                      if (pill.id === "ALL") {
                        setStatusFilter(["MATCHED", "DRIVER_ARRIVING", "ARRIVED", "IN_TRIP"]);
                      } else {
                        setStatusFilter([pill.id]);
                      }
                    }}
                    className={`px-2.5 py-1 rounded-lg font-medium transition ${
                      isActive
                        ? "bg-emerald-500/20 text-emerald-400 border border-emerald-500/30"
                        : "bg-slate-800/60 text-slate-400 hover:text-white"
                    }`}
                  >
                    {pill.label}
                  </button>
                );
              })}
            </div>

            {/* Active Trips Scrollable List */}
            <div className="flex-1 overflow-y-auto space-y-2 pr-1 custom-scrollbar">
              {isLoading ? (
                <div className="py-16 text-center">
                  <div className="w-8 h-8 border-3 border-emerald-500/20 border-t-emerald-500 rounded-full animate-spin mx-auto mb-2" />
                  <p className="text-xs text-slate-500">Đang quét cuốc xe trực tiếp...</p>
                </div>
              ) : filteredTrips.length === 0 ? (
                <div className="py-16 text-center text-slate-500 text-xs">
                  <AlertCircle className="w-6 h-6 mx-auto mb-2 text-slate-600" />
                  Không có cuốc xe nào phù hợp bộ lọc
                </div>
              ) : (
                filteredTrips.map((trip) => {
                  const isSelected = selectedTrip?.tripId === trip.tripId;
                  const statusStyle = getStatusColor(trip.status);

                  return (
                    <div
                      key={trip.tripId}
                      onClick={() => handleSelectTrip(trip)}
                      className={`p-3 rounded-xl border transition cursor-pointer group ${
                        isSelected
                          ? "bg-slate-800/90 border-emerald-500/50 shadow-md shadow-emerald-950/50"
                          : "bg-slate-950/60 border-slate-800/70 hover:bg-slate-800/40 hover:border-slate-700"
                      }`}
                    >
                      <div className="flex items-center justify-between">
                        <span className="font-mono font-bold text-xs text-white group-hover:text-emerald-400 transition">
                          {trip.tripCode}
                        </span>
                        <span className={`text-[10px] font-bold px-1.5 py-0.5 rounded border ${statusStyle.bg} ${statusStyle.text} ${statusStyle.border}`}>
                          {statusStyle.label}
                        </span>
                      </div>

                      <div className="mt-2 flex items-center justify-between text-xs">
                        <div className="truncate pr-2">
                          <p className="font-semibold text-slate-200 truncate">
                            {trip.driver?.fullName || "Nguyễn Văn Hùng"}
                          </p>
                          <p className="text-[11px] text-slate-400 font-mono">
                            {trip.driver?.licensePlate || "51K-••••"}
                          </p>
                        </div>
                        <div className="text-right shrink-0">
                          <p className="text-xs font-mono font-bold text-emerald-400">
                            {trip.etaSeconds ? `${Math.max(1, Math.round(trip.etaSeconds / 60))}m` : "3m"}
                          </p>
                          <p className="text-[10px] text-slate-500">
                            {trip.distanceRemainingM ? `${(trip.distanceRemainingM / 1000).toFixed(1)}km` : `${trip.estimatedDistanceKm || 0}km`}
                          </p>
                        </div>
                      </div>

                      <div className="mt-2 pt-2 border-t border-slate-800/60 flex items-center justify-between text-[11px] text-slate-400 gap-2">
                        <span className="truncate flex-1">
                          📍 {trip.pickupAddress}
                        </span>
                        {(trip.status === "MATCHED" || trip.status === "DRIVER_ARRIVING" || trip.status === "IN_TRIP") &&
                          trip.simulation?.status !== "ARRIVED_DESTINATION" && (
                          <button
                            onClick={(e) => handleToggleSimulation(trip.tripId, e)}
                            disabled={togglingSimTripId === trip.tripId}
                            className={`px-2 py-0.5 rounded-md font-bold text-[10px] flex items-center gap-1 shrink-0 ${
                              trip.simulation?.status === "RUNNING"
                                ? "bg-amber-500/20 text-amber-300 border border-amber-500/40"
                                : "bg-emerald-500/20 text-emerald-300 border border-emerald-500/40"
                            }`}
                          >
                            {trip.simulation?.status === "RUNNING" ? (
                              <>
                                <Pause className="w-2.5 h-2.5" />
                                <span>Dừng</span>
                              </>
                            ) : (
                              <>
                                <Play className="w-2.5 h-2.5" />
                                <span>Chạy</span>
                              </>
                            )}
                          </button>
                        )}
                        <ChevronRight className={`w-3.5 h-3.5 shrink-0 transition-transform ${isSelected ? "text-emerald-400 translate-x-0.5" : "text-slate-600"}`} />
                      </div>
                    </div>
                  );
                })
              )}
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}
