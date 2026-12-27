"use client";

import React, { useEffect, useRef } from "react";
import * as maplibregl from "maplibre-gl";
import { getInitialMapStyle, CARTO_DARK_STYLE, isTileAuthOrLoadError } from "@/lib/mapStyle";
import { decodePolylineToLngLat } from "@/lib/polyline";
import { TripReplayData } from "@/lib/replayService";

export default function ReplayMapCanvas({
  replay,
  currentIndex,
  showRawGps,
}: {
  replay: TripReplayData;
  currentIndex: number;
  showRawGps: boolean;
}) {
  const containerRef = useRef<HTMLDivElement>(null);
  const mapRef = useRef<maplibregl.Map | null>(null);
  const markerRef = useRef<maplibregl.Marker | null>(null);

  useEffect(() => {
    if (!containerRef.current) return;
    const { style: initialStyle, isFallback } = getInitialMapStyle();
    let fallbackApplied = isFallback;

    maplibregl.setWorkerUrl("/maplibre/maplibre-gl-worker.mjs");
    const map = new maplibregl.Map({
      container: containerRef.current,
      style: initialStyle,
      center: [replay.pickupLng || 106.7009, replay.pickupLat || 10.7765],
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

    map.on("load", () => {
      const plannedCoords: [number, number][] = replay.plannedPolyline
        ? (decodePolylineToLngLat(replay.plannedPolyline) as [number, number][])
        : [
            [replay.pickupLng, replay.pickupLat],
            [replay.dropoffLng, replay.dropoffLat],
          ];
      const kalmanCoords = replay.points.map((p) => [p.lng, p.lat] as [number, number]);
      const rawCoords = replay.points
        .filter((p) => p.rawLat != null && p.rawLng != null)
        .map((p) => [p.rawLng as number, p.rawLat as number] as [number, number]);

      map.addSource("planned-route", {
        type: "geojson",
        data: {
          type: "Feature",
          properties: {},
          geometry: { type: "LineString", coordinates: plannedCoords },
        },
      });
      map.addLayer({
        id: "planned-route-line",
        type: "line",
        source: "planned-route",
        paint: { "line-color": "#64748b", "line-width": 3, "line-dasharray": [2, 2] },
      });

      map.addSource("kalman-route", {
        type: "geojson",
        data: {
          type: "Feature",
          properties: {},
          geometry: { type: "LineString", coordinates: kalmanCoords },
        },
      });
      map.addLayer({
        id: "kalman-route-line",
        type: "line",
        source: "kalman-route",
        paint: { "line-color": "#10b981", "line-width": 4 },
      });

      map.addSource("raw-route", {
        type: "geojson",
        data: {
          type: "Feature",
          properties: {},
          geometry: { type: "LineString", coordinates: rawCoords },
        },
      });
      map.addLayer({
        id: "raw-route-line",
        type: "line",
        source: "raw-route",
        layout: { visibility: showRawGps ? "visible" : "none" },
        paint: { "line-color": "#f59e0b", "line-width": 2, "line-dasharray": [1, 1.5] },
      });

      // Pickup / Dropoff pins
      new maplibregl.Marker({ color: "#10b981" })
        .setLngLat([replay.pickupLng, replay.pickupLat])
        .setPopup(new maplibregl.Popup().setText(`Điểm đón: ${replay.pickupAddress}`))
        .addTo(map);
      new maplibregl.Marker({ color: "#ef4444" })
        .setLngLat([replay.dropoffLng, replay.dropoffLat])
        .setPopup(new maplibregl.Popup().setText(`Điểm trả: ${replay.dropoffAddress}`))
        .addTo(map);

      // Mock GPS anomaly markers
      replay.points
        .filter((p) => p.isMockLocation)
        .forEach((p) => {
          const el = document.createElement("div");
          el.className = "w-4 h-4 rounded-full bg-rose-500 border-2 border-white shadow";
          new maplibregl.Marker({ element: el })
            .setLngLat([p.lng, p.lat])
            .setPopup(new maplibregl.Popup().setText(`Mock GPS phát hiện (${p.speedKmh} km/h)`))
            .addTo(map);
        });

      const bounds = new maplibregl.LngLatBounds();
      [...plannedCoords, ...kalmanCoords].forEach((c) => bounds.extend(c));
      if (!bounds.isEmpty()) map.fitBounds(bounds, { padding: 50, maxZoom: 15 });
    });

    mapRef.current = map;
    return () => {
      markerRef.current?.remove();
      markerRef.current = null;
      map.remove();
      mapRef.current = null;
    };
  }, [replay.tripId]);

  useEffect(() => {
    const map = mapRef.current;
    if (!map || !map.getLayer("raw-route-line")) return;
    map.setLayoutProperty("raw-route-line", "visibility", showRawGps ? "visible" : "none");
  }, [showRawGps]);

  useEffect(() => {
    const map = mapRef.current;
    const pt = replay.points[currentIndex];
    if (!map || !pt) return;

    if (!markerRef.current) {
      const el = document.createElement("div");
      el.className =
        "w-5 h-5 rounded-full bg-cyan-400 border-2 border-slate-950 shadow-lg shadow-cyan-400/50";
      markerRef.current = new maplibregl.Marker({ element: el })
        .setLngLat([pt.lng, pt.lat])
        .addTo(map);
    } else {
      markerRef.current.setLngLat([pt.lng, pt.lat]);
    }
  }, [currentIndex, replay.points]);

  return <div ref={containerRef} className="w-full h-[420px] rounded-2xl border border-slate-800" />;
}
