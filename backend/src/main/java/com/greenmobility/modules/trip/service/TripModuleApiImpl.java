package com.greenmobility.modules.trip.service;

import com.greenmobility.modules.drivervehicle.entity.DriverProfile;
import com.greenmobility.modules.drivervehicle.repository.DriverProfileRepository;
import com.greenmobility.modules.trip.api.TripModuleApi;
import com.greenmobility.modules.trip.api.TripSnapshotDto;
import com.greenmobility.modules.trip.entity.PaymentStatus;
import com.greenmobility.modules.trip.entity.Trip;
import com.greenmobility.modules.trip.repository.TripRepository;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

@Service
public class TripModuleApiImpl implements TripModuleApi {

    private final TripRepository tripRepository;
    private final DriverProfileRepository driverProfileRepository;
    private final TripService tripService;

    public TripModuleApiImpl(TripRepository tripRepository,
                             DriverProfileRepository driverProfileRepository,
                             @Lazy TripService tripService) {
        this.tripRepository = tripRepository;
        this.driverProfileRepository = driverProfileRepository;
        this.tripService = tripService;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<TripSnapshotDto> getTrip(UUID tripId) {
        return tripRepository.findById(tripId).map(this::mapToSnapshot);
    }

    @Override
    @Transactional
    public void markPaymentStatus(UUID tripId, PaymentStatus status) {
        tripRepository.findById(tripId).ifPresent(trip -> {
            trip.setPaymentStatus(status);
            tripRepository.save(trip);
        });
    }

    @Override
    @Transactional(readOnly = true)
    public UUID getDriverUserId(UUID driverProfileId) {
        if (driverProfileId == null) return null;
        return driverProfileRepository.findById(driverProfileId)
                .map(DriverProfile::getUserId)
                .orElse(null);
    }

    @Override
    @Transactional
    public void recordTripCarbonImpact(UUID tripId, BigDecimal co2SavedGrams, BigDecimal pccCredits, int ecoPoints) {
        tripRepository.findById(tripId).ifPresent(trip -> {
            trip.setCo2SavedGrams(co2SavedGrams);
            trip.setCarbonCreditsEarned(pccCredits);
            trip.setLoyaltyPointsEarned(ecoPoints);
            tripRepository.save(trip);
        });
    }

    @Override
    @Transactional
    public void startMatchingAfterPrepayment(UUID tripId) {
        tripService.startMatchingAfterPrepayment(tripId);
    }

    private TripSnapshotDto mapToSnapshot(Trip trip) {
        UUID driverUserId = null;
        if (trip.getDriverId() != null) {
            driverUserId = driverProfileRepository.findById(trip.getDriverId())
                    .map(DriverProfile::getUserId)
                    .orElse(null);
        }

        return new TripSnapshotDto(
                trip.getId(),
                trip.getTripCode(),
                trip.getCustomerId(),
                trip.getDriverId(),
                driverUserId,
                trip.getFareAmount(),
                trip.getDiscountAmount() != null ? trip.getDiscountAmount() : BigDecimal.ZERO,
                trip.getFinalAmount(),
                trip.getPaymentMethod() != null ? trip.getPaymentMethod().name() : "CASH",
                trip.getPaymentStatus(),
                trip.getStatus(),
                trip.getVehicleType() != null ? trip.getVehicleType().name() : "ELECTRIC_MOTORBIKE",
                trip.getActualDistanceM(),
                trip.getEstimatedDistanceM(),
                trip.getCompletedAt()
        );
    }
}
