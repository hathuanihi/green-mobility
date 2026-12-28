package com.greenmobility.modules.pricing.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.greenmobility.common.exception.PaymentBusinessException;
import com.greenmobility.common.platform.service.AuditLogService;
import com.greenmobility.modules.drivervehicle.entity.VehicleType;
import com.greenmobility.modules.pricing.api.PricingModuleApi;
import com.greenmobility.modules.pricing.dto.PricingDtos;
import com.greenmobility.modules.pricing.entity.PromoCampaign;
import com.greenmobility.modules.pricing.entity.PromoUsage;
import com.greenmobility.modules.pricing.repository.PromoCampaignRepository;
import com.greenmobility.modules.pricing.repository.PromoUsageRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.*;

@Service
public class PromoCampaignService {

    private static final Logger log = LoggerFactory.getLogger(PromoCampaignService.class);
    private static final List<String> ALL_VEHICLE_TYPES = List.of(
            "ELECTRIC_MOTORBIKE", "ELECTRIC_CAR_4SEAT", "ELECTRIC_CAR_7SEAT"
    );
    private static final List<String> COUNTED_USAGE_STATUSES = List.of("RESERVED", "USED");

    private final PromoCampaignRepository campaignRepository;
    private final PromoUsageRepository usageRepository;
    private final ObjectMapper objectMapper;
    private final AuditLogService auditLogService;

    @Autowired
    public PromoCampaignService(PromoCampaignRepository campaignRepository,
                                PromoUsageRepository usageRepository,
                                ObjectMapper objectMapper,
                                @Autowired(required = false) AuditLogService auditLogService) {
        this.campaignRepository = campaignRepository;
        this.usageRepository = usageRepository;
        this.objectMapper = objectMapper;
        this.auditLogService = auditLogService;
    }

    @Transactional(readOnly = true)
    public List<PricingDtos.PromoCampaignDto> listAllCampaigns() {
        return campaignRepository.findAllByOrderByCreatedAtDesc().stream().map(this::toDto).toList();
    }

    @Transactional(readOnly = true)
    public List<PricingDtos.PromoCampaignDto> listActiveCampaigns() {
        return campaignRepository.findActiveAvailable(Instant.now()).stream().map(this::toDto).toList();
    }

    @Transactional(readOnly = true)
    public List<PricingDtos.PublicPromoDto> listPublicActivePromos(String vehicleType) {
        Instant now = Instant.now();
        return campaignRepository.findActiveAvailable(now).stream()
                .filter(p -> vehicleType == null || vehicleType.isBlank()
                        || parseVehicleTypes(p.getApplicableVehicleTypes()).contains(vehicleType.trim().toUpperCase()))
                .map(p -> new PricingDtos.PublicPromoDto(
                        p.getCode(),
                        p.getTitle(),
                        p.getDescription(),
                        p.getDiscountType(),
                        p.getDiscountValue(),
                        p.getMaxDiscountVnd(),
                        p.getMinFareVnd(),
                        parseVehicleTypes(p.getApplicableVehicleTypes()),
                        Math.max(0, p.getMaxTotalUses() - p.getUsedCount()),
                        p.getEndsAt()
                ))
                .toList();
    }

