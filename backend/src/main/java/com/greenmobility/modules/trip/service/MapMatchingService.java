package com.greenmobility.modules.trip.service;

import com.greenmobility.common.util.GeoProjectionUtil;
import com.greenmobility.common.util.PolylineUtil;
import com.greenmobility.modules.trip.config.TrackingFilterProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * Internal Polyline Map-Matching (Snap-to-Road) service.
 * Projects filtered GPS coordinates orthogonally onto the nearest segment of the trip's
 * Redis-cached route polyline without making external Goong API calls.
 *
 * Only snaps when distance <= maxSnapDistanceM (default 35 m, strictly below the 100 m
 * reroute deviation threshold) so route-deviation detection in {@link TripEtaService}
 * remains intact.
 */
@Service
public class MapMatchingService {

    private static final Logger log = LoggerFactory.getLogger(MapMatchingService.class);

    private final TripTrackingRedisService tripTrackingRedisService;
    private final TrackingFilterProperties properties;

    public record SnapResult(
            double lat,
            double lng,
            Double bearing,
            boolean snapped,
            double distanceToRouteM,
            int matchedSegmentIndex
    ) {}

    public MapMatchingService(TripTrackingRedisService tripTrackingRedisService) {
        this(tripTrackingRedisService, new TrackingFilterProperties());
    }

    @Autowired
    public MapMatchingService(TripTrackingRedisService tripTrackingRedisService,
                              TrackingFilterProperties properties) {
        this.tripTrackingRedisService = tripTrackingRedisService;
        this.properties = properties != null ? properties : new TrackingFilterProperties();
    }

    /**
     * Snap a coordinate to the trip's active route polyline fetched from Redis.
     */
    public SnapResult snapToRoute(UUID tripId, double lat, double lng, Double inputBearing) {
        if (!properties.getMapMatching().isEnabled() || tripId == null) {
            return unsnapped(lat, lng, inputBearing, Double.POSITIVE_INFINITY);
        }

        String polyline;
        try {
            polyline = tripTrackingRedisService.getRoutePolyline(tripId);
        } catch (Exception e) {
            log.warn("Failed to fetch route polyline for trip {}: {}", tripId, e.getMessage());
            return unsnapped(lat, lng, inputBearing, Double.POSITIVE_INFINITY);
        }

        return snapToPolyline(lat, lng, inputBearing, polyline);
    }

    /**
     * Snap a coordinate to an encoded polyline string.
     */
    public SnapResult snapToPolyline(double lat, double lng, Double inputBearing, String encodedPolyline) {
        if (!properties.getMapMatching().isEnabled()
                || encodedPolyline == null
                || encodedPolyline.isBlank()) {
            return unsnapped(lat, lng, inputBearing, Double.POSITIVE_INFINITY);
        }

        List<PolylineUtil.LatLngPoint> points = PolylineUtil.decode(encodedPolyline);
        if (points.isEmpty()) {
            return unsnapped(lat, lng, inputBearing, Double.POSITIVE_INFINITY);
        }

        GeoProjectionUtil.ProjectionResult proj = GeoProjectionUtil.projectOntoPolyline(
                lat, lng, inputBearing, points
        );
        if (proj == null) {
            return unsnapped(lat, lng, inputBearing, Double.POSITIVE_INFINITY);
        }

        // Defensively keep snap radius strictly below the reroute deviation threshold
        double configuredMax = properties.getMapMatching().getMaxSnapDistanceM();
        double rerouteM = properties.getRerouteDeviationM();
        double effectiveMaxSnapM = (rerouteM > 1.0 && configuredMax >= rerouteM)
                ? Math.min(configuredMax, rerouteM - 1.0)
                : configuredMax;

        if (proj.distanceMeters() <= effectiveMaxSnapM) {
            Double resolvedBearing = proj.segmentBearing() != null ? proj.segmentBearing() : inputBearing;
            return new SnapResult(
                    proj.projectedLat(),
                    proj.projectedLng(),
                    resolvedBearing,
                    true,
                    proj.distanceMeters(),
                    proj.segmentIndex()
            );
        }

        return unsnapped(lat, lng, inputBearing, proj.distanceMeters());
    }

    private static SnapResult unsnapped(double lat, double lng, Double bearing, double distanceM) {
        return new SnapResult(lat, lng, bearing, false, distanceM, -1);
    }
}
