package com.greenmobility.modules.trip.service;

import com.greenmobility.modules.trip.entity.TripGpsPoint;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Locale;

/**
 * Calculates actual trip distance from sequential GPS telemetry points.
 * Applies noise filtering to remove GPS anomalies (jumps, speed spikes, low accuracy,
 * non-increasing timestamps, and stationary jitter).
 *
 * Algorithm: Sequential Haversine Summation anchored on {@code lastValidPoint}
 * so anomalous intermediate points are cleanly bridged.
 */
@Service
public class ActualDistanceCalculator {

    private static final Logger log = LoggerFactory.getLogger(ActualDistanceCalculator.class);

    // Noise filter thresholds
    private static final double MAX_SPEED_MOTORBIKE_KMH = 90.0;  // Electric motorbike speed cap
    private static final double MAX_SPEED_CAR_KMH = 120.0;       // Electric car speed cap
    private static final double MAX_TELEPORT_DISTANCE_M = 500.0; // Reject jumps > 500m in <= 3 seconds
    private static final double MAX_TELEPORT_TIME_S = 3.0;       // Time window for teleportation detection
    private static final double MAX_ACCURACY_M = 50.0;           // Reject points with GPS accuracy > 50m
    private static final double MIN_MOVEMENT_DISTANCE_M = 5.0;   // Ignore stationary jitter < 5m

    private final GeofenceService geofenceService;

    public ActualDistanceCalculator(GeofenceService geofenceService) {
        this.geofenceService = geofenceService;
    }

    /**
     * Calculate the actual distance traveled from a sequence of GPS points.
     * Uses each point's {@code vehicleType} (if present) for speed-spike filtering.
     *
     * @param points GPS points ordered chronologically (ascending timestamp)
     * @return total distance in meters
     */
    public int calculateActualDistance(List<TripGpsPoint> points) {
        return calculateActualDistance(points, null);
    }

    /**
     * Calculate the actual distance traveled from a sequence of GPS points with
     * an explicit vehicle type override for speed-spike filtering.
     *
     * @param points GPS points ordered chronologically (ascending timestamp)
     * @param vehicleType e.g. {@code ELECTRIC_MOTORBIKE}, {@code ELECTRIC_CAR_4SEAT}, {@code ELECTRIC_CAR_7SEAT}
     * @return total distance in meters
     */
    public int calculateActualDistance(List<TripGpsPoint> points, String vehicleType) {
        if (points == null || points.size() < 2) {
            return 0;
        }

        double totalDistance = 0.0;
        int validSegments = 0;
        int filteredSegments = 0;
        TripGpsPoint lastValidPoint = null;

        for (int i = 0; i < points.size(); i++) {
            TripGpsPoint current = points.get(i);

            if (current == null || current.getLocation() == null || isLowAccuracy(current)) {
                filteredSegments++;
                continue;
            }

            if (lastValidPoint == null) {
                lastValidPoint = current;
                continue;
            }

            double timeDelta = getTimeDeltaSeconds(lastValidPoint, current);
            if (timeDelta <= 0.0) {
                filteredSegments++;
                log.debug("Filtered non-increasing timestamp at index {}: delta={}s",
                        i, String.format(Locale.US, "%.2f", timeDelta));
                continue;
            }

            double segmentDistance = geofenceService.calculateHaversineDistance(
                    lastValidPoint.getLat(), lastValidPoint.getLng(),
                    current.getLat(), current.getLng()
            );

            // Filter: Teleportation (> 500m in <= 3s)
            if (isTeleportation(segmentDistance, timeDelta)) {
                filteredSegments++;
                log.debug("Filtered teleportation: index={}, distance={}m, time={}s",
                        i, String.format(Locale.US, "%.0f", segmentDistance),
                        String.format(Locale.US, "%.1f", timeDelta));
                continue;
            }

            // Filter: Speed anomaly separated by vehicle type
            String effectiveVehicleType = (vehicleType != null && !vehicleType.isBlank())
                    ? vehicleType
                    : current.getVehicleType();
            double maxSpeedKmh = resolveMaxSpeedKmh(effectiveVehicleType);
            if (isSpeedAnomaly(segmentDistance, timeDelta, maxSpeedKmh)) {
                filteredSegments++;
                log.debug("Filtered speed anomaly: index={}, distance={}m, time={}s, speed={}km/h (cap={}km/h)",
                        i, String.format(Locale.US, "%.0f", segmentDistance),
                        String.format(Locale.US, "%.1f", timeDelta),
                        String.format(Locale.US, "%.1f", (segmentDistance / timeDelta) * 3.6),
                        String.format(Locale.US, "%.0f", maxSpeedKmh));
                continue;
            }

            // Filter: Stationary jitter (< 5m) while keeping lastValidPoint anchored
            if (segmentDistance < MIN_MOVEMENT_DISTANCE_M) {
                filteredSegments++;
                continue;
            }

            totalDistance += segmentDistance;
            validSegments++;
            lastValidPoint = current;
        }

        int result = (int) Math.round(totalDistance);
        log.info("Distance calculation: {} valid segments, {} filtered, total={}m",
                validSegments, filteredSegments, result);
        return result;
    }

