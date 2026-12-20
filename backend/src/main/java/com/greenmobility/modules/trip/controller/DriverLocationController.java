package com.greenmobility.modules.trip.controller;

import com.greenmobility.common.util.GeoProjectionUtil;
import com.greenmobility.modules.trip.config.TrackingFilterProperties;
import com.greenmobility.modules.trip.dto.DriverLocationBroadcastDto;
import com.greenmobility.modules.trip.dto.DriverLocationUpdateMessage;
import com.greenmobility.modules.trip.entity.Trip;
import com.greenmobility.modules.trip.entity.TripStatus;
import com.greenmobility.modules.trip.repository.TripRepository;
import com.greenmobility.modules.trip.service.GeofenceService;
import com.greenmobility.modules.trip.service.GpsKalmanFilterService;
import com.greenmobility.modules.trip.service.GpsTelemetryService;
import com.greenmobility.modules.trip.service.MapMatchingService;
import com.greenmobility.modules.trip.service.TripEtaService;
import com.greenmobility.modules.trip.service.TripService;
import com.greenmobility.modules.trip.service.TripTrackingRedisService;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;

import java.security.Principal;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * STOMP WebSocket Controller handling real-time GPS telemetry streaming from drivers.
 * Listens on /app/driver/location-update and broadcasts to /topic/driver-location/{driverId}.
 */
@Controller
public class DriverLocationController {

    private static final Logger log = LoggerFactory.getLogger(DriverLocationController.class);
    private static final double HIGH_SPEED_THRESHOLD_KMH = 120.0;
    private static final double IMPLIED_SPEED_MIN_DISTANCE_M = 500.0;
    private static final double IMPLIED_SPEED_MAX_WINDOW_S = 60.0;
    private static final double BATTERY_MISMATCH_MIN_DISTANCE_M = 3_000.0;

    private final TripRepository tripRepository;
    private final TripService tripService;
    private final GpsTelemetryService gpsTelemetryService;
    private final TripTrackingRedisService tripTrackingRedisService;
    private final GeofenceService geofenceService;
    private final TripEtaService tripEtaService;
    private final SimpMessagingTemplate messagingTemplate;
    private final GpsKalmanFilterService gpsKalmanFilterService;
    private final MapMatchingService mapMatchingService;
    private final TrackingFilterProperties trackingFilterProperties;

    @Autowired(required = false)
    private com.greenmobility.modules.trip.service.TripDemoSimulationService tripDemoSimulationService;

    @Autowired(required = false)
    private com.greenmobility.modules.fraud.api.FraudModuleApi fraudModuleApi;

    public DriverLocationController(TripRepository tripRepository,
                                    TripService tripService,
                                    GpsTelemetryService gpsTelemetryService,
                                    TripTrackingRedisService tripTrackingRedisService,
                                    GeofenceService geofenceService,
                                    TripEtaService tripEtaService,
                                    SimpMessagingTemplate messagingTemplate) {
        this(tripRepository, tripService, gpsTelemetryService, tripTrackingRedisService,
                geofenceService, tripEtaService, messagingTemplate,
                null, null, new TrackingFilterProperties());
    }

    @Autowired
    public DriverLocationController(TripRepository tripRepository,
                                    TripService tripService,
                                    GpsTelemetryService gpsTelemetryService,
                                    TripTrackingRedisService tripTrackingRedisService,
                                    GeofenceService geofenceService,
                                    TripEtaService tripEtaService,
                                    SimpMessagingTemplate messagingTemplate,
                                    @Autowired(required = false) GpsKalmanFilterService gpsKalmanFilterService,
                                    @Autowired(required = false) MapMatchingService mapMatchingService,
                                    @Autowired(required = false) TrackingFilterProperties trackingFilterProperties) {
        this.tripRepository = tripRepository;
        this.tripService = tripService;
        this.gpsTelemetryService = gpsTelemetryService;
        this.tripTrackingRedisService = tripTrackingRedisService;
        this.geofenceService = geofenceService;
        this.tripEtaService = tripEtaService;
        this.messagingTemplate = messagingTemplate;
        this.gpsKalmanFilterService = gpsKalmanFilterService;
        this.mapMatchingService = mapMatchingService;
        this.trackingFilterProperties = trackingFilterProperties != null
                ? trackingFilterProperties
                : new TrackingFilterProperties();
    }

