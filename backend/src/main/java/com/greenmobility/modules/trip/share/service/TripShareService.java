package com.greenmobility.modules.trip.share.service;

import com.greenmobility.common.exception.PaymentBusinessException;
import com.greenmobility.modules.drivervehicle.entity.DriverProfile;
import com.greenmobility.modules.drivervehicle.entity.Vehicle;
import com.greenmobility.modules.drivervehicle.repository.DriverProfileRepository;
import com.greenmobility.modules.drivervehicle.repository.VehicleRepository;
import com.greenmobility.modules.identity.entity.User;
import com.greenmobility.modules.identity.repository.UserRepository;
import com.greenmobility.modules.trip.entity.Trip;
import com.greenmobility.modules.trip.entity.TripStatus;
import com.greenmobility.modules.trip.repository.TripRepository;
import com.greenmobility.modules.trip.service.TripTrackingRedisService;
import com.greenmobility.modules.trip.share.dto.TripShareDtos;
import com.greenmobility.modules.trip.share.entity.TripShareLink;
import com.greenmobility.modules.trip.share.repository.TripShareLinkRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

@Service
public class TripShareService {

    private static final Logger log = LoggerFactory.getLogger(TripShareService.class);
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Duration ACTIVE_TTL = Duration.ofHours(4);
    private static final Duration POST_COMPLETION_TTL = Duration.ofMinutes(60);

    private final TripShareLinkRepository shareLinkRepository;
    private final TripRepository tripRepository;
    private final DriverProfileRepository driverProfileRepository;
    private final VehicleRepository vehicleRepository;
    private final UserRepository userRepository;
    private final TripTrackingRedisService trackingRedisService;

    @Autowired
    public TripShareService(TripShareLinkRepository shareLinkRepository,
                            TripRepository tripRepository,
                            DriverProfileRepository driverProfileRepository,
                            VehicleRepository vehicleRepository,
                            UserRepository userRepository,
                            @Autowired(required = false) TripTrackingRedisService trackingRedisService) {
        this.shareLinkRepository = shareLinkRepository;
        this.tripRepository = tripRepository;
        this.driverProfileRepository = driverProfileRepository;
        this.vehicleRepository = vehicleRepository;
        this.userRepository = userRepository;
        this.trackingRedisService = trackingRedisService;
    }

