package com.greenmobility.modules.fraud.api;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FraudModuleApi {

    boolean hasBlockingFraudAlert(UUID tripId);

    Optional<String> getBlockingFraudReason(UUID tripId);

    List<String> evaluateTelemetryForFraud(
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
            boolean inActiveTrip);

    default List<FraudAlertSummaryDto> getAlertsForTrip(UUID tripId) {
        return List.of();
    }

    record FraudAlertSummaryDto(
            UUID id,
            String alertType,
            java.math.BigDecimal riskScore,
            String detectionSource,
            java.math.BigDecimal mlAnomalyScore,
            String resolutionStatus,
            String details,
            String featureContributions,
            java.time.Instant createdAt
    ) {}
}