    /**
     * Process real-time GPS location update from driver (sent every 3-5 seconds).
     *
     * Real-time pipeline:
     * 1. Validate driver ownership, trip status, coordinates & demo simulation guard
     * 2. Anti-fraud evaluation on RAW device coordinates (before any smoothing/snapping)
     * 3. Fast pre-filter (drop low accuracy > 50m or teleport jumps > 500m / 3s)
     * 4. Kalman filter smoothing (Redis-backed per-trip state)
     * 5. Internal polyline Map-Matching (snap only within <= 35m < 100m reroute threshold)
     * 6. Persist filtered + raw audit coordinates to MongoDB
     * 7. Dynamic ETA recalculation, Redis tracking update & WebSocket broadcast
     */
    @MessageMapping("/driver/location-update")
    public void handleLocationUpdate(@Valid @Payload DriverLocationUpdateMessage message,
                                     SimpMessageHeaderAccessor headerAccessor,
                                     Principal principal) {

        if (message == null || message.getTripId() == null
                || message.getLat() == null || message.getLng() == null) {
            log.warn("Received invalid location update: message, tripId, lat, or lng is null");
            return;
        }

        double rawLat = message.getLat();
        double rawLng = message.getLng();
        if (!Double.isFinite(rawLat) || !Double.isFinite(rawLng)
                || Math.abs(rawLat) > 90.0 || Math.abs(rawLng) > 180.0) {
            log.warn("Received invalid GPS coordinates for trip {}: ({}, {})",
                    message.getTripId(), rawLat, rawLng);
            return;
        }

        UUID tripId = message.getTripId();
        Optional<Trip> tripOpt = tripRepository.findById(tripId);
        if (tripOpt.isEmpty()) {
            log.warn("Location update rejected: Trip {} not found", tripId);
            return;
        }

        Trip trip = tripOpt.get();
        UUID driverId = trip.getDriverId();

        // 1. Validate driver ownership via STOMP Principal (resolves to driverProfile.id)
        if (principal != null && driverId != null) {
            String principalDriverId = principal.getName();
            if (!driverId.toString().equalsIgnoreCase(principalDriverId)) {
                log.warn("Security warning: Principal {} attempted to send location for driver {} on trip {}",
                        principalDriverId, driverId, tripId);
                return;
            }
        }

        TripStatus status = trip.getStatus();
        if (status != TripStatus.DRIVER_ARRIVING && status != TripStatus.ARRIVED && status != TripStatus.IN_TRIP) {
            log.debug("Trip {} is in status {}, skipping real-time tracking broadcast", tripId, status);
            return;
        }

        // Tránh client gửi tọa độ giả chậm ghi đè lên luồng mô phỏng 10s đang chạy trên backend
        if (status == TripStatus.IN_TRIP && tripDemoSimulationService != null && tripDemoSimulationService.isSimulating(tripId)) {
            return;
        }

        Instant timestamp = message.getTimestamp() != null ? message.getTimestamp() : Instant.now();
        long timestampMs = timestamp.toEpochMilli();
        String currentPhase = status.name();

        // Read previous driver location safely for anti-fraud & pre-filter fallback
        Double prevLat = null;
        Double prevLng = null;
        Integer prevBattery = null;
        Long prevUpdatedAtMs = null;
        if (driverId != null) {
            try {
                Map<String, String> prevLoc = tripTrackingRedisService.getDriverLatestLocation(driverId);
                if (prevLoc != null && !prevLoc.isEmpty()) {
                    prevLat = parseDoubleOrNull(prevLoc.get("lat"));
                    prevLng = parseDoubleOrNull(prevLoc.get("lng"));
                    prevBattery = parseIntOrNull(prevLoc.get("batteryPercent"));
                    prevUpdatedAtMs = parseLongOrNull(prevLoc.get("updatedAt"));
                }
            } catch (Exception e) {
                log.debug("Could not read previous driver location from Redis for driver {}: {}",
                        driverId, e.getMessage());
            }
        }

        // [Bước 1] Anti-Fraud ALWAYS evaluates on RAW coordinates before any filtering/snapping
        if (Boolean.TRUE.equals(message.getIsMockLocation())) {
            log.warn("SUSPICIOUS: Mock location detected from driver {} for trip {} at ({}, {})",
                    driverId, tripId, rawLat, rawLng);
        }
        if (fraudModuleApi != null && shouldEvaluateFraud(
                prevLat, prevLng, prevBattery, prevUpdatedAtMs,
                rawLat, rawLng, message.getSpeedKmh(), message.getBatteryPercent(),
                message.getIsMockLocation())) {
            fraudModuleApi.evaluateTelemetryForFraud(
                    tripId,
                    driverId,
                    trip.getCustomerId(),
                    prevLat,
                    prevLng,
                    prevBattery,
                    prevUpdatedAtMs,
                    rawLat,
                    rawLng,
                    message.getSpeedKmh(),
                    message.getBatteryPercent(),
                    message.getIsMockLocation(),
                    true
            );
        }

        // [Bước 2] Fast pre-filter (drop low accuracy or impossible teleportation jump)
        GpsKalmanFilterService.KalmanState existingKalmanState = null;
        if (gpsKalmanFilterService != null) {
            existingKalmanState = gpsKalmanFilterService.getState(tripId).orElse(null);
        }
        if (shouldDropByPreFilter(tripId, currentPhase, rawLat, rawLng, message.getAccuracy(),
                timestampMs, existingKalmanState, prevLat, prevLng, prevUpdatedAtMs)) {
            return;
        }

        // [Bước 3] Kalman filter smoothing
        double filteredLat = rawLat;
        double filteredLng = rawLng;
        if (gpsKalmanFilterService != null) {
            GpsKalmanFilterService.KalmanResult kalmanResult = gpsKalmanFilterService.filter(
                    tripId,
                    currentPhase,
                    rawLat,
                    rawLng,
                    message.getAccuracy(),
                    message.getSpeedKmh(),
                    timestampMs
            );
            filteredLat = kalmanResult.lat();
            filteredLng = kalmanResult.lng();
        }

        // [Bước 4] Map-Matching (Snap-to-Road on Redis routePolyline within <= 35m)
        double finalLat = filteredLat;
        double finalLng = filteredLng;
        Double finalBearing = message.getBearing();
        if (mapMatchingService != null && status != TripStatus.ARRIVED) {
            MapMatchingService.SnapResult snapResult = mapMatchingService.snapToRoute(
                    tripId, filteredLat, filteredLng, message.getBearing()
            );
            finalLat = snapResult.lat();
            finalLng = snapResult.lng();
            finalBearing = snapResult.bearing();
        }

        // [Bước 5] Save filtered GPS point + raw coordinates for audit in MongoDB
        try {
            gpsTelemetryService.saveGpsPoint(
                    tripId.toString(),
                    driverId != null ? driverId.toString() : "",
                    trip.getVehicleType().name(),
                    currentPhase,
                    finalLat,
                    finalLng,
                    rawLat,
                    rawLng,
                    message.getSpeedKmh(),
                    finalBearing,
                    message.getAltitude(),
                    message.getAccuracy(),
                    message.getBatteryPercent(),
                    message.getIsMockLocation(),
                    timestamp
            );
        } catch (Exception e) {
            log.error("Failed to save GPS point to MongoDB for trip {}: {}", tripId, e.getMessage());
        }

        // Không tự động chuyển ARRIVED để tài xế chủ động bấm xác nhận đã đến điểm đón khi demo

        // [Bước 6] Dynamic ETA recalculation
        double targetLat;
        double targetLng;
        if (currentPhase.equals(TripStatus.DRIVER_ARRIVING.name())) {
            targetLat = trip.getPickupLat();
            targetLng = trip.getPickupLng();
        } else {
            targetLat = trip.getDropoffLat();
            targetLng = trip.getDropoffLng();
        }

        TripEtaService.EtaResult etaResult = tripEtaService.calculateEta(
                tripId,
                finalLat,
                finalLng,
                targetLat,
                targetLng,
                trip.getVehicleType().name(),
                message.getSpeedKmh()
        );

        // Update Redis tracking cache
        try {
            tripTrackingRedisService.updateDriverLocation(
                    tripId,
                    driverId,
                    finalLat,
                    finalLng,
                    finalBearing,
                    message.getSpeedKmh(),
                    message.getBatteryPercent(),
                    etaResult.etaSeconds(),
                    etaResult.distanceRemainingM()
            );
        } catch (Exception e) {
            log.error("Failed to update Redis tracking for trip {}: {}", tripId, e.getMessage());
        }

        // Broadcast to customer channel /topic/driver-location/{driverId}
        if (driverId != null) {
            DriverLocationBroadcastDto broadcastDto = new DriverLocationBroadcastDto(
                    driverId,
                    finalLat,
                    finalLng,
                    finalBearing,
                    message.getSpeedKmh(),
                    message.getBatteryPercent(),
                    etaResult.etaSeconds(),
                    etaResult.distanceRemainingM(),
                    currentPhase,
                    timestamp
            );

            messagingTemplate.convertAndSend("/topic/driver-location/" + driverId, broadcastDto);
            log.trace("Broadcasted location for driver {} to /topic/driver-location/{}", driverId, driverId);
        }
    }