    @Transactional
    public TripShareDtos.ShareLinkResponse createOrGetShareLink(UUID tripId, UUID customerId) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new PaymentBusinessException(HttpStatus.NOT_FOUND, "TRIP_NOT_FOUND",
                        "Không tìm thấy chuyến đi"));
        if (!customerId.equals(trip.getCustomerId())) {
            throw new PaymentBusinessException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                    "Chỉ hành khách của chuyến đi mới có thể chia sẻ hành trình");
        }

        Instant now = Instant.now();
        Optional<TripShareLink> existingOpt = shareLinkRepository
                .findFirstByTripIdAndRevokedAtIsNullOrderByCreatedAtDesc(tripId);
        if (existingOpt.isPresent()) {
            TripShareLink existing = existingOpt.get();
            Instant effectiveExpiry = computeEffectiveExpiry(trip, existing.getExpiresAt());
            if (effectiveExpiry.isAfter(now)) {
                return new TripShareDtos.ShareLinkResponse(
                        tripId, existing.getShareToken(), "/track/" + existing.getShareToken(),
                        effectiveExpiry, existing.getAccessCount()
                );
            }
        }

        TripShareLink link = new TripShareLink();
        link.setTripId(tripId);
        link.setCreatedBy(customerId);
        link.setShareToken(generateToken());
        link.setExpiresAt(computeInitialExpiry(trip, now));
        link.setAccessCount(0);
        TripShareLink saved = shareLinkRepository.save(link);
        log.info("Created trip share link for trip {} (expiresAt={})", trip.getTripCode(), saved.getExpiresAt());

        return new TripShareDtos.ShareLinkResponse(
                tripId, saved.getShareToken(), "/track/" + saved.getShareToken(), saved.getExpiresAt(), 0
        );
    }

    @Transactional
    public void revokeShareLink(UUID tripId, UUID customerId) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new PaymentBusinessException(HttpStatus.NOT_FOUND, "TRIP_NOT_FOUND",
                        "Không tìm thấy chuyến đi"));
        if (!customerId.equals(trip.getCustomerId())) {
            throw new PaymentBusinessException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                    "Bạn không có quyền thu hồi liên kết chia sẻ này");
        }
        shareLinkRepository.findFirstByTripIdAndRevokedAtIsNullOrderByCreatedAtDesc(tripId)
                .ifPresent(link -> {
                    link.setRevokedAt(Instant.now());
                    shareLinkRepository.save(link);
                    log.info("Revoked trip share link for trip {}", trip.getTripCode());
                });
    }

    @Transactional
    public TripShareDtos.PublicTripShareViewDto getPublicShareView(String shareToken) {
        TripShareLink link = shareLinkRepository.findByShareToken(shareToken)
                .orElseThrow(() -> new PaymentBusinessException(HttpStatus.NOT_FOUND, "SHARE_LINK_NOT_FOUND",
                        "Liên kết chia sẻ hành trình không tồn tại"));

        Trip trip = tripRepository.findById(link.getTripId())
                .orElseThrow(() -> new PaymentBusinessException(HttpStatus.NOT_FOUND, "TRIP_NOT_FOUND",
                        "Chuyến đi không tồn tại"));

        Instant now = Instant.now();
        Instant effectiveExpiry = computeEffectiveExpiry(trip, link.getExpiresAt());
        if (link.getRevokedAt() != null || !effectiveExpiry.isAfter(now)) {
            throw new PaymentBusinessException(HttpStatus.GONE, "SHARE_LINK_EXPIRED",
                    "Liên kết chia sẻ hành trình đã hết hạn hoặc đã được chủ chuyến thu hồi");
        }

        shareLinkRepository.incrementAccessCount(link.getId());

        String driverDisplay = "Tài xế Green Mobility";
        Double driverRating = 5.0;
        String vehicleModel = "Xe điện Green Mobility";
        String maskedPlate = "***";

        if (trip.getDriverId() != null) {
            Optional<DriverProfile> dpOpt = driverProfileRepository.findById(trip.getDriverId());
            if (dpOpt.isPresent()) {
                DriverProfile dp = dpOpt.get();
                driverRating = dp.getRatingAvg() != null ? dp.getRatingAvg().doubleValue() : 5.0;
                if (dp.getUserId() != null) {
                    driverDisplay = userRepository.findById(dp.getUserId())
                            .map(User::getFullName)
                            .map(this::maskFullName)
                            .orElse(driverDisplay);
                }
            }
        }
        if (trip.getVehicleId() != null) {
            Optional<Vehicle> vehOpt = vehicleRepository.findById(trip.getVehicleId());
            if (vehOpt.isPresent()) {
                Vehicle v = vehOpt.get();
                vehicleModel = (v.getMake() + " " + v.getModel()).trim();
                maskedPlate = maskLicensePlate(v.getLicensePlate());
            }
        }

        Double driverLat = null;
        Double driverLng = null;
        Integer etaSeconds = null;
        String routePolyline = "";
        if (trackingRedisService != null) {
            try {
                Map<String, String> state = trackingRedisService.getTracking(trip.getId());
                if (state != null && !state.isEmpty()) {
                    driverLat = parseDouble(state.get("driverLat"));
                    driverLng = parseDouble(state.get("driverLng"));
                    etaSeconds = parseInt(state.get("etaSeconds"));
                }
                String poly = trackingRedisService.getRoutePolyline(trip.getId());
                if (poly != null) routePolyline = poly;
            } catch (Exception ignored) {
                // fallback safely
            }
        }

        return new TripShareDtos.PublicTripShareViewDto(
                trip.getTripCode(),
                trip.getStatus() != null ? trip.getStatus().name() : "UNKNOWN",
                trip.getVehicleType() != null ? trip.getVehicleType().name() : "ELECTRIC_MOTORBIKE",
                vehicleModel,
                maskedPlate,
                driverDisplay,
                driverRating,
                extractAreaOnly(trip.getPickupAddress()),
                extractAreaOnly(trip.getDropoffAddress()),
                trip.getPickupLat() != null ? trip.getPickupLat() : 10.77653,
                trip.getPickupLng() != null ? trip.getPickupLng() : 106.700981,
                trip.getDropoffLat() != null ? trip.getDropoffLat() : 10.77653,
                trip.getDropoffLng() != null ? trip.getDropoffLng() : 106.700981,
                driverLat,
                driverLng,
                etaSeconds,
                routePolyline,
                trip.getCo2SavedGrams(),
                effectiveExpiry
        );
    }

    @Transactional
    public int cleanupExpiredLinks() {
        Instant now = Instant.now();
        List<TripShareLink> expired = shareLinkRepository.findByRevokedAtIsNullAndExpiresAtBefore(now);
        for (TripShareLink link : expired) {
            link.setRevokedAt(now);
        }
        if (!expired.isEmpty()) {
            shareLinkRepository.saveAll(expired);
        }
        return expired.size();
    }

    private Instant computeInitialExpiry(Trip trip, Instant now) {
        if ((trip.getStatus() == TripStatus.COMPLETED || trip.getStatus() == TripStatus.CANCELLED)
                && trip.getCompletedAt() != null) {
            return trip.getCompletedAt().plus(POST_COMPLETION_TTL);
        }
        return now.plus(ACTIVE_TTL);
    }

    private Instant computeEffectiveExpiry(Trip trip, Instant storedExpiry) {
        if (trip.getStatus() == TripStatus.COMPLETED && trip.getCompletedAt() != null) {
            Instant postExpiry = trip.getCompletedAt().plus(POST_COMPLETION_TTL);
            return postExpiry.isBefore(storedExpiry) ? postExpiry : storedExpiry;
        }
        return storedExpiry;
    }

    private String generateToken() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public String maskFullName(String fullName) {
        if (fullName == null || fullName.isBlank()) return "Tài xế Green";
        String[] parts = fullName.trim().split("\\s+");
        if (parts.length == 1) return parts[0];
        String last = parts[parts.length - 1];
        String initial = parts[0].substring(0, 1).toUpperCase(Locale.ROOT);
        return last + " " + initial + ".";
    }

    public String maskLicensePlate(String plate) {
        if (plate == null || plate.length() < 4) return "***";
        int keepPrefix = Math.min(4, plate.length() - 2);
        return plate.substring(0, keepPrefix) + "***" + plate.substring(plate.length() - 2);
    }

    private String extractAreaOnly(String address) {
        if (address == null || address.isBlank()) return "TP. Hồ Chí Minh";
        String[] segments = address.split(",");
        if (segments.length >= 2) {
            return (segments[segments.length - 2].trim() + ", " + segments[segments.length - 1].trim());
        }
        return address.trim();
    }

    private Double parseDouble(String s) {
        try { return s != null ? Double.parseDouble(s) : null; } catch (Exception e) { return null; }
    }

    private Integer parseInt(String s) {
        try { return s != null ? Integer.parseInt(s) : null; } catch (Exception e) { return null; }
    }
}
