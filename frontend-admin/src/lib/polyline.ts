/**
 * Giải mã chuỗi Encoded Polyline (chuẩn Google / Goong) sang danh sách tọa độ [lng, lat] cho MapLibre GL.
 */
export function decodePolylineToLngLat(encoded?: string | null): [number, number][] {
  if (!encoded || !encoded.trim()) return [];
  const points: [number, number][] = [];
  let index = 0;
  const len = encoded.length;
  let lat = 0;
  let lng = 0;

  try {
    while (index < len) {
      let b: number;
      let shift = 0;
      let result = 0;
      do {
        b = encoded.charCodeAt(index++) - 63;
        result |= (b & 0x1f) << shift;
        shift += 5;
      } while (b >= 0x20 && index < len);
      lat += (result & 1) !== 0 ? ~(result >> 1) : result >> 1;

      shift = 0;
      result = 0;
      do {
        if (index >= len) break;
        b = encoded.charCodeAt(index++) - 63;
        result |= (b & 0x1f) << shift;
        shift += 5;
      } while (b >= 0x20 && index < len);
      lng += (result & 1) !== 0 ? ~(result >> 1) : result >> 1;

      points.push([lng / 1e5, lat / 1e5]);
    }
  } catch {
    return [];
  }
  return points;
}

function distSq(a: [number, number], b: [number, number]): number {
  const dx = a[0] - b[0];
  const dy = a[1] - b[1];
  return dx * dx + dy * dy;
}

/**
 * Neo điểm đầu và điểm cuối thực tế (tài xế / điểm đón / điểm trả) trực tiếp vào tuyến polyline
 * để icon khách và tài xế LUÔN nằm khớp chính xác trên hai đầu tuyến đường đã nối.
 */
export function anchorRouteEndpoints(
  coords: [number, number][],
  startPos?: [number, number] | null,
  endPos?: [number, number] | null
): [number, number][] {
  if (coords.length < 2) {
    if (startPos && endPos) return [startPos, endPos];
    return coords;
  }

  const anchored: [number, number][] = [...coords];
  if (startPos && distSq(anchored[0], startPos) > 1e-10) {
    anchored.unshift(startPos);
  }
  if (endPos && distSq(anchored[anchored.length - 1], endPos) > 1e-10) {
    anchored.push(endPos);
  }
  return anchored;
}

/**
 * Chiếu vuông góc một điểm [lng, lat] lên đoạn thẳng A -> B gần nhất trên tuyến đường.
 * Trả về điểm bám tuyến chính xác (snappedPos), đoạn đã đi (traveled) và đoạn còn lại (remaining),
 * đảm bảo icon tài xế luôn trượt mượt 100% NẰM TRÊN tuyến đường đã nối.
 */
export function splitRouteAtPosition(
  coords: [number, number][],
  currentPos?: [number, number] | null
): {
  snappedPos: [number, number] | null;
  traveled: [number, number][];
  remaining: [number, number][];
} {
  if (coords.length < 2) {
    return { snappedPos: currentPos ?? null, traveled: [], remaining: coords };
  }
  if (!currentPos) {
    return { snappedPos: null, traveled: [], remaining: coords };
  }

  let bestSeg = 0;
  let bestProj: [number, number] = coords[0];
  let bestDistSq = Number.POSITIVE_INFINITY;

  for (let i = 0; i < coords.length - 1; i++) {
    const a = coords[i];
    const b = coords[i + 1];
    const abx = b[0] - a[0];
    const aby = b[1] - a[1];
    const abLenSq = abx * abx + aby * aby;
    let t = 0;
    if (abLenSq > 1e-14) {
      t = ((currentPos[0] - a[0]) * abx + (currentPos[1] - a[1]) * aby) / abLenSq;
      t = Math.max(0, Math.min(1, t));
    }
    const proj: [number, number] = [a[0] + abx * t, a[1] + aby * t];
    const dSq = distSq(currentPos, proj);
    if (dSq < bestDistSq) {
      bestDistSq = dSq;
      bestSeg = i;
      bestProj = proj;
    }
  }

  // Nếu tọa độ hiện tại quá xa tuyến (> ~150m ≈ 0.0014 độ), giữ nguyên currentPos làm điểm nối
  const snappedPos: [number, number] = bestDistSq <= 0.0014 * 0.0014 ? bestProj : currentPos;

  const traveled: [number, number][] = [...coords.slice(0, bestSeg + 1), snappedPos];
  const remaining: [number, number][] = [snappedPos, ...coords.slice(bestSeg + 1)];

  return {
    snappedPos,
    traveled: traveled.length >= 2 ? traveled : [],
    remaining: remaining.length >= 2 ? remaining : [snappedPos, coords[coords.length - 1]],
  };
}
