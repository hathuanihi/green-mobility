export const FRAUD_ALERT_TYPE_LABELS: Record<string, string> = {
  GPS_SPOOFING: "Giả lập vị trí GPS",
  HIGH_SPEED_ANOMALY: "Vượt tốc độ an toàn",
  BATTERY_DRAIN_MISMATCH: "Lệch tiêu hao pin và quãng đường",
  ML_ANOMALY_DETECTED: "Hành trình bất thường (AI phát hiện)",
  CARBON_FARMING: "Nghi vấn cày điểm Carbon",
  WALLET_ANOMALY: "Giao dịch ví bất thường",
  TELEPORTATION: "Nhảy cóc tọa độ GPS",
  COLLUSION: "Nghi vấn thông đồng chuyến đi",
};

export const FRAUD_ALERT_TYPE_OPTIONS: { value: string; label: string }[] = [
  { value: "ALL", label: "Tất cả loại" },
  { value: "GPS_SPOOFING", label: "Giả lập vị trí GPS" },
  { value: "HIGH_SPEED_ANOMALY", label: "Vượt tốc độ an toàn" },
  { value: "BATTERY_DRAIN_MISMATCH", label: "Lệch tiêu hao pin" },
  { value: "ML_ANOMALY_DETECTED", label: "Hành trình bất thường (AI)" },
  { value: "CARBON_FARMING", label: "Nghi vấn cày điểm Carbon" },
  { value: "WALLET_ANOMALY", label: "Giao dịch ví bất thường" },
];

export const FRAUD_ALERT_DEFAULT_REASONS: Record<string, string> = {
  GPS_SPOOFING: "Phát hiện giả lập vị trí GPS hoặc nhảy cóc tọa độ bất thường.",
  HIGH_SPEED_ANOMALY: "Vi phạm tốc độ an toàn vượt ngưỡng 120 km/h.",
  BATTERY_DRAIN_MISMATCH: "Lệch tiêu hao pin so với quãng đường (nghi vấn cày điểm Carbon).",
  ML_ANOMALY_DETECTED: "Mô hình AI phát hiện thông số hành trình bất thường so với chuẩn vận hành.",
  CARBON_FARMING: "Nghi vấn thông đồng lặp nhiều chuyến ngắn để trục lợi điểm Carbon.",
  WALLET_ANOMALY: "Phát hiện tần suất giao dịch ví bất thường trong thời gian ngắn.",
};

const DETECTION_SOURCE_LABELS: Record<string, string> = {
  RULE_ENGINE: "Bộ luật thời gian thực",
  ISOLATION_FOREST: "AI Isolation Forest",
  PYTHON_SIDECAR: "AI Phân tích chuyên sâu",
  HYBRID: "Kết hợp Luật & AI",
};

const ML_ALGORITHM_LABELS: Record<string, string> = {
  ISOLATION_FOREST_JAVA: "Isolation Forest",
  ISOLATION_FOREST_PYTHON: "Isolation Forest",
  ISOLATION_FOREST: "Isolation Forest",
};

const RESOLUTION_STATUS_LABELS: Record<string, string> = {
  PENDING: "Chờ xử lý",
  INVESTIGATING: "Đang điều tra",
  RESOLVED: "Đã giải quyết",
  DISMISSED: "Đã bỏ qua",
  CONFIRMED_FRAUD_BANNED: "Đã xác nhận gian lận",
};

const FEATURE_CONTRIBUTION_LABELS: Record<string, string> = {
  avg_speed_kmh: "Tốc độ trung bình (km/h)",
  max_accel_ms2: "Gia tốc cực đại (m/s²)",
  bearing_variance: "Độ biến thiên hướng di chuyển",
  mock_provider_flag: "Dấu hiệu giả lập GPS",
  distance_ratio_to_osrm: "Tỉ lệ quãng đường thực tế / chuẩn",
  trip_duration_ratio: "Tỉ lệ thời gian thực tế / dự kiến",
  battery_drain_ratio: "Tỉ lệ tiêu hao pin / quãng đường",
  pair_repeat_frequency_24h: "Tần suất lặp cặp Tài xế – Khách (24h)",
};

