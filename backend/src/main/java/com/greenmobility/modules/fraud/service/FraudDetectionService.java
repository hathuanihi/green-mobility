package com.greenmobility.modules.fraud.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.greenmobility.modules.fraud.entity.FraudAlert;
import com.greenmobility.modules.fraud.repository.FraudAlertRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Real-time GPS & EV battery anti-fraud evaluator.
 * Automatically persists PENDING FraudAlert records whenever driver telemetry exhibits:
 * 1. GPS_SPOOFING: Mock Location Provider (isMockLocation=true) or impossible teleportation jump.
 * 2. HIGH_SPEED_ANOMALY: Reported or implied velocity exceeding 120 km/h urban safety cap.
 * 3. BATTERY_DRAIN_MISMATCH: Significant travel (>= 3 km) without corresponding EV battery drain.
 */
@Service
public class FraudDetectionService {

    private static final Logger log = LoggerFactory.getLogger(FraudDetectionService.class);
    private static final double EARTH_RADIUS_METERS = 6_371_000.0;
    private static final double MAX_SAFE_SPEED_KMH = 120.0;
    private static final double TELEPORT_SPEED_KMH = 180.0;
    private static final double TELEPORT_MIN_DISTANCE_M = 1_000.0;
    private static final double TELEPORT_MAX_WINDOW_S = 30.0;
    private static final double BATTERY_MISMATCH_MIN_DISTANCE_M = 3_000.0;
    private static final double BATTERY_MISMATCH_MAX_WINDOW_S = 300.0;

    private final FraudAlertRepository fraudAlertRepository;
    private final ObjectMapper objectMapper;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.greenmobility.modules.notification.api.NotificationModuleApi notificationModuleApi;

