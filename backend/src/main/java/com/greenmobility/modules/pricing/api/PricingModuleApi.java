package com.greenmobility.modules.pricing.api;

import com.greenmobility.modules.drivervehicle.entity.VehicleType;
import com.greenmobility.modules.pricing.dto.PricingDtos;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PricingModuleApi {

    Optional<ActiveFareConfig> getActiveFareConfig(VehicleType vehicleType);

    PromoPreviewDto previewPromo(UUID customerId, String promoCode, VehicleType vehicleType, BigDecimal grossFareVnd);

    PromoReservationDto reservePromoForTrip(UUID customerId, UUID tripId, String promoCode, VehicleType vehicleType, BigDecimal grossFareVnd);

    void markPromoUsedForTrip(UUID tripId);

    void releasePromoForCancelledTrip(UUID tripId);

    List<PricingDtos.FareConfigDto> getActiveFareConfigsSummary();

    List<PricingDtos.PromoCampaignDto> getActivePromosSummary();

    record ActiveFareConfig(
            VehicleType vehicleType,
            BigDecimal baseFareVnd,
            double baseDistanceKm,
            BigDecimal ratePerKmVnd,
            BigDecimal ratePerMinuteVnd,
            BigDecimal nightSurchargeVnd,
            int nightStartHour,
            int nightEndHour,
            BigDecimal peakMultiplier,
            List<PricingDtos.PeakWindow> peakWindows,
            BigDecimal minFareVnd
    ) {}

    record PromoPreviewDto(
            UUID campaignId,
            String promoCode,
            String title,
            BigDecimal grossFareVnd,
            BigDecimal discountAmountVnd,
            BigDecimal finalFareVnd
    ) {}

    record PromoReservationDto(
            UUID campaignId,
            String promoCode,
            String title,
            BigDecimal discountAmountVnd,
            BigDecimal finalFareVnd
    ) {}
}
