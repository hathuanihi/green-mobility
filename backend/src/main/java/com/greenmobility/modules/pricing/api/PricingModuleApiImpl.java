package com.greenmobility.modules.pricing.api;

import com.greenmobility.modules.drivervehicle.entity.VehicleType;
import com.greenmobility.modules.pricing.dto.PricingDtos;
import com.greenmobility.modules.pricing.service.FareConfigService;
import com.greenmobility.modules.pricing.service.PromoCampaignService;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class PricingModuleApiImpl implements PricingModuleApi {

    private final FareConfigService fareConfigService;
    private final PromoCampaignService promoCampaignService;

    public PricingModuleApiImpl(FareConfigService fareConfigService,
                                PromoCampaignService promoCampaignService) {
        this.fareConfigService = fareConfigService;
        this.promoCampaignService = promoCampaignService;
    }

    @Override
    public Optional<ActiveFareConfig> getActiveFareConfig(VehicleType vehicleType) {
        return fareConfigService.getActiveConfig(vehicleType);
    }

    @Override
    public PromoPreviewDto previewPromo(UUID customerId, String promoCode, VehicleType vehicleType, BigDecimal grossFareVnd) {
        return promoCampaignService.previewPromo(customerId, promoCode, vehicleType, grossFareVnd);
    }

    @Override
    public PromoReservationDto reservePromoForTrip(UUID customerId, UUID tripId, String promoCode, VehicleType vehicleType, BigDecimal grossFareVnd) {
        return promoCampaignService.reservePromoForTrip(customerId, tripId, promoCode, vehicleType, grossFareVnd);
    }

    @Override
    public void markPromoUsedForTrip(UUID tripId) {
        promoCampaignService.markPromoUsedForTrip(tripId);
    }

    @Override
    public void releasePromoForCancelledTrip(UUID tripId) {
        promoCampaignService.releasePromoForCancelledTrip(tripId);
    }

    @Override
    public List<PricingDtos.FareConfigDto> getActiveFareConfigsSummary() {
        return fareConfigService.listActiveConfigs();
    }

    @Override
    public List<PricingDtos.PromoCampaignDto> getActivePromosSummary() {
        return promoCampaignService.listActiveCampaigns();
    }
}