    public FraudDetectionService(FraudAlertRepository fraudAlertRepository, ObjectMapper objectMapper) {
        this.fraudAlertRepository = fraudAlertRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public List<String> evaluateTelemetryForFraud(
            UUID tripId,
            UUID driverId,
            UUID customerId,
            Double prevLat,
            Double prevLng,
            Integer prevBatteryPercent,
            Long prevUpdatedAtMs,
            double newLat,
            double newLng,
            Double reportedSpeedKmh,
            Integer newBatteryPercent,
            Boolean isMockLocation,
            boolean inActiveTrip) {

        List<String> triggeredTypes = new ArrayList<>();
        long nowMs = System.currentTimeMillis();

        Double distanceM = null;
        Double deltaSeconds = null;
        Double impliedSpeedKmh = null;
        if (prevLat != null && prevLng != null) {
            distanceM = calculateHaversineDistance(prevLat, prevLng, newLat, newLng);
            if (prevUpdatedAtMs != null && prevUpdatedAtMs > 0) {
                deltaSeconds = Math.max(1.0, (nowMs - prevUpdatedAtMs) / 1000.0);
                impliedSpeedKmh = (distanceM / 1000.0) / (deltaSeconds / 3600.0);
            }
        }

        Integer batteryDrop = (prevBatteryPercent != null && newBatteryPercent != null)
                ? (prevBatteryPercent - newBatteryPercent)
                : null;

        boolean gpsSpoofingFlagged = false;

        // Rule 1A: Explicit Mock Location flag
        if (Boolean.TRUE.equals(isMockLocation)) {
            Map<String, Object> details = new LinkedHashMap<>();
            StringBuilder reason = new StringBuilder(
                    "Phát hiện ứng dụng giả lập vị trí (isMockLocation=true) trên thiết bị tài xế.");
            if (distanceM != null && distanceM >= 500.0 && deltaSeconds != null && deltaSeconds <= 60.0) {
                reason.append(String.format(Locale.US,
                        " Tọa độ dịch chuyển %.2f km trong %.0f giây (~%.0f km/h).",
                        distanceM / 1000.0, deltaSeconds, impliedSpeedKmh));
                details.put("distance_jump_km", round2(distanceM / 1000.0));
                details.put("speed_recorded", String.format(Locale.US, "%.0f km/h", impliedSpeedKmh));
            }
            if (batteryDrop != null && batteryDrop <= 0 && distanceM != null && distanceM >= 1000.0) {
                reason.append(" Pin xe giảm 0%.");
                details.put("battery_drop_percent", 0);
            }
            details.put("reason", reason.toString());
            details.put("app", "Mock Location Provider (isMockLocation=true)");
            details.put("coords", String.format(Locale.US, "%.5f, %.5f", newLat, newLng));

            saveAlert(tripId, driverId, customerId, "GPS_SPOOFING", new BigDecimal("98.50"), details);
            triggeredTypes.add("GPS_SPOOFING");
            gpsSpoofingFlagged = true;
        }
        // Rule 1B: Impossible teleportation jump (>= 1km within <= 30s at >= 180 km/h)
        else if (distanceM != null && deltaSeconds != null && impliedSpeedKmh != null
                && deltaSeconds <= TELEPORT_MAX_WINDOW_S
                && distanceM >= TELEPORT_MIN_DISTANCE_M
                && impliedSpeedKmh >= TELEPORT_SPEED_KMH) {

            Map<String, Object> details = new LinkedHashMap<>();
            StringBuilder reason = new StringBuilder(String.format(Locale.US,
                    "Phát hiện nhảy cóc tọa độ bất thường (Teleportation): dịch chuyển %.2f km chỉ trong %.0f giây (~%.0f km/h).",
                    distanceM / 1000.0, deltaSeconds, impliedSpeedKmh));
            if (batteryDrop != null && batteryDrop <= 0) {
                reason.append(" Pin xe không suy giảm (0%) — nghi vấn dùng công cụ FakeGPS cày điểm Carbon.");
                details.put("battery_drop_percent", 0);
            }
            details.put("reason", reason.toString());
            details.put("app", "GPS Teleportation Anomaly Detector");
            details.put("speed_recorded", String.format(Locale.US, "%.0f km/h", impliedSpeedKmh));
            details.put("distance_jump_km", round2(distanceM / 1000.0));
            details.put("delta_seconds", Math.round(deltaSeconds));
            details.put("prev_coords", String.format(Locale.US, "%.5f, %.5f", prevLat, prevLng));
            details.put("new_coords", String.format(Locale.US, "%.5f, %.5f", newLat, newLng));

            BigDecimal risk = impliedSpeedKmh >= 500.0 ? new BigDecimal("97.80") : new BigDecimal("95.20");
            saveAlert(tripId, driverId, customerId, "GPS_SPOOFING", risk, details);
            triggeredTypes.add("GPS_SPOOFING");
            gpsSpoofingFlagged = true;
        }

        // Rule 2: High speed anomaly (> 120 km/h reported OR implied)
        if (reportedSpeedKmh != null && reportedSpeedKmh > MAX_SAFE_SPEED_KMH) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("reason", String.format(Locale.US,
                    "Phương tiện ghi nhận vận tốc %.1f km/h vượt ngưỡng an toàn cho phép (%.0f km/h).",
                    reportedSpeedKmh, MAX_SAFE_SPEED_KMH));
            details.put("speed_recorded", String.format(Locale.US, "%.1f km/h", reportedSpeedKmh));
            details.put("speed_limit", String.format(Locale.US, "%.0f km/h", MAX_SAFE_SPEED_KMH));
            details.put("coords", String.format(Locale.US, "%.5f, %.5f", newLat, newLng));

            double rawRisk = Math.min(95.0, 82.0 + (reportedSpeedKmh - MAX_SAFE_SPEED_KMH) * 0.2);
            saveAlert(tripId, driverId, customerId, "HIGH_SPEED_ANOMALY",
                    BigDecimal.valueOf(rawRisk).setScale(2, RoundingMode.HALF_UP), details);
            triggeredTypes.add("HIGH_SPEED_ANOMALY");
        } else if (!gpsSpoofingFlagged
                && distanceM != null && deltaSeconds != null && impliedSpeedKmh != null
                && deltaSeconds <= 60.0
                && distanceM >= 500.0
                && impliedSpeedKmh > MAX_SAFE_SPEED_KMH) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("reason", String.format(Locale.US,
                    "Tốc độ dịch chuyển tính toán đạt %.1f km/h (%.2f km trong %.0f giây), vượt giới hạn %.0f km/h.",
                    impliedSpeedKmh, distanceM / 1000.0, deltaSeconds, MAX_SAFE_SPEED_KMH));
            details.put("speed_recorded", String.format(Locale.US, "%.1f km/h", impliedSpeedKmh));
            details.put("speed_limit", String.format(Locale.US, "%.0f km/h", MAX_SAFE_SPEED_KMH));
            details.put("distance_km", round2(distanceM / 1000.0));

            saveAlert(tripId, driverId, customerId, "HIGH_SPEED_ANOMALY", new BigDecimal("86.50"), details);
            triggeredTypes.add("HIGH_SPEED_ANOMALY");
        }