const EVIDENCE_FIELD_LABELS: Record<string, string> = {
  reason: "Mô tả phát hiện",
  app: "Nguồn / Công cụ nghi vấn",
  speed_recorded: "Tốc độ ghi nhận",
  speed_limit: "Giới hạn tốc độ",
  distance_jump_km: "Khoảng cách nhảy tọa độ",
  distance_km: "Quãng đường ghi nhận",
  distance: "Quãng đường",
  delta_seconds: "Khoảng thời gian",
  coords: "Tọa độ ghi nhận",
  prev_coords: "Tọa độ trước đó",
  new_coords: "Tọa độ sau khi nhảy",
  prev_battery_percent: "Mức pin trước đó",
  current_battery_percent: "Mức pin hiện tại",
  battery_drop_percent: "Độ sụt giảm pin",
  expected_kwh: "Điện năng tiêu thụ dự kiến",
  actual_kwh: "Điện năng tiêu thụ thực tế",
  route: "Tuyến đường",
  model_version: "Phiên bản mô hình AI",
  ml_anomaly_score: "Điểm bất thường AI",
  action_type: "Loại giao dịch",
  count_10m: "Số lần thực hiện (10 phút)",
};

function humanizeKey(raw: string): string {
  return raw
    .replace(/_/g, " ")
    .toLowerCase()
    .replace(/^\w/, (c) => c.toUpperCase());
}

export function getFraudAlertTitle(type?: string | null): string {
  if (!type) return "Cảnh báo bất thường";
  return FRAUD_ALERT_TYPE_LABELS[type.toUpperCase()] ?? humanizeKey(type);
}

export function getFraudAlertDefaultReason(type?: string | null): string {
  if (!type) return "Vi phạm chính sách an toàn và chống gian lận.";
  return (
    FRAUD_ALERT_DEFAULT_REASONS[type.toUpperCase()] ??
    "Vi phạm chính sách an toàn và chống gian lận."
  );
}

export function getDetectionSourceLabel(source?: string | null): string {
  if (!source) return "Bộ luật thời gian thực";
  return DETECTION_SOURCE_LABELS[source.toUpperCase()] ?? humanizeKey(source);
}

export function getMlAlgorithmLabel(algorithm?: string | null): string {
  if (!algorithm) return "AI Rừng Cô Lập (Isolation Forest)";
  return ML_ALGORITHM_LABELS[algorithm.toUpperCase()] ?? humanizeKey(algorithm);
}

export function getResolutionStatusLabel(status?: string | null): string {
  if (!status) return "Chờ xử lý";
  return RESOLUTION_STATUS_LABELS[status.toUpperCase()] ?? humanizeKey(status);
}

export function getFeatureContributionLabel(featureKey: string): string {
  return FEATURE_CONTRIBUTION_LABELS[featureKey] ?? humanizeKey(featureKey);
}

export function getEvidenceFieldLabel(key: string): string {
  return EVIDENCE_FIELD_LABELS[key] ?? humanizeKey(key);
}

export function formatEvidenceFieldValue(key: string, value: unknown): string {
  if (value === null || value === undefined) return "—";
  if (typeof value === "number") {
    if (key === "distance_jump_km" || key === "distance_km") return `${value} km`;
    if (key === "delta_seconds") return `${value} giây`;
    if (
      key === "prev_battery_percent" ||
      key === "current_battery_percent" ||
      key === "battery_drop_percent"
    ) {
      return `${value}%`;
    }
    if (key === "count_10m") return `${value} lần`;
    return String(value);
  }
  if (typeof value === "boolean") return value ? "Có" : "Không";
  if (typeof value === "object") return JSON.stringify(value);
  return String(value);
}
