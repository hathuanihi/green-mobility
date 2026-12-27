package com.greenmobility.modules.fraud.ml.service;

import com.greenmobility.modules.fraud.ml.model.TripFeatureVector;
import com.greenmobility.modules.trip.api.TripSnapshotDto;
import com.greenmobility.modules.trip.entity.TripGpsPoint;
import com.greenmobility.modules.trip.service.GpsTelemetryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Extracts the 8-dimensional behavioral/kinematic vector from Trip metadata,
 * MongoDB GPS telemetry traces, and 24-hour customer-driver pair repeat count.
 */
@Service
public class TripFeatureExtractor {

    private static final Logger log = LoggerFactory.getLogger(TripFeatureExtractor.class);

    private final GpsTelemetryService gpsTelemetryService;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    public TripFeatureExtractor(@Autowired(required = false) GpsTelemetryService gpsTelemetryService,
                                @Autowired(required = false) JdbcTemplate jdbcTemplate) {
        this.gpsTelemetryService = gpsTelemetryService;
        this.jdbcTemplate = jdbcTemplate;
    }

    public TripFeatureVector extract(TripSnapshotDto trip,
                                     Integer actualDurationSeconds,
                                     Integer estimatedDurationSeconds) {
        double actualDistM = trip.actualDistanceM() != null && trip.actualDistanceM() > 0
                ? trip.actualDistanceM()
                : (trip.estimatedDistanceM() != null ? trip.estimatedDistanceM() : 1000.0);
        double estDistM = trip.estimatedDistanceM() != null && trip.estimatedDistanceM() > 0
                ? trip.estimatedDistanceM()
                : actualDistM;

        double actualDurS = actualDurationSeconds != null && actualDurationSeconds > 0
                ? actualDurationSeconds
                : Math.max(60.0, actualDistM / 8.0);
        double estDurS = estimatedDurationSeconds != null && estimatedDurationSeconds > 0
                ? estimatedDurationSeconds
                : actualDurS;

        double avgSpeedKmh = (actualDistM / 1000.0) / Math.max(actualDurS / 3600.0, 0.01);
        double distanceRatio = actualDistM / Math.max(estDistM, 100.0);
        double durationRatio = actualDurS / Math.max(estDurS, 60.0);

        double maxAccelMs2 = 0.0;
        double bearingVariance = 0.0;
        double mockFlag = 0.0;
        double batteryDrainRatio = 1.0;

        if (gpsTelemetryService != null && trip.id() != null) {
            try {
                List<TripGpsPoint> points = gpsTelemetryService.getAllPointsByTrip(trip.id().toString());
                if (points != null && points.size() >= 2) {
                    TelemetryStats stats = computeTelemetryStats(points, actualDistM);
                    maxAccelMs2 = stats.maxAccelMs2();
                    bearingVariance = stats.bearingVariance();
                    mockFlag = stats.mockDetected() ? 1.0 : 0.0;
                    batteryDrainRatio = stats.batteryDrainRatio();
                    if (stats.avgSpeedKmh() > 0) {
                        avgSpeedKmh = stats.avgSpeedKmh();
                    }
                }
            } catch (Exception e) {
                log.debug("Could not load GPS telemetry for trip {}: {}", trip.id(), e.getMessage());
            }
        }

        double pairRepeats = countPairRepeats24h(trip.customerId(), trip.driverId(), trip.completedAt());

        return new TripFeatureVector(
                clamp(avgSpeedKmh, 0, 300),
                clamp(maxAccelMs2, 0, 50),
                clamp(bearingVariance, 0, 1),
                mockFlag,
                clamp(distanceRatio, 0, 10),
                clamp(durationRatio, 0, 10),
                clamp(batteryDrainRatio, 0, 5),
                clamp(pairRepeats, 0, 50)
        );
    }

    public int countPairRepeats24h(UUID customerId, UUID driverId, Instant referenceTime) {
        if (jdbcTemplate == null || customerId == null || driverId == null) {
            return 1;
        }
        Instant ref = referenceTime != null ? referenceTime : Instant.now();
        Instant cutoff = ref.minus(Duration.ofHours(24));
        try {
            Integer count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM trips WHERE customer_id = ? AND driver_id = ? " +
                            "AND status = 'COMPLETED' AND completed_at >= ?",
                    Integer.class, customerId, driverId, Timestamp.from(cutoff)
            );
            return count != null ? count : 1;
        } catch (Exception e) {
            log.debug("Failed to query 24h pair repeats: {}", e.getMessage());
            return 1;
        }
    }

    private record TelemetryStats(double avgSpeedKmh, double maxAccelMs2,
                                  double bearingVariance, boolean mockDetected, double batteryDrainRatio) {}

    private TelemetryStats computeTelemetryStats(List<TripGpsPoint> points, double actualDistM) {
        double maxAccel = 0.0;
        double speedSum = 0.0;
        int speedCount = 0;
        boolean mock = false;
        double sinSum = 0.0, cosSum = 0.0;
        int bearingCount = 0;
        Integer firstBattery = null, lastBattery = null;

        TripGpsPoint prev = null;
        for (TripGpsPoint p : points) {
            if (Boolean.TRUE.equals(p.getIsMockLocation())) {
                mock = true;
            }
            if (p.getSpeedKmh() != null) {
                speedSum += p.getSpeedKmh();
                speedCount++;
            }
            if (p.getBearing() != null) {
                double rad = Math.toRadians(p.getBearing());
                sinSum += Math.sin(rad);
                cosSum += Math.cos(rad);
                bearingCount++;
            }
            if (p.getBatteryPercent() != null) {
                if (firstBattery == null) firstBattery = p.getBatteryPercent();
                lastBattery = p.getBatteryPercent();
            }
            if (prev != null && prev.getTimestamp() != null && p.getTimestamp() != null) {
                double dt = Math.max(0.5, Duration.between(prev.getTimestamp(), p.getTimestamp()).toMillis() / 1000.0);
                double v1 = (prev.getSpeedKmh() != null ? prev.getSpeedKmh() : 0.0) / 3.6;
                double v2 = (p.getSpeedKmh() != null ? p.getSpeedKmh() : 0.0) / 3.6;
                maxAccel = Math.max(maxAccel, Math.abs(v2 - v1) / dt);
            }
            prev = p;
        }

        double avgSpeed = speedCount > 0 ? speedSum / speedCount : 0.0;
        // Circular variance = 1 - R (0 = perfectly straight, 1 = completely random directions)
        double bearingVar = 0.0;
        if (bearingCount > 1) {
            double r = Math.hypot(sinSum, cosSum) / bearingCount;
            bearingVar = Math.max(0.0, Math.min(1.0, 1.0 - r));
        }

        double drainRatio = 1.0;
        if (firstBattery != null && lastBattery != null) {
            double actualDrop = Math.max(0.0, firstBattery - lastBattery);
            double expectedDrop = Math.max(0.5, (actualDistM / 1000.0) * 0.6); // ~0.6% battery per km rough baseline
            drainRatio = actualDrop / expectedDrop;
        }
        return new TelemetryStats(avgSpeed, maxAccel, bearingVar, mock, drainRatio);
    }

    private double clamp(double v, double lo, double hi) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return lo;
        return Math.max(lo, Math.min(hi, v));
    }
}
