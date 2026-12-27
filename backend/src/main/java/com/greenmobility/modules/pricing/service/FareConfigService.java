package com.greenmobility.modules.pricing.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.greenmobility.common.exception.PaymentBusinessException;
import com.greenmobility.common.platform.service.AuditLogService;
import com.greenmobility.modules.drivervehicle.entity.VehicleType;
import com.greenmobility.modules.pricing.api.PricingModuleApi;
import com.greenmobility.modules.pricing.dto.PricingDtos;
import com.greenmobility.modules.pricing.entity.FareConfig;
import com.greenmobility.modules.pricing.repository.FareConfigRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class FareConfigService {

    private static final Logger log = LoggerFactory.getLogger(FareConfigService.class);
    private static final long CACHE_TTL_MS = 60_000L;

    private final FareConfigRepository fareConfigRepository;
    private final ObjectMapper objectMapper;
    private final AuditLogService auditLogService;

    private final Map<VehicleType, CacheEntry> cache = new ConcurrentHashMap<>();

    private record CacheEntry(Optional<PricingModuleApi.ActiveFareConfig> value, long expiresAt) {}

    @Autowired
    public FareConfigService(FareConfigRepository fareConfigRepository,
                             ObjectMapper objectMapper,
                             @Autowired(required = false) AuditLogService auditLogService) {
        this.fareConfigRepository = fareConfigRepository;
        this.objectMapper = objectMapper;
        this.auditLogService = auditLogService;
    }

    @Transactional(readOnly = true)
    public Optional<PricingModuleApi.ActiveFareConfig> getActiveConfig(VehicleType vehicleType) {
        if (vehicleType == null) {
            return Optional.empty();
        }
        long now = System.currentTimeMillis();
        CacheEntry entry = cache.get(vehicleType);
        if (entry != null && entry.expiresAt() > now) {
            return entry.value();
        }
        Optional<PricingModuleApi.ActiveFareConfig> loaded = fareConfigRepository
                .findByVehicleTypeAndIsActiveTrue(vehicleType)
                .map(this::toActiveConfig);
        cache.put(vehicleType, new CacheEntry(loaded, now + CACHE_TTL_MS));
        return loaded;
    }

    @Transactional(readOnly = true)
    public List<PricingDtos.FareConfigDto> listActiveConfigs() {
        return fareConfigRepository.findByIsActiveTrueOrderByVehicleTypeAsc()
                .stream()
                .map(this::toDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<PricingDtos.FareConfigDto> listHistory(VehicleType vehicleType) {
        List<FareConfig> rows = vehicleType != null
                ? fareConfigRepository.findByVehicleTypeOrderByEffectiveFromDesc(vehicleType)
                : fareConfigRepository.findAllByOrderByEffectiveFromDesc();
        return rows.stream().map(this::toDto).toList();
    }

    @Transactional
    public PricingDtos.FareConfigDto updateFareConfig(VehicleType vehicleType,
                                                      PricingDtos.UpdateFareConfigRequest req,
                                                      UUID adminId,
                                                      String adminEmail,
                                                      String ipAddress) {
        if (req.changeReason() == null || req.changeReason().trim().length() < 10) {
            throw new PaymentBusinessException(HttpStatus.BAD_REQUEST, "FARE_CONFIG_INVALID",
                    "Lý do thay đổi biểu giá phải có ít nhất 10 ký tự");
        }
        if (req.peakMultiplier().compareTo(BigDecimal.ONE) < 0 || req.peakMultiplier().compareTo(new BigDecimal("3.00")) > 0) {
            throw new PaymentBusinessException(HttpStatus.BAD_REQUEST, "FARE_CONFIG_INVALID",
                    "Hệ số giờ cao điểm phải nằm trong khoảng [1.00, 3.00]");
        }

        Instant now = Instant.now();
        Optional<FareConfig> prevOpt = fareConfigRepository.findByVehicleTypeAndIsActiveTrue(vehicleType);
        Map<String, Object> beforeSnapshot = prevOpt.map(this::snapshotMap).orElse(null);
        prevOpt.ifPresent(prev -> {
            prev.setIsActive(false);
            prev.setEffectiveTo(now);
            fareConfigRepository.save(prev);
        });

        List<PricingDtos.PeakWindow> windows = (req.peakWindows() != null && !req.peakWindows().isEmpty())
                ? req.peakWindows()
                : List.of(new PricingDtos.PeakWindow(7, 9), new PricingDtos.PeakWindow(17, 19));

        FareConfig next = new FareConfig();
        next.setVehicleType(vehicleType);
        next.setBaseFareVnd(req.baseFareVnd());
        next.setBaseDistanceKm(req.baseDistanceKm());
        next.setRatePerKmVnd(req.ratePerKmVnd());
        next.setRatePerMinuteVnd(req.ratePerMinuteVnd() != null ? req.ratePerMinuteVnd() : BigDecimal.ZERO);
        next.setNightSurchargeVnd(req.nightSurchargeVnd());
        next.setNightStartHour(req.nightStartHour() != null ? req.nightStartHour() : 22);
        next.setNightEndHour(req.nightEndHour() != null ? req.nightEndHour() : 6);
        next.setPeakMultiplier(req.peakMultiplier());
        next.setPeakWindowsJson(serializeWindows(windows));
        next.setMinFareVnd(req.minFareVnd() != null ? req.minFareVnd() : req.baseFareVnd());
        next.setCancelFeeVnd(req.cancelFeeVnd() != null ? req.cancelFeeVnd() : BigDecimal.ZERO);
        next.setEffectiveFrom(now);
        next.setIsActive(true);
        next.setChangeReason(req.changeReason().trim());
        next.setCreatedBy(adminId);

        FareConfig saved = fareConfigRepository.save(next);
        cache.remove(vehicleType);

        if (auditLogService != null) {
            auditLogService.record(adminId, adminEmail, "FARE_CONFIG_UPDATED",
                    "FareConfig", saved.getId().toString(),
                    beforeSnapshot, snapshotMap(saved), ipAddress);
        }

        log.info("Updated fare_config version for {}: base={}, perKm={}, peak={}x, by={}",
                vehicleType, saved.getBaseFareVnd(), saved.getRatePerKmVnd(), saved.getPeakMultiplier(), adminEmail);
        return toDto(saved);
    }

    public void evictCache(VehicleType vehicleType) {
        if (vehicleType != null) {
            cache.remove(vehicleType);
        } else {
            cache.clear();
        }
    }

    private PricingModuleApi.ActiveFareConfig toActiveConfig(FareConfig f) {
        return new PricingModuleApi.ActiveFareConfig(
                f.getVehicleType(),
                f.getBaseFareVnd(),
                f.getBaseDistanceKm().doubleValue(),
                f.getRatePerKmVnd(),
                f.getRatePerMinuteVnd(),
                f.getNightSurchargeVnd(),
                f.getNightStartHour(),
                f.getNightEndHour(),
                f.getPeakMultiplier(),
                parseWindows(f.getPeakWindowsJson()),
                f.getMinFareVnd()
        );
    }

    private PricingDtos.FareConfigDto toDto(FareConfig f) {
        return new PricingDtos.FareConfigDto(
                f.getId(),
                f.getVehicleType(),
                f.getBaseFareVnd(),
                f.getBaseDistanceKm(),
                f.getRatePerKmVnd(),
                f.getRatePerMinuteVnd(),
                f.getNightSurchargeVnd(),
                f.getNightStartHour(),
                f.getNightEndHour(),
                f.getPeakMultiplier(),
                parseWindows(f.getPeakWindowsJson()),
                f.getMinFareVnd(),
                f.getCancelFeeVnd(),
                f.getEffectiveFrom(),
                f.getEffectiveTo(),
                Boolean.TRUE.equals(f.getIsActive()),
                f.getChangeReason(),
                f.getCreatedBy(),
                f.getCreatedAt()
        );
    }

    private Map<String, Object> snapshotMap(FareConfig f) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("vehicleType", f.getVehicleType().name());
        m.put("baseFareVnd", f.getBaseFareVnd());
        m.put("ratePerKmVnd", f.getRatePerKmVnd());
        m.put("nightSurchargeVnd", f.getNightSurchargeVnd());
        m.put("peakMultiplier", f.getPeakMultiplier());
        m.put("changeReason", f.getChangeReason());
        return m;
    }

    private List<PricingDtos.PeakWindow> parseWindows(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    private String serializeWindows(List<PricingDtos.PeakWindow> windows) {
        try {
            return objectMapper.writeValueAsString(windows);
        } catch (Exception e) {
            return "[{\"startHour\":7,\"endHour\":9},{\"startHour\":17,\"endHour\":19}]";
        }
    }
}