    @Transactional
    public PricingDtos.PromoCampaignDto createCampaign(PricingDtos.CreatePromoCampaignRequest req,
                                                       UUID adminId, String adminEmail, String ipAddress) {
        String normalizedCode = req.code().trim().toUpperCase(Locale.ROOT);
        if (campaignRepository.findByCodeIgnoreCase(normalizedCode).isPresent()) {
            throw new PaymentBusinessException(HttpStatus.CONFLICT, "PROMO_CODE_EXISTS",
                    "Mã khuyến mãi đã tồn tại: " + normalizedCode);
        }
        if (!req.endsAt().isAfter(req.startsAt())) {
            throw new PaymentBusinessException(HttpStatus.BAD_REQUEST, "PROMO_INVALID",
                    "Thời gian kết thúc phải sau thời gian bắt đầu");
        }
        if ("PERCENT".equalsIgnoreCase(req.discountType()) && req.discountValue().compareTo(new BigDecimal("100")) > 0) {
            throw new PaymentBusinessException(HttpStatus.BAD_REQUEST, "PROMO_INVALID",
                    "Tỷ lệ giảm phần trăm không được vượt quá 100%");
        }

        PromoCampaign c = new PromoCampaign();
        c.setCode(normalizedCode);
        c.setTitle(req.title().trim());
        c.setDescription(req.description());
        c.setDiscountType(req.discountType().toUpperCase(Locale.ROOT));
        c.setDiscountValue(req.discountValue());
        c.setMaxDiscountVnd(req.maxDiscountVnd());
        c.setMinFareVnd(req.minFareVnd() != null ? req.minFareVnd() : BigDecimal.ZERO);
        c.setApplicableVehicleTypes(serializeVehicleTypes(req.applicableVehicleTypes()));
        c.setMaxTotalUses(req.maxTotalUses());
        c.setUsedCount(0);
        c.setMaxUsesPerUser(req.maxUsesPerUser() != null ? req.maxUsesPerUser() : 1);
        c.setStartsAt(req.startsAt());
        c.setEndsAt(req.endsAt());
        c.setIsActive(true);
        c.setCreatedBy(adminId);

        PromoCampaign saved = campaignRepository.save(c);
        recordAudit(adminId, adminEmail, "PROMO_CAMPAIGN_CREATED", saved.getId().toString(), null,
                Map.of("code", saved.getCode(), "discountType", saved.getDiscountType(), "discountValue", saved.getDiscountValue()),
                ipAddress);
        return toDto(saved);
    }

    @Transactional
    public PricingDtos.PromoCampaignDto updateCampaign(UUID id, PricingDtos.UpdatePromoCampaignRequest req,
                                                       UUID adminId, String adminEmail, String ipAddress) {
        PromoCampaign c = campaignRepository.findByIdWithLock(id)
                .orElseThrow(() -> new PaymentBusinessException(HttpStatus.NOT_FOUND, "PROMO_NOT_FOUND",
                        "Không tìm thấy chiến dịch khuyến mãi"));
        if (!req.endsAt().isAfter(req.startsAt())) {
            throw new PaymentBusinessException(HttpStatus.BAD_REQUEST, "PROMO_INVALID",
                    "Thời gian kết thúc phải sau thời gian bắt đầu");
        }
        if (req.maxTotalUses() < c.getUsedCount()) {
            throw new PaymentBusinessException(HttpStatus.BAD_REQUEST, "PROMO_INVALID",
                    "Tổng lượt tối đa không được nhỏ hơn số lượt đã sử dụng (" + c.getUsedCount() + ")");
        }

        c.setTitle(req.title().trim());
        c.setDescription(req.description());
        c.setMaxDiscountVnd(req.maxDiscountVnd());
        c.setMinFareVnd(req.minFareVnd() != null ? req.minFareVnd() : BigDecimal.ZERO);
        c.setApplicableVehicleTypes(serializeVehicleTypes(req.applicableVehicleTypes()));
        c.setMaxTotalUses(req.maxTotalUses());
        c.setMaxUsesPerUser(req.maxUsesPerUser() != null ? req.maxUsesPerUser() : c.getMaxUsesPerUser());
        c.setStartsAt(req.startsAt());
        c.setEndsAt(req.endsAt());
        c.setUpdatedAt(Instant.now());

        PromoCampaign saved = campaignRepository.save(c);
        recordAudit(adminId, adminEmail, "PROMO_CAMPAIGN_UPDATED", saved.getId().toString(), null,
                Map.of("code", saved.getCode(), "maxTotalUses", saved.getMaxTotalUses()), ipAddress);
        return toDto(saved);
    }

    @Transactional
    public PricingDtos.PromoCampaignDto toggleStatus(UUID id, boolean active,
                                                     UUID adminId, String adminEmail, String ipAddress) {
        PromoCampaign c = campaignRepository.findByIdWithLock(id)
                .orElseThrow(() -> new PaymentBusinessException(HttpStatus.NOT_FOUND, "PROMO_NOT_FOUND",
                        "Không tìm thấy chiến dịch khuyến mãi"));
        boolean prev = Boolean.TRUE.equals(c.getIsActive());
        c.setIsActive(active);
        c.setUpdatedAt(Instant.now());
        PromoCampaign saved = campaignRepository.save(c);
        recordAudit(adminId, adminEmail, "PROMO_CAMPAIGN_STATUS_CHANGED", saved.getId().toString(),
                Map.of("isActive", prev), Map.of("isActive", active), ipAddress);
        return toDto(saved);
    }

