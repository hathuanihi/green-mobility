package com.greenmobility.modules.fraud.api;

import com.greenmobility.modules.fraud.repository.FraudAlertRepository;
import com.greenmobility.modules.fraud.service.FraudDetectionService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class FraudModuleApiImpl implements FraudModuleApi {

    private static final List<String> BLOCKING_STATUSES = List.of("PENDING", "INVESTIGATING", "CONFIRMED_FRAUD_BANNED");

    private final FraudAlertRepository fraudAlertRepository;
    private final FraudDetectionService fraudDetectionService;

    public FraudModuleApiImpl(FraudAlertRepository fraudAlertRepository,
                              FraudDetectionService fraudDetectionService) {
        this.fraudAlertRepository = fraudAlertRepository;
        this.fraudDetectionService = fraudDetectionService;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasBlockingFraudAlert(UUID tripId) {
        if (tripId == null) return false;
        return fraudAlertRepository.existsByTripIdAndResolutionStatusIn(tripId, BLOCKING_STATUSES);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<String> getBlockingFraudReason(UUID tripId) {
        if (!hasBlockingFraudAlert(tripId)) return Optional.empty();
        return Optional.of("Chuyến đi có cảnh báo gian lận đang chờ/xác nhận kiểm tra");
    }

    @Override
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
        return fraudDetectionService.evaluateTelemetryForFraud(
                tripId, driverId, customerId,
                prevLat, prevLng, prevBatteryPercent, prevUpdatedAtMs,
                newLat, newLng, reportedSpeedKmh, newBatteryPercent,
                isMockLocation, inActiveTrip
        );
    }

    @Override
    @Transactional(readOnly = true)
    public List<FraudAlertSummaryDto> getAlertsForTrip(UUID tripId) {
        if (tripId == null) return List.of();
        return fraudAlertRepository.findByTripIdOrderByCreatedAtAsc(tripId).stream()
                .map(a -> new FraudAlertSummaryDto(
                        a.getId(),
                        a.getAlertType(),
                        a.getRiskScore(),
                        a.getDetectionSource() != null ? a.getDetectionSource() : "RULE_ENGINE",
                        a.getMlAnomalyScore(),
                        a.getResolutionStatus(),
                        a.getDetails(),
                        a.getFeatureContributions(),
                        a.getCreatedAt()
                ))
                .toList();
    }
}
