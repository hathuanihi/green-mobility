package com.greenmobility.modules.pricing.entity;

import com.greenmobility.modules.drivervehicle.entity.VehicleType;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "fare_configs")
public class FareConfig {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "vehicle_type", nullable = false, length = 30)
    private VehicleType vehicleType;

    @Column(name = "base_fare_vnd", nullable = false, precision = 12, scale = 0)
    private BigDecimal baseFareVnd;

    @Column(name = "base_distance_km", nullable = false, precision = 6, scale = 2)
    private BigDecimal baseDistanceKm = new BigDecimal("2.00");

    @Column(name = "rate_per_km_vnd", nullable = false, precision = 12, scale = 0)
    private BigDecimal ratePerKmVnd;

    @Column(name = "rate_per_minute_vnd", nullable = false, precision = 12, scale = 0)
    private BigDecimal ratePerMinuteVnd = BigDecimal.ZERO;

    @Column(name = "night_surcharge_vnd", nullable = false, precision = 12, scale = 0)
    private BigDecimal nightSurchargeVnd = BigDecimal.ZERO;

    @Column(name = "night_start_hour", nullable = false)
    private Integer nightStartHour = 22;

    @Column(name = "night_end_hour", nullable = false)
    private Integer nightEndHour = 6;

    @Column(name = "peak_multiplier", nullable = false, precision = 4, scale = 2)
    private BigDecimal peakMultiplier = BigDecimal.ONE;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "peak_windows_json", nullable = false, columnDefinition = "jsonb")
    private String peakWindowsJson = "[{\"startHour\":7,\"endHour\":9},{\"startHour\":17,\"endHour\":19}]";

    @Column(name = "min_fare_vnd", nullable = false, precision = 12, scale = 0)
    private BigDecimal minFareVnd = BigDecimal.ZERO;

    @Column(name = "cancel_fee_vnd", nullable = false, precision = 12, scale = 0)
    private BigDecimal cancelFeeVnd = BigDecimal.ZERO;

    @Column(name = "effective_from", nullable = false)
    private Instant effectiveFrom = Instant.now();

    @Column(name = "effective_to")
    private Instant effectiveTo;

    @Column(name = "is_active", nullable = false)
    private Boolean isActive = true;

    @Column(name = "change_reason", nullable = false, columnDefinition = "text")
    private String changeReason;

    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }

    public VehicleType getVehicleType() { return vehicleType; }
    public void setVehicleType(VehicleType vehicleType) { this.vehicleType = vehicleType; }

    public BigDecimal getBaseFareVnd() { return baseFareVnd; }
    public void setBaseFareVnd(BigDecimal baseFareVnd) { this.baseFareVnd = baseFareVnd; }

    public BigDecimal getBaseDistanceKm() { return baseDistanceKm; }
    public void setBaseDistanceKm(BigDecimal baseDistanceKm) { this.baseDistanceKm = baseDistanceKm; }

    public BigDecimal getRatePerKmVnd() { return ratePerKmVnd; }
    public void setRatePerKmVnd(BigDecimal ratePerKmVnd) { this.ratePerKmVnd = ratePerKmVnd; }

    public BigDecimal getRatePerMinuteVnd() { return ratePerMinuteVnd; }
    public void setRatePerMinuteVnd(BigDecimal ratePerMinuteVnd) { this.ratePerMinuteVnd = ratePerMinuteVnd; }

    public BigDecimal getNightSurchargeVnd() { return nightSurchargeVnd; }
    public void setNightSurchargeVnd(BigDecimal nightSurchargeVnd) { this.nightSurchargeVnd = nightSurchargeVnd; }

    public Integer getNightStartHour() { return nightStartHour; }
    public void setNightStartHour(Integer nightStartHour) { this.nightStartHour = nightStartHour; }

    public Integer getNightEndHour() { return nightEndHour; }
    public void setNightEndHour(Integer nightEndHour) { this.nightEndHour = nightEndHour; }

    public BigDecimal getPeakMultiplier() { return peakMultiplier; }
    public void setPeakMultiplier(BigDecimal peakMultiplier) { this.peakMultiplier = peakMultiplier; }

    public String getPeakWindowsJson() { return peakWindowsJson; }
    public void setPeakWindowsJson(String peakWindowsJson) { this.peakWindowsJson = peakWindowsJson; }

    public BigDecimal getMinFareVnd() { return minFareVnd; }
    public void setMinFareVnd(BigDecimal minFareVnd) { this.minFareVnd = minFareVnd; }

    public BigDecimal getCancelFeeVnd() { return cancelFeeVnd; }
    public void setCancelFeeVnd(BigDecimal cancelFeeVnd) { this.cancelFeeVnd = cancelFeeVnd; }

    public Instant getEffectiveFrom() { return effectiveFrom; }
    public void setEffectiveFrom(Instant effectiveFrom) { this.effectiveFrom = effectiveFrom; }

    public Instant getEffectiveTo() { return effectiveTo; }
    public void setEffectiveTo(Instant effectiveTo) { this.effectiveTo = effectiveTo; }

    public Boolean getIsActive() { return isActive; }
    public void setIsActive(Boolean isActive) { this.isActive = isActive; }

    public String getChangeReason() { return changeReason; }
    public void setChangeReason(String changeReason) { this.changeReason = changeReason; }

    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
