package com.greenmobility.modules.pricing.dto;

import com.greenmobility.modules.drivervehicle.entity.VehicleType;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class PricingDtos {

    private PricingDtos() {}

    public record PeakWindow(
            @Min(0) @Max(23) int startHour,
            @Min(0) @Max(24) int endHour
    ) {}

    public record FareConfigDto(
            UUID id,
            VehicleType vehicleType,
            BigDecimal baseFareVnd,
            BigDecimal baseDistanceKm,
            BigDecimal ratePerKmVnd,
            BigDecimal ratePerMinuteVnd,
            BigDecimal nightSurchargeVnd,
            int nightStartHour,
            int nightEndHour,
            BigDecimal peakMultiplier,
            List<PeakWindow> peakWindows,
            BigDecimal minFareVnd,
            BigDecimal cancelFeeVnd,
            Instant effectiveFrom,
            Instant effectiveTo,
            boolean isActive,
            String changeReason,
            UUID createdBy,
            Instant createdAt
    ) {}

    public record UpdateFareConfigRequest(
            @NotNull @DecimalMin("0") BigDecimal baseFareVnd,
            @NotNull @DecimalMin("0") BigDecimal baseDistanceKm,
            @NotNull @DecimalMin("0") BigDecimal ratePerKmVnd,
            @DecimalMin("0") BigDecimal ratePerMinuteVnd,
            @NotNull @DecimalMin("0") BigDecimal nightSurchargeVnd,
            @Min(0) @Max(23) Integer nightStartHour,
            @Min(0) @Max(23) Integer nightEndHour,
            @NotNull @DecimalMin("1.00") @DecimalMax("3.00") BigDecimal peakMultiplier,
            List<PeakWindow> peakWindows,
            @DecimalMin("0") BigDecimal minFareVnd,
            @DecimalMin("0") BigDecimal cancelFeeVnd,
            @NotBlank(message = "Lý do thay đổi biểu giá là bắt buộc")
            @Size(min = 10, message = "Lý do thay đổi phải có ít nhất 10 ký tự")
            String changeReason
    ) {}

    public record PromoCampaignDto(
            UUID id,
            String code,
            String title,
            String description,
            String discountType,
            BigDecimal discountValue,
            BigDecimal maxDiscountVnd,
            BigDecimal minFareVnd,
            List<String> applicableVehicleTypes,
            int maxTotalUses,
            int usedCount,
            int maxUsesPerUser,
            Instant startsAt,
            Instant endsAt,
            boolean isActive,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public record PublicPromoDto(
            String code,
            String title,
            String description,
            String discountType,
            BigDecimal discountValue,
            BigDecimal maxDiscountVnd,
            BigDecimal minFareVnd,
            List<String> applicableVehicleTypes,
            int remainingUses,
            Instant endsAt
    ) {}

    public record CreatePromoCampaignRequest(
            @NotBlank @Size(min = 3, max = 40) @Pattern(regexp = "^[A-Za-z0-9_-]+$", message = "Mã chỉ gồm chữ, số, gạch dưới hoặc gạch ngang")
            String code,
            @NotBlank @Size(max = 150) String title,
            String description,
            @NotBlank @Pattern(regexp = "PERCENT|FIXED_VND") String discountType,
            @NotNull @DecimalMin("0.01") BigDecimal discountValue,
            @DecimalMin("0") BigDecimal maxDiscountVnd,
            @DecimalMin("0") BigDecimal minFareVnd,
            List<String> applicableVehicleTypes,
            @NotNull @Min(1) Integer maxTotalUses,
            @Min(1) Integer maxUsesPerUser,
            @NotNull Instant startsAt,
            @NotNull Instant endsAt
    ) {}

    public record UpdatePromoCampaignRequest(
            @NotBlank @Size(max = 150) String title,
            String description,
            @DecimalMin("0") BigDecimal maxDiscountVnd,
            @DecimalMin("0") BigDecimal minFareVnd,
            List<String> applicableVehicleTypes,
            @NotNull @Min(1) Integer maxTotalUses,
            @Min(1) Integer maxUsesPerUser,
            @NotNull Instant startsAt,
            @NotNull Instant endsAt
    ) {}
}
