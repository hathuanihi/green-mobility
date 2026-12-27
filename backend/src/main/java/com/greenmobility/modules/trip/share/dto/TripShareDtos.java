package com.greenmobility.modules.trip.share.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class TripShareDtos {

    private TripShareDtos() {}

    public record ShareLinkResponse(
            UUID tripId,
            String shareToken,
            String sharePath,
            Instant expiresAt,
            int accessCount
    ) {}

    /**
     * Publicly visible live trip snapshot with STRICT PII masking:
     * NO phone number, NO email, NO CCCD, NO full license plate.
     */
    public record PublicTripShareViewDto(
            String tripCode,
            String status,
            String vehicleType,
            String vehicleModel,
            String maskedPlate,
            String driverDisplayName,
            Double driverRating,
            String pickupArea,
            String dropoffArea,
            double pickupLat,
            double pickupLng,
            double dropoffLat,
            double dropoffLng,
            Double driverLat,
            Double driverLng,
            Integer etaSeconds,
            String routePolyline,
            BigDecimal estimatedCo2SavedGrams,
            Instant expiresAt
    ) {}
}
