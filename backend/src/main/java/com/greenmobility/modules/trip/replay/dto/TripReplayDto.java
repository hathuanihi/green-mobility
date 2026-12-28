package com.greenmobility.modules.trip.replay.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class TripReplayDto {

    private TripReplayDto() {}

    public record ReplayPointDto(
            double lat,
            double lng,
            Double rawLat,
            Double rawLng,
            double speedKmh,
            Double bearing,
            Double accuracyM,
            Integer batteryPercent,
            boolean isMockLocation,
            String phase,
            Instant timestamp
    ) {}

    public record ReplayFraudMarkerDto(
            UUID alertId,
            String alertType,
            String detectionSource,
            BigDecimal riskScore,
            BigDecimal mlAnomalyScore,
            String resolutionStatus,
            String details,
            Instant createdAt
    ) {}

    public record ReplayStatsDto(
            int totalPoints,
            boolean hasTelemetry,
            double maxSpeedKmh,
            double avgSpeedKmh,
            int mockPointCount,
            Integer batteryStart,
            Integer batteryEnd,
            double estimatedDistanceKm,
            double actualDistanceKm,
            BigDecimal co2SavedGrams
    ) {}

    public record TripReplayResponse(
            UUID tripId,
            String tripCode,
            String status,
            String vehicleType,
            String pickupAddress,
            double pickupLat,
            double pickupLng,
            String dropoffAddress,
            double dropoffLat,
            double dropoffLng,
            String plannedPolyline,
            Instant startedAt,
            Instant completedAt,
            ReplayStatsDto stats,
            List<ReplayPointDto> points,
            List<ReplayFraudMarkerDto> fraudMarkers
    ) {}
}