    private boolean shouldEvaluateFraud(Double prevLat, Double prevLng,
                                        Integer prevBattery, Long prevUpdatedAtMs,
                                        double rawLat, double rawLng,
                                        Double reportedSpeedKmh, Integer newBattery,
                                        Boolean isMockLocation) {
        if (Boolean.TRUE.equals(isMockLocation)) {
            return true;
        }
        if (reportedSpeedKmh != null && reportedSpeedKmh > HIGH_SPEED_THRESHOLD_KMH) {
            return true;
        }
        if (prevLat == null || prevLng == null) {
            return false;
        }

        double distanceM = GeoProjectionUtil.haversineMeters(prevLat, prevLng, rawLat, rawLng);
        if (prevUpdatedAtMs != null && prevUpdatedAtMs > 0) {
            double deltaSeconds = Math.max(1.0, (System.currentTimeMillis() - prevUpdatedAtMs) / 1000.0);
            double impliedSpeedKmh = (distanceM / 1000.0) / (deltaSeconds / 3600.0);
            if (deltaSeconds <= IMPLIED_SPEED_MAX_WINDOW_S
                    && distanceM >= IMPLIED_SPEED_MIN_DISTANCE_M
                    && impliedSpeedKmh > HIGH_SPEED_THRESHOLD_KMH) {
                return true;
            }
        }
        if (prevBattery != null && newBattery != null
                && distanceM >= BATTERY_MISMATCH_MIN_DISTANCE_M
                && (prevBattery - newBattery) <= 0) {
            return true;
        }
        return false;
    }