    @Transactional(readOnly = true)
    public PricingModuleApi.PromoPreviewDto previewPromo(UUID customerId, String promoCode,
                                                         VehicleType vehicleType, BigDecimal grossFareVnd) {
        PromoCampaign campaign = campaignRepository.findByCodeIgnoreCase(promoCode.trim())
                .orElseThrow(() -> new PaymentBusinessException(HttpStatus.BAD_REQUEST, "PROMO_INVALID",
                        "Mã khuyến mãi không tồn tại: " + promoCode));
        validateEligibility(campaign, customerId, vehicleType, grossFareVnd, Instant.now());
        BigDecimal discount = calculateDiscount(campaign, grossFareVnd);
        BigDecimal finalFare = grossFareVnd.subtract(discount).max(BigDecimal.ZERO);
        return new PricingModuleApi.PromoPreviewDto(
                campaign.getId(), campaign.getCode(), campaign.getTitle(), grossFareVnd, discount, finalFare
        );
    }

    @Transactional
    public PricingModuleApi.PromoReservationDto reservePromoForTrip(UUID customerId, UUID tripId, String promoCode,
                                                                    VehicleType vehicleType, BigDecimal grossFareVnd) {
        PromoCampaign campaign = campaignRepository.findByCodeIgnoreCaseWithLock(promoCode.trim())
                .orElseThrow(() -> new PaymentBusinessException(HttpStatus.BAD_REQUEST, "PROMO_INVALID",
                        "Mã khuyến mãi không tồn tại: " + promoCode));
        validateEligibility(campaign, customerId, vehicleType, grossFareVnd, Instant.now());

        BigDecimal discount = calculateDiscount(campaign, grossFareVnd);
        BigDecimal finalFare = grossFareVnd.subtract(discount).max(BigDecimal.ZERO);

        campaign.setUsedCount(campaign.getUsedCount() + 1);
        campaign.setUpdatedAt(Instant.now());
        campaignRepository.save(campaign);

        usageRepository.save(new PromoUsage(campaign.getId(), customerId, tripId, discount, "RESERVED"));
        log.info("Reserved promo {} for trip {} (discount={} VND)", campaign.getCode(), tripId, discount);
        return new PricingModuleApi.PromoReservationDto(
                campaign.getId(), campaign.getCode(), campaign.getTitle(), discount, finalFare
        );
    }

    @Transactional
    public void markPromoUsedForTrip(UUID tripId) {
        usageRepository.findByTripId(tripId).ifPresent(usage -> {
            if ("RESERVED".equals(usage.getStatus())) {
                usage.setStatus("USED");
                usage.setUpdatedAt(Instant.now());
                usageRepository.save(usage);
                log.info("Marked promo usage USED for trip {}", tripId);
            }
        });
    }

    @Transactional
    public void releasePromoForCancelledTrip(UUID tripId) {
        usageRepository.findByTripId(tripId).ifPresent(usage -> {
            if ("RESERVED".equals(usage.getStatus())) {
                usage.setStatus("RELEASED");
                usage.setUpdatedAt(Instant.now());
                usageRepository.save(usage);
                campaignRepository.findByIdWithLock(usage.getCampaignId()).ifPresent(campaign -> {
                    campaign.setUsedCount(Math.max(0, campaign.getUsedCount() - 1));
                    campaign.setUpdatedAt(Instant.now());
                    campaignRepository.save(campaign);
                });
                log.info("Released promo usage for cancelled trip {}", tripId);
            }
        });
    }