        // Rule 3: EV battery drain mismatch (moved >= 3km within 5 min with 0% or negative battery drain)
        if (!gpsSpoofingFlagged
                && distanceM != null && distanceM >= BATTERY_MISMATCH_MIN_DISTANCE_M
                && batteryDrop != null && batteryDrop <= 0
                && (inActiveTrip || (deltaSeconds != null && deltaSeconds <= BATTERY_MISMATCH_MAX_WINDOW_S))) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("reason", String.format(Locale.US,
                    "Di chuyển %.2f km nhưng dung lượng pin xe điện không giảm (từ %d%% → %d%%) — nghi vấn khống quãng đường nhận điểm Carbon.",
                    distanceM / 1000.0, prevBatteryPercent, newBatteryPercent));
            details.put("distance", String.format(Locale.US, "%.2f km", distanceM / 1000.0));
            details.put("prev_battery_percent", prevBatteryPercent);
            details.put("current_battery_percent", newBatteryPercent);
            details.put("battery_drop_percent", batteryDrop);

            saveAlert(tripId, driverId, customerId, "BATTERY_DRAIN_MISMATCH", new BigDecimal("81.50"), details);
            triggeredTypes.add("BATTERY_DRAIN_MISMATCH");
        }

        return triggeredTypes;
    }

    private void saveAlert(UUID tripId, UUID driverId, UUID customerId,
                           String alertType, BigDecimal riskScore, Map<String, Object> detailsMap) {
        try {
            String detailsJson = objectMapper.writeValueAsString(detailsMap);
            FraudAlert alert = new FraudAlert(tripId, driverId, customerId, alertType, riskScore, detailsJson);
            FraudAlert saved = fraudAlertRepository.save(alert);
            log.warn("FRAUD ALERT CREATED: type={}, driverId={}, tripId={}, riskScore={}",
                    alertType, driverId, tripId, riskScore);
            if (notificationModuleApi != null) {
                String reason = String.valueOf(detailsMap.getOrDefault("reason", "Phát hiện hành vi bất thường"));
                notificationModuleApi.notifyAdmins(
                        "FRAUD_ALERT_DETECTED",
                        "Cảnh báo gian lận " + alertType + " (Risk " + riskScore + "%)",
                        reason,
                        Map.of("alertId", saved.getId() != null ? saved.getId().toString() : "",
                                "alertType", alertType,
                                "riskScore", riskScore.doubleValue())
                );
            }
        } catch (JsonProcessingException e) {
            log.error("Failed to serialize fraud alert details: {}", e.getMessage());
        }
    }

    private double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private double calculateHaversineDistance(double lat1, double lng1, double lat2, double lng2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return EARTH_RADIUS_METERS * c;
    }
}
