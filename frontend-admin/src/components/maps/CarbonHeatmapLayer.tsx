"use client";

import React, { useEffect, useState } from "react";
import * as maplibregl from "maplibre-gl";
import { fetchCarbonHeatmap } from "@/lib/replayService";

export default function CarbonHeatmapLayer({
  map,
  enabled,
  period = "ALL_TIME",
}: {
  map: maplibregl.Map | null;
  enabled: boolean;
  period?: string;
}) {
  const [pointCount, setPointCount] = useState(0);

  useEffect(() => {
    if (!map) return;
    let cancelled = false;

    const applyLayer = async () => {
      const sourceId = "carbon-heatmap-src";
      const layerId = "carbon-heatmap-layer";

      if (!enabled) {
        if (map.getLayer(layerId)) map.setLayoutProperty(layerId, "visibility", "none");
        return;
      }

      try {
        const geojson = await fetchCarbonHeatmap(period);
        if (cancelled) return;
        setPointCount(geojson.features?.length || 0);

        const existing = map.getSource(sourceId) as maplibregl.GeoJSONSource | undefined;
        if (existing) {
          existing.setData(geojson);
          if (map.getLayer(layerId)) map.setLayoutProperty(layerId, "visibility", "visible");
        } else {
          map.addSource(sourceId, { type: "geojson", data: geojson });
          map.addLayer({
            id: layerId,
            type: "heatmap",
            source: sourceId,
            paint: {
              "heatmap-weight": ["coalesce", ["get", "weight"], 0.5],
              "heatmap-intensity": 1.2,
              "heatmap-radius": 32,
              "heatmap-opacity": 0.72,
              "heatmap-color": [
                "interpolate",
                ["linear"],
                ["heatmap-density"],
                0,
                "rgba(16,185,129,0)",
                0.25,
                "rgba(16,185,129,0.35)",
                0.55,
                "rgba(6,182,212,0.65)",
                0.85,
                "rgba(245,158,11,0.85)",
                1,
                "rgba(239,68,68,0.95)",
              ],
            },
          });
        }
      } catch (e) {
        console.warn("Carbon heatmap load error:", e);
      }
    };

    if (map.isStyleLoaded()) {
      applyLayer();
    } else {
      map.once("load", applyLayer);
    }

    return () => {
      cancelled = true;
    };
  }, [map, enabled, period]);

  if (!enabled) return null;
  return (
    <span className="text-[11px] font-mono text-emerald-300 bg-emerald-500/10 border border-emerald-500/20 px-2.5 py-1 rounded-lg">
      Heatmap CO₂: {pointCount} cụm
    </span>
  );
}