    private void validateEligibility(PromoCampaign campaign, UUID customerId,
                                     VehicleType vehicleType, BigDecimal grossFareVnd, Instant now) {
        if (!Boolean.TRUE.equals(campaign.getIsActive())) {
            throw new PaymentBusinessException(HttpStatus.BAD_REQUEST, "PROMO_INVALID",
                    "Mã khuyến mãi đang tạm ngưng hoạt động");
        }
        if (now.isBefore(campaign.getStartsAt()) || now.isAfter(campaign.getEndsAt())) {
            throw new PaymentBusinessException(HttpStatus.BAD_REQUEST, "PROMO_INVALID",
                    "Mã khuyến mãi đã hết hạn hoặc chưa đến thời gian áp dụng");
        }
        List<String> eligibleTypes = parseVehicleTypes(campaign.getApplicableVehicleTypes());
        if (vehicleType != null && !eligibleTypes.contains(vehicleType.name())) {
            throw new PaymentBusinessException(HttpStatus.BAD_REQUEST, "PROMO_VEHICLE_NOT_ELIGIBLE",
                    "Mã khuyến mãi không áp dụng cho loại xe " + vehicleType.name());
        }
        if (grossFareVnd != null && campaign.getMinFareVnd() != null
                && grossFareVnd.compareTo(campaign.getMinFareVnd()) < 0) {
            throw new PaymentBusinessException(HttpStatus.BAD_REQUEST, "PROMO_MIN_FARE_NOT_MET",
                    String.format("Cước tối thiểu để áp dụng mã là %,.0fđ", campaign.getMinFareVnd()));
        }
        if (campaign.getUsedCount() >= campaign.getMaxTotalUses()) {
            throw new PaymentBusinessException(HttpStatus.CONFLICT, "PROMO_EXHAUSTED",
                    "Chiến dịch khuyến mãi đã hết lượt sử dụng");
        }
        if (customerId != null) {
            long userUsed = usageRepository.countByCampaignIdAndUserIdAndStatusIn(
                    campaign.getId(), customerId, COUNTED_USAGE_STATUSES);
            if (userUsed >= campaign.getMaxUsesPerUser()) {
                throw new PaymentBusinessException(HttpStatus.CONFLICT, "PROMO_USER_LIMIT_EXCEEDED",
                        "Bạn đã sử dụng hết số lượt cho phép của mã " + campaign.getCode());
            }
        }
    }

    public BigDecimal calculateDiscount(PromoCampaign campaign, BigDecimal grossFareVnd) {
        if (grossFareVnd == null || grossFareVnd.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO;
        }
        BigDecimal raw;
        if ("PERCENT".equalsIgnoreCase(campaign.getDiscountType())) {
            raw = grossFareVnd.multiply(campaign.getDiscountValue())
                    .divide(BigDecimal.valueOf(100), 0, RoundingMode.DOWN);
            if (campaign.getMaxDiscountVnd() != null && raw.compareTo(campaign.getMaxDiscountVnd()) > 0) {
                raw = campaign.getMaxDiscountVnd();
            }
        } else {
            raw = campaign.getDiscountValue().setScale(0, RoundingMode.DOWN);
        }
        // Round down to nearest 1,000 VND only if >= 1,000, cap at grossFare
        return raw.min(grossFareVnd).max(BigDecimal.ZERO);
    }

    private PricingDtos.PromoCampaignDto toDto(PromoCampaign p) {
        return new PricingDtos.PromoCampaignDto(
                p.getId(), p.getCode(), p.getTitle(), p.getDescription(),
                p.getDiscountType(), p.getDiscountValue(), p.getMaxDiscountVnd(), p.getMinFareVnd(),
                parseVehicleTypes(p.getApplicableVehicleTypes()),
                p.getMaxTotalUses(), p.getUsedCount(), p.getMaxUsesPerUser(),
                p.getStartsAt(), p.getEndsAt(), Boolean.TRUE.equals(p.getIsActive()),
                p.getCreatedAt(), p.getUpdatedAt()
        );
    }

    private List<String> parseVehicleTypes(String json) {
        if (json == null || json.isBlank()) {
            return ALL_VEHICLE_TYPES;
        }
        try {
            List<String> list = objectMapper.readValue(json, new TypeReference<>() {});
            return (list == null || list.isEmpty()) ? ALL_VEHICLE_TYPES : list;
        } catch (Exception e) {
            return ALL_VEHICLE_TYPES;
        }
    }

    private String serializeVehicleTypes(List<String> list) {
        List<String> normalized = (list == null || list.isEmpty())
                ? ALL_VEHICLE_TYPES
                : list.stream().filter(Objects::nonNull).map(s -> s.trim().toUpperCase(Locale.ROOT)).toList();
        try {
            return objectMapper.writeValueAsString(normalized);
        } catch (Exception e) {
            return "[\"ELECTRIC_MOTORBIKE\",\"ELECTRIC_CAR_4SEAT\",\"ELECTRIC_CAR_7SEAT\"]";
        }
    }

    private void recordAudit(UUID adminId, String adminEmail, String action, String targetId,
                             Object before, Object after, String ipAddress) {
        if (auditLogService != null) {
            auditLogService.record(adminId, adminEmail, action, "PromoCampaign", targetId, before, after, ipAddress);
        }
    }
}
