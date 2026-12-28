package com.greenmobility.modules.trip.replay.service;

import com.greenmobility.common.exception.ResourceNotFoundException;
import com.greenmobility.modules.fraud.api.FraudModuleApi;
import com.greenmobility.modules.trip.entity.Trip;
import com.greenmobility.modules.trip.entity.TripGpsPoint;
import com.greenmobility.modules.trip.replay.dto.TripReplayDto;
import com.greenmobility.modules.trip.repository.TripRepository;
import com.greenmobility.modules.trip.service.GpsTelemetryService;
import com.greenmobility.modules.trip.service.RoutingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;

@Service
public class TripReplayService {

    private static final Logger log = LoggerFactory.getLogger(TripReplayService.class);

    private final TripRepository tripRepository;
    private final GpsTelemetryService gpsTelemetryService;
    private final RoutingService routingService;
    private final FraudModuleApi fraudModuleApi;

    @Autowired
    public TripReplayService(TripRepository tripRepository,
                             @Autowired(required = false) GpsTelemetryService gpsTelemetryService,
                             @Autowired(required = false) RoutingService routingService,
                             @Autowired(required = false) FraudModuleApi fraudModuleApi) {
        this.tripRepository = tripRepository;
        this.gpsTelemetryService = gpsTelemetryService;
        this.routingService = routingService;
        this.fraudModuleApi = fraudModuleApi;
    }

    @Transactional(readOnly = true)
    public TripReplayDto.TripReplayResponse getTripReplay(UUID tripId) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chuyến đi: " + tripId));

        List<TripGpsPoint> rawPoints = List.of();
        if (gpsTelemetryService != null) {
            try {
                List<TripGpsPoint> loaded = gpsTelemetryService.getAllPointsByTrip(tripId.toString());
                if (loaded != null) {
                    rawPoints = loaded;
                }
            } catch (Exception e) {
                log.warn("MongoDB GPS telemetry unavailable for replay trip {}: {}", tripId, e.getMessage());
            }
        }

        List<TripReplayDto.ReplayPointDto> replayPoints = rawPoints.stream()
                .map(p -> new TripReplayDto.ReplayPointDto(
                        p.getLat(),
                        p.getLng(),
                        p.getRawLat(),
                        p.getRawLng(),
                        p.getSpeedKmh() != null ? round2(p.getSpeedKmh()) : 0.0,
                        p.getBearing(),
                        p.getAccuracy(),
                        p.getBatteryPercent(),
                        Boolean.TRUE.equals(p.getIsMockLocation()),
                        p.getPhase(),
                        p.getTimestamp()
                ))
                .toList();

        double maxSpeed = 0.0;
        double speedSum = 0.0;
        int mockCount = 0;
        Integer batteryStart = null;
        Integer batteryEnd = null;
        for (TripReplayDto.ReplayPointDto p : replayPoints) {
            maxSpeed = Math.max(maxSpeed, p.speedKmh());
            speedSum += p.speedKmh();
            if (p.isMockLocation()) mockCount++;
            if (p.batteryPercent() != null) {
                if (batteryStart == null) batteryStart = p.batteryPercent();
                batteryEnd = p.batteryPercent();
            }
        }
        double avgSpeed = replayPoints.isEmpty() ? 0.0 : round2(speedSum / replayPoints.size());

        String plannedPolyline = "";
        if (routingService != null && trip.getPickupLat() != null && trip.getDropoffLat() != null) {
            try {
                var route = routingService.calculateRoute(
                        trip.getPickupLat(), trip.getPickupLng(),
                        trip.getDropoffLat(), trip.getDropoffLng(),
                        trip.getVehicleType() != null ? trip.getVehicleType().name() : "ELECTRIC_MOTORBIKE"
                );
                if (route != null && route.polyline() != null) {
                    plannedPolyline = route.polyline();
                }
            } catch (Exception e) {
                log.debug("Could not fetch planned polyline for replay {}: {}", tripId, e.getMessage());
            }
        }

        List<TripReplayDto.ReplayFraudMarkerDto> fraudMarkers = fraudModuleApi != null
                ? fraudModuleApi.getAlertsForTrip(tripId).stream()
                    .map(a -> new TripReplayDto.ReplayFraudMarkerDto(
                            a.id(), a.alertType(), a.detectionSource(),
                            a.riskScore(), a.mlAnomalyScore(),
                            a.resolutionStatus(), a.details(), a.createdAt()
                    ))
                    .toList()
                : List.of();

        double estKm = round2((trip.getEstimatedDistanceM() != null ? trip.getEstimatedDistanceM() : 0) / 1000.0);
        double actKm = round2((trip.getActualDistanceM() != null ? trip.getActualDistanceM()
                : (trip.getEstimatedDistanceM() != null ? trip.getEstimatedDistanceM() : 0)) / 1000.0);

        TripReplayDto.ReplayStatsDto stats = new TripReplayDto.ReplayStatsDto(
                replayPoints.size(),
                !replayPoints.isEmpty(),
                round2(maxSpeed),
                avgSpeed,
                mockCount,
                batteryStart,
                batteryEnd,
                estKm,
                actKm,
                trip.getCo2SavedGrams() != null ? trip.getCo2SavedGrams() : BigDecimal.ZERO
        );

        return new TripReplayDto.TripReplayResponse(
                trip.getId(),
                trip.getTripCode(),
                trip.getStatus() != null ? trip.getStatus().name() : "UNKNOWN",
                trip.getVehicleType() != null ? trip.getVehicleType().name() : "ELECTRIC_MOTORBIKE",
                trip.getPickupAddress(),
                trip.getPickupLat() != null ? trip.getPickupLat() : 10.77653,
                trip.getPickupLng() != null ? trip.getPickupLng() : 106.700981,
                trip.getDropoffAddress(),
                trip.getDropoffLat() != null ? trip.getDropoffLat() : 10.77653,
                trip.getDropoffLng() != null ? trip.getDropoffLng() : 106.700981,
                plannedPolyline,
                trip.getStartedTripAt(),
                trip.getCompletedAt(),
                stats,
                replayPoints,
                fraudMarkers
        );
    }

    private double round2(double v) {
        return BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }
}