    /**
     * Validate the ratio between actual and estimated distance.
     * Used for sanity checking and fraud detection.
     */
    public DistanceValidation validateDistanceRatio(int actualDistanceM, int estimatedDistanceM) {
        if (estimatedDistanceM <= 0) {
            return new DistanceValidation(0, true, false);
        }

        double ratio = (double) actualDistanceM / estimatedDistanceM;
        boolean isValid = ratio >= 0.85 && ratio <= 1.30;
        boolean isFraudSuspect = ratio > 1.30 || ratio < 0.50;

        log.info("Distance ratio validation: actual={}m, estimated={}m, ratio={}, valid={}, fraudSuspect={}",
                actualDistanceM, estimatedDistanceM,
                String.format(Locale.US, "%.2f", ratio), isValid, isFraudSuspect);

        return new DistanceValidation(ratio, isValid, isFraudSuspect);
    }

    /**
     * Get a fallback distance when actual GPS data is insufficient.
     * Uses the estimated distance from OSRM/Goong.
     */
    public int getFallbackDistance(int actualDistanceM, int estimatedDistanceM) {
        DistanceValidation validation = validateDistanceRatio(actualDistanceM, estimatedDistanceM);
        if (validation.ratio() < 0.85 && actualDistanceM > 0) {
            // Actual too short (possibly missing GPS data) -> use estimated
            log.warn("Actual distance too short ({}% of estimated), using estimated as fallback",
                    String.format(Locale.US, "%.0f", validation.ratio() * 100));
            return estimatedDistanceM;
        }
        return actualDistanceM;
    }

    // --- Private Helper Methods ---

    private double resolveMaxSpeedKmh(String vehicleType) {
        if ("ELECTRIC_MOTORBIKE".equalsIgnoreCase(vehicleType)) {
            return MAX_SPEED_MOTORBIKE_KMH;
        }
        return MAX_SPEED_CAR_KMH;
    }

    private boolean isLowAccuracy(TripGpsPoint point) {
        return point.getAccuracy() != null && point.getAccuracy() > MAX_ACCURACY_M;
    }

    private boolean isSpeedAnomaly(double distanceMeters, double timeDeltaSeconds, double maxSpeedKmh) {
        double speedKmh = (distanceMeters / timeDeltaSeconds) * 3.6;
        return speedKmh > maxSpeedKmh;
    }

    private boolean isTeleportation(double distanceMeters, double timeDeltaSeconds) {
        return distanceMeters > MAX_TELEPORT_DISTANCE_M && timeDeltaSeconds <= MAX_TELEPORT_TIME_S;
    }

    private double getTimeDeltaSeconds(TripGpsPoint p1, TripGpsPoint p2) {
        if (p1.getTimestamp() == null || p2.getTimestamp() == null) {
            return 5.0; // Default 5s interval
        }
        return Duration.between(p1.getTimestamp(), p2.getTimestamp()).toMillis() / 1000.0;
    }

    /**
     * Result record for distance ratio validation.
     */
    public record DistanceValidation(double ratio, boolean isValid, boolean isFraudSuspect) {}
}
