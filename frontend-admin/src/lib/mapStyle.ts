import type { StyleSpecification } from "maplibre-gl";

export const GOONG_MAPTILES_KEY = process.env.NEXT_PUBLIC_GOONG_MAPTILES_KEY || "";
export const GOONG_DARK_STYLE = GOONG_MAPTILES_KEY
  ? `https://tiles.goong.io/assets/goong_map_dark.json?api_key=${GOONG_MAPTILES_KEY}`
  : "";

/**
 * Fallback style miễn phí 100% không cần API key dùng OpenStreetMap Raster Tiles
 * (tự động điều chỉnh độ tối/bão hòa phù hợp giao diện Dark Mode của Green Mobility).
 */
export const CARTO_DARK_STYLE: StyleSpecification = {
  version: 8,
  sources: {
    "osm-tiles": {
      type: "raster",
      tiles: ["https://tile.openstreetmap.org/{z}/{x}/{y}.png"],
      tileSize: 256,
      attribution: "© OpenStreetMap contributors",
    },
  },
  layers: [
    {
      id: "osm-tiles-layer",
      type: "raster",
      source: "osm-tiles",
      minzoom: 0,
      maxzoom: 19,
      paint: {
        "raster-saturation": -0.55,
        "raster-brightness-max": 0.72,
        "raster-contrast": 0.18,
      },
    },
  ],
};

/**
 * Ưu tiên dùng Goong Vector Dark Style khi đã cấu hình NEXT_PUBLIC_GOONG_MAPTILES_KEY.
 * Nếu key thiếu hoặc gặp lỗi 401/403/quota, tự động chuyển sang OpenStreetMap (miễn phí, không cần API key).
 */
export function getInitialMapStyle(): { style: string | StyleSpecification; isFallback: boolean } {
  if (GOONG_DARK_STYLE) {
    return { style: GOONG_DARK_STYLE, isFallback: false };
  }
  return { style: CARTO_DARK_STYLE, isFallback: true };
}

/**
 * Kiểm tra lỗi tải style/tile từ Goong MapTiles (tương thích MapLibre GL v4/v5/v6).
 */
export function isTileAuthOrLoadError(event: unknown): boolean {
  const errObj = (event as { error?: { status?: number; statusCode?: number; message?: string; url?: string } })?.error;
  if (!errObj) return false;
  const code = errObj.status ?? errObj.statusCode;
  if (code === 400 || code === 401 || code === 403 || code === 404 || code === 429) {
    return true;
  }
  const msg = (errObj.message || "").toLowerCase();
  const url = (errObj.url || "").toLowerCase();
  return (
    url.includes("goong.io") ||
    msg.includes("403") ||
    msg.includes("401") ||
    msg.includes("429") ||
    msg.includes("forbidden") ||
    msg.includes("unauthorized") ||
    msg.includes("failed to fetch") ||
    msg.includes("load failed") ||
    msg.includes("ajaxerror")
  );
}