    private boolean shouldDropByPreFilter(UUID tripId,
                                          String currentPhase,
                                          double rawLat,
                                          double rawLng,
                                          Double accuracyM,
                                          long timestampMs,
                                          GpsKalmanFilterService.KalmanState kalmanState,
                                          Double prevLat,
                                          Double prevLng,
                                          Long prevUpdatedAtMs) {
        TrackingFilterProperties.PreFilter cfg = trackingFilterProperties.getPreFilter();
        if (!cfg.isEnabled()) {
            return false;
        }

        if (accuracyM != null && accuracyM > cfg.getMaxAccuracyM()) {
            log.debug("Pre-filter dropped low-accuracy ping for trip {}: accuracy={}m > {}m",
                    tripId, accuracyM, cfg.getMaxAccuracyM());
            return true;
        }

        Double refLat = null;
        Double refLng = null;
        Long refTimestampMs = null;

        if (kalmanState != null && currentPhase.equals(kalmanState.phase())) {
            refLat = kalmanState.lat();
            refLng = kalmanState.lng();
            refTimestampMs = kalmanState.timestampMs();
        } else if (gpsKalmanFilterService == null && prevLat != null && prevLng != null && prevUpdatedAtMs != null) {
            refLat = prevLat;
            refLng = prevLng;
            refTimestampMs = prevUpdatedAtMs;
        }

        if (refLat != null && refLng != null && refTimestampMs != null) {
            double dtSeconds = (timestampMs - refTimestampMs) / 1000.0;
            if (dtSeconds > 0.0 && dtSeconds <= cfg.getMaxTeleportWindowS()) {
                double jumpM = GeoProjectionUtil.haversineMeters(refLat, refLng, rawLat, rawLng);
                if (jumpM > cfg.getMaxTeleportDistanceM()) {
                    log.warn("Pre-filter dropped teleport jump for trip {}: jump={}m in {}s",
                            tripId, Math.round(jumpM), dtSeconds);
                    return true;
                }
            }
        }

        return false;
    }

    private Double parseDoubleOrNull(String val) {
        if (val == null || val.isBlank()) return null;
        try { return Double.parseDouble(val); } catch (NumberFormatException e) { return null; }
    }

    private Integer parseIntOrNull(String val) {
        if (val == null || val.isBlank()) return null;
        try { return Integer.parseInt(val); } catch (NumberFormatException e) { return null; }
    }

    private Long parseLongOrNull(String val) {
        if (val == null || val.isBlank()) return null;
        try { return Long.parseLong(val); } catch (NumberFormatException e) { return null; }
    }
}
