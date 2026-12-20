package com.greenmobility.common.util;

import java.util.List;

/**
 * Shared geodesic calculation and polyline segment projection utilities.
 * Uses a local tangent plane approximation centered at the query point for fast
 * (< 1 ms) perpendicular projection, then computes exact Haversine distance to
 * the winning projected point.
 */
public final class GeoProjectionUtil {

    public static final double EARTH_RADIUS_METERS = 6_371_000.0;

    private GeoProjectionUtil() {}

    public record ProjectionResult(
            double projectedLat,
            double projectedLng,
            double distanceMeters,
            int segmentIndex,
            Double segmentBearing
    ) {}

    /**
     * Calculate great-circle distance in meters using the Haversine formula.
     */
    public static double haversineMeters(double lat1, double lng1, double lat2, double lng2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);

        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);

        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return EARTH_RADIUS_METERS * c;
    }

    /**
     * Calculate spherical forward azimuth (bearing) from point 1 to point 2 in degrees [0, 360).
     */
    public static double calculateBearing(double lat1, double lng1, double lat2, double lng2) {
        double dLng = Math.toRadians(lng2 - lng1);
        double phi1 = Math.toRadians(lat1);
        double phi2 = Math.toRadians(lat2);

        double y = Math.sin(dLng) * Math.cos(phi2);
        double x = Math.cos(phi1) * Math.sin(phi2)
                - Math.sin(phi1) * Math.cos(phi2) * Math.cos(dLng);

        return (Math.toDegrees(Math.atan2(y, x)) + 360.0) % 360.0;
    }

    /**
     * Compute the smallest unsigned angular difference between two bearings in degrees [0, 180].
     */
    public static double angularDifference(double bearing1, double bearing2) {
        double diff = Math.abs(bearing1 - bearing2) % 360.0;
        return diff > 180.0 ? 360.0 - diff : diff;
    }

    /**
     * Project a GPS coordinate orthogonally onto the nearest segment of a polyline.
     * For near-ties (< 1.0 m) when {@code preferredBearing} is provided, prefers the segment
     * most closely aligned with the vehicle's current heading.
     *
     * @return nearest projection result, or {@code null} if {@code points} is null or empty
     */
    public static ProjectionResult projectOntoPolyline(double lat, double lng,
                                                       Double preferredBearing,
                                                       List<PolylineUtil.LatLngPoint> points) {
        if (points == null || points.isEmpty()) {
            return null;
        }

        if (points.size() == 1) {
            PolylineUtil.LatLngPoint only = points.get(0);
            double distM = haversineMeters(lat, lng, only.lat(), only.lng());
            return new ProjectionResult(only.lat(), only.lng(), distM, 0, preferredBearing);
        }

        double metersPerDegLat = EARTH_RADIUS_METERS * Math.toRadians(1.0);
        double metersPerDegLng = Math.max(1.0, metersPerDegLat * Math.cos(Math.toRadians(lat)));

        double bestLocalDistM = Double.MAX_VALUE;
        double bestProjLat = points.get(0).lat();
        double bestProjLng = points.get(0).lng();
        int bestSegmentIndex = 0;
        Double bestSegmentBearing = preferredBearing;
        double bestAngleDiff = Double.MAX_VALUE;

        for (int i = 0; i < points.size() - 1; i++) {
            PolylineUtil.LatLngPoint a = points.get(i);
            PolylineUtil.LatLngPoint b = points.get(i + 1);

            double ax = (a.lng() - lng) * metersPerDegLng;
            double ay = (a.lat() - lat) * metersPerDegLat;
            double bx = (b.lng() - lng) * metersPerDegLng;
            double by = (b.lat() - lat) * metersPerDegLat;

            double dx = bx - ax;
            double dy = by - ay;
            double lenSq = dx * dx + dy * dy;

            double t = (lenSq < 1e-9) ? 0.0 : Math.max(0.0, Math.min(1.0, ((-ax) * dx + (-ay) * dy) / lenSq));

            double projLat = a.lat() + t * (b.lat() - a.lat());
            double projLng = a.lng() + t * (b.lng() - a.lng());
            double localDistM = Math.hypot(ax + t * dx, ay + t * dy);

            Double segBearing = lenSq >= 1e-2
                    ? calculateBearing(a.lat(), a.lng(), b.lat(), b.lng())
                    : preferredBearing;

            double angleDiff = (preferredBearing != null && segBearing != null)
                    ? angularDifference(preferredBearing, segBearing)
                    : Double.MAX_VALUE;

            boolean isStrictlyCloser = localDistM < bestLocalDistM - 1.0;
            boolean isNearTie = Math.abs(localDistM - bestLocalDistM) < 1.0;
            boolean isBetterTie = isNearTie && preferredBearing != null && segBearing != null
                    && (angleDiff < bestAngleDiff - 1e-6
                        || (Math.abs(angleDiff - bestAngleDiff) <= 1e-6 && localDistM < bestLocalDistM));
            boolean isCloserWithoutBearingTie = isNearTie
                    && (preferredBearing == null || segBearing == null)
                    && localDistM < bestLocalDistM;

            if (i == 0 || isStrictlyCloser || isBetterTie || isCloserWithoutBearingTie) {
                bestLocalDistM = localDistM;
                bestProjLat = projLat;
                bestProjLng = projLng;
                bestSegmentIndex = i;
                bestSegmentBearing = segBearing;
                bestAngleDiff = angleDiff;
            }
        }

        double exactDistM = haversineMeters(lat, lng, bestProjLat, bestProjLng);
        return new ProjectionResult(bestProjLat, bestProjLng, exactDistM, bestSegmentIndex, bestSegmentBearing);
    }
}
