package com.greenmobility.modules.trip.service;

import com.greenmobility.common.util.GeoProjectionUtil;
import com.greenmobility.modules.trip.config.TrackingFilterProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Real-time 2D GPS Kalman Filter (decoupled constant-velocity model with adaptive fading).
 * Smooths jagged GPS noise while avoiding longitudinal lag on moving vehicles, suppresses
 * stationary drift when stopped, and persists per-trip state in Redis with TTL.
 */
@Service
public class GpsKalmanFilterService {

    private static final Logger log = LoggerFactory.getLogger(GpsKalmanFilterService.class);

    public static final String KALMAN_KEY_PREFIX = "trip:kalman:";
    private static final double DEFAULT_COV_VEL = 25.0;
    private static final double INITIAL_COV_VEL = 100.0;
    private static final double MAX_SPEED_MS = 45.0; // 162 km/h clamp

    private final StringRedisTemplate redisTemplate;
    private final TrackingFilterProperties properties;

    public record KalmanState(
            double lat,
            double lng,
            double variance,
            double vNorthMs,
            double vEastMs,
            double covPosVel,
            double covVel,
            long timestampMs,
            String phase
    ) {}

    public record KalmanResult(
            double lat,
            double lng,
            double variance,
            boolean stationaryHeld,
            boolean stateReset
    ) {}

    public GpsKalmanFilterService(StringRedisTemplate redisTemplate) {
        this(redisTemplate, new TrackingFilterProperties());
    }

    @Autowired
    public GpsKalmanFilterService(StringRedisTemplate redisTemplate,
                                  TrackingFilterProperties properties) {
        this.redisTemplate = redisTemplate;
        this.properties = properties != null ? properties : new TrackingFilterProperties();
    }

