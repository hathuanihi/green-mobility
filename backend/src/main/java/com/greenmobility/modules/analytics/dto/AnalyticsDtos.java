package com.greenmobility.modules.analytics.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public final class AnalyticsDtos {

    private AnalyticsDtos() {}

    public record TimeSeriesPointDto(
            String label,
            String dateKey,
            long tripsCount,
            BigDecimal distanceKm,
            BigDecimal co2SavedGrams,
            BigDecimal baselineGasolineGrams,
            BigDecimal evEmittedGrams
    ) {}

    public record VehicleBreakdownDto(
            String vehicleType,
            String vehicleLabel,
            long tripsCount,
            BigDecimal distanceKm,
            BigDecimal co2SavedGrams,
            double sharePercent
    ) {}

    public record PersonalReportDto(
            String period,
            String periodLabel,
            String role,
            LocalDate fromDate,
            LocalDate toDate,
            long totalTrips,
            BigDecimal totalDistanceKm,
            BigDecimal totalCo2SavedGrams,
            BigDecimal totalCo2SavedKg,
            BigDecimal baselineGasolineCo2Grams,
            BigDecimal evEmittedCo2Grams,
            BigDecimal treeAbsorptionDaysEquiv,
            BigDecimal ledBulbHoursEquiv,
            BigDecimal smartphoneChargesEquiv,
            BigDecimal totalPccEarned,
            long totalEcoPointsEarned,
            BigDecimal totalFareVnd,
            BigDecimal previousPeriodCo2SavedGrams,
            double co2GrowthPercent,
            double tripsGrowthPercent,
            List<TimeSeriesPointDto> timeSeries,
            List<VehicleBreakdownDto> vehicleBreakdown
    ) {}

    public record AdminExecutiveOverviewDto(
            String period,
            String periodLabel,
            BigDecimal totalCo2SavedKg,
            BigDecimal totalCo2SavedTons,
            double co2GrowthPercent,
            BigDecimal treeAbsorptionDaysEquiv,
            BigDecimal ledBulbHoursEquiv,
            long totalCompletedTrips,
            long totalRequestedTrips,
            double matchRatePercent,
            double avgMatchTimeSeconds,
            long onlineDriversCount,
            long onlineMotorbikesCount,
            long onlineCars4Count,
            long onlineCars7Count,
            long totalRegisteredVehicles,
            long approvedDriversCount,
            long pendingKycDriversCount,
            BigDecimal totalGmvVnd,
            BigDecimal totalPccIssued,
            long totalEcoPointsIssued,
            BigDecimal activeGridEmissionFactorGco2Kwh,
            String emissionFactorReference
    ) {}

    public record AdminCarbonTrendPointDto(
            String label,
            String dateKey,
            BigDecimal baselineGasolineCo2Kg,
            BigDecimal evEmittedCo2Kg,
            BigDecimal co2SavedKg,
            long tripsCount,
            BigDecimal revenueVnd
    ) {}

    public record FleetDistributionItemDto(
            String vehicleType,
            String label,
            long registeredVehicles,
            long onlineVehicles,
            long completedTrips,
            BigDecimal totalDistanceKm,
            BigDecimal co2SavedKg,
            BigDecimal netCo2SavingPerKm,
            double tripSharePercent
    ) {}

    public record DistrictCarbonStatDto(
            String district,
            double lat,
            double lng,
            long tripsCount,
            BigDecimal totalDistanceKm,
            BigDecimal co2SavedKg,
            double sharePercent
    ) {}
}