    /**
     * Load the persisted Kalman state for a trip from Redis.
     */
    public Optional<KalmanState> getState(UUID tripId) {
        if (tripId == null || redisTemplate == null) {
            return Optional.empty();
        }
        try {
            Map<Object, Object> raw = redisTemplate.opsForHash().entries(KALMAN_KEY_PREFIX + tripId);
            if (raw == null || raw.isEmpty()) {
                return Optional.empty();
            }

            Double lat = parseDouble(raw.get("lat"));
            Double lng = parseDouble(raw.get("lng"));
            Double variance = parseDouble(raw.get("variance"));
            Long timestampMs = parseLong(raw.get("timestampMs"));
            Object phaseObj = raw.get("phase");
            String phase = phaseObj != null ? phaseObj.toString() : null;

            if (lat == null || lng == null || variance == null || timestampMs == null) {
                return Optional.empty();
            }

            double vNorthMs = parseDoubleOrDefault(raw.get("vNorthMs"), 0.0);
            double vEastMs = parseDoubleOrDefault(raw.get("vEastMs"), 0.0);
            double covPosVel = parseDoubleOrDefault(raw.get("covPosVel"), 0.0);
            double covVel = parseDoubleOrDefault(raw.get("covVel"), DEFAULT_COV_VEL);

            return Optional.of(new KalmanState(
                    lat, lng, variance, vNorthMs, vEastMs, covPosVel, covVel, timestampMs, phase
            ));
        } catch (Exception e) {
            log.warn("Failed to read Kalman state from Redis for trip {}: {}", tripId, e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Delete the persisted Kalman state for a trip.
     */
    public void resetState(UUID tripId) {
        if (tripId == null || redisTemplate == null) {
            return;
        }
        try {
            redisTemplate.delete(KALMAN_KEY_PREFIX + tripId);
        } catch (Exception e) {
            log.warn("Failed to delete Kalman state for trip {}: {}", tripId, e.getMessage());
        }
    }

    /**
     * Filter a raw GPS coordinate using the trip's Kalman filter state stored in Redis.
     */
    public KalmanResult filter(UUID tripId,
                               String phase,
                               double rawLat,
                               double rawLng,
                               Double accuracyM,
                               Double speedKmh,
                               long timestampMs) {
        TrackingFilterProperties.Kalman cfg = properties.getKalman();
        if (!cfg.isEnabled() || tripId == null) {
            return new KalmanResult(rawLat, rawLng, 0.0, false, false);
        }

        double effectiveAccuracy = (accuracyM != null && Double.isFinite(accuracyM) && accuracyM > 0.0)
                ? Math.max(cfg.getMinAccuracyM(), accuracyM)
                : cfg.getDefaultAccuracyM();
        double r = effectiveAccuracy * effectiveAccuracy;

        KalmanState prevState = getState(tripId).orElse(null);
        long maxTimeGapMs = (long) (cfg.getMaxTimeGapS() * 1000.0);

        boolean shouldReset = prevState == null
                || (phase != null && !phase.equals(prevState.phase()))
                || !Double.isFinite(prevState.variance())
                || prevState.variance() <= 0.0
                || (timestampMs - prevState.timestampMs()) > maxTimeGapMs;

        if (shouldReset) {
            KalmanState initial = new KalmanState(
                    rawLat, rawLng, r, 0.0, 0.0, 0.0, INITIAL_COV_VEL, timestampMs, phase
            );
            saveState(tripId, initial, cfg.getStateTtlHours());
            return new KalmanResult(rawLat, rawLng, r, false, true);
        }

        // Guard against out-of-order delayed packets
        if (timestampMs < prevState.timestampMs()) {
            long lagMs = prevState.timestampMs() - timestampMs;
            if (lagMs <= maxTimeGapMs) {
                return new KalmanResult(prevState.lat(), prevState.lng(), prevState.variance(), false, false);
            }
            KalmanState reInit = new KalmanState(
                    rawLat, rawLng, r, 0.0, 0.0, 0.0, INITIAL_COV_VEL, timestampMs, phase
            );
            saveState(tripId, reInit, cfg.getStateTtlHours());
            return new KalmanResult(rawLat, rawLng, r, false, true);
        }

        double dtSeconds = (timestampMs - prevState.timestampMs()) / 1000.0;

        // Stationary drift suppression
        double distFromPrevM = GeoProjectionUtil.haversineMeters(
                prevState.lat(), prevState.lng(), rawLat, rawLng
        );
        boolean isLowSpeed = (speedKmh != null && speedKmh < cfg.getStationarySpeedKmh())
                || (speedKmh == null && dtSeconds > 0.0
                    && ((distFromPrevM / dtSeconds) * 3.6) < cfg.getStationarySpeedKmh());

        if (isLowSpeed && distFromPrevM < cfg.getStationaryDriftM()) {
            double newVariance = Math.min(prevState.variance(), r);
            KalmanState held = new KalmanState(
                    prevState.lat(), prevState.lng(), newVariance,
                    0.0, 0.0, 0.0, prevState.covVel(),
                    timestampMs, phase
            );
            saveState(tripId, held, cfg.getStateTtlHours());
            return new KalmanResult(prevState.lat(), prevState.lng(), newVariance, true, false);
        }

        // 2D decoupled Constant-Velocity Adaptive Kalman Predict + Update
        double metersPerDegLat = GeoProjectionUtil.EARTH_RADIUS_METERS * Math.toRadians(1.0);
        double metersPerDegLng = Math.max(1.0, metersPerDegLat * Math.cos(Math.toRadians(prevState.lat())));

        double predLat = prevState.lat() + (prevState.vNorthMs() * dtSeconds) / metersPerDegLat;
        double predLng = prevState.lng() + (prevState.vEastMs() * dtSeconds) / metersPerDegLng;

        double speedFactor = (speedKmh != null && speedKmh > 40.0)
                ? (1.0 + (speedKmh - 40.0) / 80.0)
                : 1.0;
        double accelSigma = Math.max(0.1, (cfg.getProcessNoiseQ() / 3.0) * speedFactor);
        double qVar = accelSigma * accelSigma;

        double dt2 = dtSeconds * dtSeconds;
        double dt3 = dt2 * dtSeconds;
        double dt4 = dt2 * dt2;

        double p00 = prevState.variance()
                + 2.0 * dtSeconds * prevState.covPosVel()
                + dt2 * prevState.covVel()
                + qVar * (dt4 / 4.0);
        double p01 = prevState.covPosVel()
                + dtSeconds * prevState.covVel()
                + qVar * (dt3 / 2.0);
        double p11 = prevState.covVel() + qVar * dt2;

        double yNorth = (rawLat - predLat) * metersPerDegLat;
        double yEast = (rawLng - predLng) * metersPerDegLng;
        double s = p00 + r;

        // Adaptive fading for genuine sharp turns / rapid maneuvers
        double residualSq = yNorth * yNorth + yEast * yEast;
        if (s > 0.0 && residualSq > 9.0 * s) {
            double fade = Math.min(4.0, residualSq / (9.0 * s));
            p00 *= fade;
            p01 *= fade;
            p11 *= fade;
            s = p00 + r;
        }

        double k0 = p00 / s;
        double k1 = p01 / s;

        double newLat = predLat + (k0 * yNorth) / metersPerDegLat;
        double newLng = predLng + (k0 * yEast) / metersPerDegLng;
        double newVNorth = prevState.vNorthMs() + k1 * yNorth;
        double newVEast = prevState.vEastMs() + k1 * yEast;

        // Clamp velocity magnitude <= 45 m/s (162 km/h)
        double velMag = Math.hypot(newVNorth, newVEast);
        if (velMag > MAX_SPEED_MS) {
            double scale = MAX_SPEED_MS / velMag;
            newVNorth *= scale;
            newVEast *= scale;
        }
        if (speedKmh != null && speedKmh < cfg.getStationarySpeedKmh()) {
            newVNorth *= 0.25;
            newVEast *= 0.25;
        }

        double newP00 = Math.max(0.25, (1.0 - k0) * p00);
        double newP01 = (1.0 - k0) * p01;
        double newP11 = Math.max(0.01, p11 - k1 * p01);

        KalmanState updated = new KalmanState(
                newLat, newLng, newP00, newVNorth, newVEast, newP01, newP11, timestampMs, phase
        );
        saveState(tripId, updated, cfg.getStateTtlHours());

        return new KalmanResult(newLat, newLng, newP00, false, false);
    }

    private void saveState(UUID tripId, KalmanState state, long ttlHours) {
        if (tripId == null || redisTemplate == null) {
            return;
        }
        try {
            String key = KALMAN_KEY_PREFIX + tripId;
            Map<String, String> fields = new HashMap<>(10);
            fields.put("lat", Double.toString(state.lat()));
            fields.put("lng", Double.toString(state.lng()));
            fields.put("variance", Double.toString(state.variance()));
            fields.put("vNorthMs", Double.toString(state.vNorthMs()));
            fields.put("vEastMs", Double.toString(state.vEastMs()));
            fields.put("covPosVel", Double.toString(state.covPosVel()));
            fields.put("covVel", Double.toString(state.covVel()));
            fields.put("timestampMs", Long.toString(state.timestampMs()));
            fields.put("phase", state.phase() != null ? state.phase() : "");

            redisTemplate.opsForHash().putAll(key, fields);
            long effectiveTtl = ttlHours > 0 ? ttlHours : 2L;
            redisTemplate.expire(key, Duration.ofHours(effectiveTtl));
        } catch (Exception e) {
            log.warn("Failed to persist Kalman state to Redis for trip {}: {}", tripId, e.getMessage());
        }
    }

    private static Double parseDouble(Object value) {
        if (value == null) return null;
        try {
            double parsed = Double.parseDouble(value.toString());
            return Double.isFinite(parsed) ? parsed : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static double parseDoubleOrDefault(Object value, double defaultValue) {
        Double parsed = parseDouble(value);
        return parsed != null ? parsed : defaultValue;
    }

    private static Long parseLong(Object value) {
        if (value == null) return null;
        try {
            return Long.parseLong(value.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
