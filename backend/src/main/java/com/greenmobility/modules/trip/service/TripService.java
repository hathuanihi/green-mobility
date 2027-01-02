package com.greenmobility.modules.trip.service;

import com.greenmobility.common.exception.BadRequestException;
import com.greenmobility.common.exception.ResourceNotFoundException;
import com.greenmobility.config.RabbitMQConfig;
import com.greenmobility.modules.drivervehicle.entity.DriverProfile;
import com.greenmobility.modules.drivervehicle.entity.Vehicle;
import com.greenmobility.modules.drivervehicle.repository.DriverProfileRepository;
import com.greenmobility.modules.drivervehicle.repository.VehicleRepository;
import com.greenmobility.modules.identity.entity.User;
import com.greenmobility.modules.identity.repository.UserRepository;
import com.greenmobility.modules.matching.repository.DriverGeoRedisRepository;
import com.greenmobility.modules.matching.service.MatchingEngineService;
import com.greenmobility.modules.trip.dto.*;
import com.greenmobility.modules.trip.entity.PaymentMethod;
import com.greenmobility.modules.trip.entity.Trip;
import com.greenmobility.modules.trip.entity.TripGpsPoint;
import com.greenmobility.modules.trip.entity.TripStatus;
import com.greenmobility.modules.trip.event.TripCompletedEvent;
import com.greenmobility.modules.trip.event.TripRequestedEvent;
import com.greenmobility.modules.trip.repository.TripRepository;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.PrecisionModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class TripService {

    private static final Logger log = LoggerFactory.getLogger(TripService.class);
    private final GeometryFactory geometryFactory = new GeometryFactory(new PrecisionModel(), 4326);
    private final Random random = new Random();

    private final TripRepository tripRepository;
    private final DriverProfileRepository driverProfileRepository;
    private final VehicleRepository vehicleRepository;
    private final UserRepository userRepository;
    private final DriverGeoRedisRepository driverGeoRepository;
    private final RoutingService routingService;
    private final FareCalculationService fareCalculationService;
    private final CarbonEstimateService carbonEstimateService;
    private final RabbitTemplate rabbitTemplate;
    private final SimpMessagingTemplate messagingTemplate;
    private final MatchingEngineService matchingEngineService;
    private final GpsTelemetryService gpsTelemetryService;
    private final TripTrackingRedisService tripTrackingRedisService;
    private final GeofenceService geofenceService;
    private final ActualDistanceCalculator actualDistanceCalculator;

    public TripService(TripRepository tripRepository,
            DriverProfileRepository driverProfileRepository,
            VehicleRepository vehicleRepository,
            UserRepository userRepository,
            DriverGeoRedisRepository driverGeoRepository,
            RoutingService routingService,
            FareCalculationService fareCalculationService,
            CarbonEstimateService carbonEstimateService,
            RabbitTemplate rabbitTemplate,
            SimpMessagingTemplate messagingTemplate,
            MatchingEngineService matchingEngineService) {
        this(tripRepository, driverProfileRepository, vehicleRepository, userRepository,
                driverGeoRepository, routingService, fareCalculationService, carbonEstimateService,
                rabbitTemplate, messagingTemplate, matchingEngineService, null, null, null, null, null);
    }

    public TripService(TripRepository tripRepository,
            DriverProfileRepository driverProfileRepository,
            VehicleRepository vehicleRepository,
            UserRepository userRepository,
            DriverGeoRedisRepository driverGeoRepository,
            RoutingService routingService,
            FareCalculationService fareCalculationService,
            CarbonEstimateService carbonEstimateService,
            RabbitTemplate rabbitTemplate,
            SimpMessagingTemplate messagingTemplate,
            MatchingEngineService matchingEngineService,
            GpsTelemetryService gpsTelemetryService,
            TripTrackingRedisService tripTrackingRedisService,
            GeofenceService geofenceService,
            ActualDistanceCalculator actualDistanceCalculator) {
        this(tripRepository, driverProfileRepository, vehicleRepository, userRepository,
                driverGeoRepository, routingService, fareCalculationService, carbonEstimateService,
                rabbitTemplate, messagingTemplate, matchingEngineService, gpsTelemetryService,
                tripTrackingRedisService, geofenceService, actualDistanceCalculator, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public TripService(TripRepository tripRepository,
            DriverProfileRepository driverProfileRepository,
            VehicleRepository vehicleRepository,
            UserRepository userRepository,
            DriverGeoRedisRepository driverGeoRepository,
            RoutingService routingService,
            FareCalculationService fareCalculationService,
            CarbonEstimateService carbonEstimateService,
            RabbitTemplate rabbitTemplate,
            SimpMessagingTemplate messagingTemplate,
            MatchingEngineService matchingEngineService,
            @org.springframework.beans.factory.annotation.Autowired(required = false) GpsTelemetryService gpsTelemetryService,
            @org.springframework.beans.factory.annotation.Autowired(required = false) TripTrackingRedisService tripTrackingRedisService,
            @org.springframework.beans.factory.annotation.Autowired(required = false) GeofenceService geofenceService,
            @org.springframework.beans.factory.annotation.Autowired(required = false) ActualDistanceCalculator actualDistanceCalculator,
            @org.springframework.beans.factory.annotation.Autowired(required = false) com.greenmobility.modules.payment.api.PaymentModuleApi paymentModuleApi) {
        this.tripRepository = tripRepository;
        this.driverProfileRepository = driverProfileRepository;
        this.vehicleRepository = vehicleRepository;
        this.userRepository = userRepository;
        this.driverGeoRepository = driverGeoRepository;
        this.routingService = routingService;
        this.fareCalculationService = fareCalculationService;
        this.carbonEstimateService = carbonEstimateService;
        this.rabbitTemplate = rabbitTemplate;
        this.messagingTemplate = messagingTemplate;
        this.matchingEngineService = matchingEngineService;
        this.gpsTelemetryService = gpsTelemetryService;
        this.tripTrackingRedisService = tripTrackingRedisService;
        this.geofenceService = geofenceService;
        this.actualDistanceCalculator = actualDistanceCalculator;
        this.paymentModuleApi = paymentModuleApi;
    }

    private final com.greenmobility.modules.payment.api.PaymentModuleApi paymentModuleApi;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.greenmobility.common.platform.service.PlatformSettingsService platformSettingsService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.greenmobility.common.platform.service.OutboxService outboxService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private TripDemoSimulationService tripDemoSimulationService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.greenmobility.modules.notification.api.NotificationModuleApi notificationModuleApi;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.greenmobility.modules.incentive.api.IncentiveModuleApi incentiveModuleApi;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.greenmobility.modules.pricing.api.PricingModuleApi pricingModuleApi;

    public TripEstimateResponse estimateTrip(TripEstimateRequest request) {
        return estimateTrip(request, null);
    }

    public TripEstimateResponse estimateTrip(TripEstimateRequest request, UUID customerId) {
        RoutingService.RouteInfo route = routingService.calculateRoute(
                request.getPickupLat(), request.getPickupLng(),
                request.getDropoffLat(), request.getDropoffLng(),
                request.getVehicleType() != null ? request.getVehicleType().name() : "ELECTRIC_MOTORBIKE");

        double distanceKm = BigDecimal.valueOf(route.distanceMeters() / 1000.0)
                .setScale(1, RoundingMode.HALF_UP).doubleValue();
        int durationMinutes = route.durationSeconds() / 60;

        BigDecimal fare = fareCalculationService.calculateFare(request.getVehicleType(), distanceKm, Instant.now());
        CarbonEstimateDto carbon = carbonEstimateService.estimateCarbon(request.getVehicleType(), distanceKm);

        TripEstimateResponse res = new TripEstimateResponse(
                request.getVehicleType(),
                route.distanceMeters(),
                distanceKm,
                route.durationSeconds(),
                durationMinutes,
                fare,
                carbon,
                route.polyline());

        boolean hasVoucher = request.getVoucherRedemptionId() != null
                || (request.getVoucherCode() != null && !request.getVoucherCode().isBlank());
        boolean hasPromo = request.getPromoCode() != null && !request.getPromoCode().isBlank();
        if (hasVoucher && hasPromo) {
            throw new com.greenmobility.common.exception.PaymentBusinessException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "PROMO_CANNOT_STACK",
                    "Không thể áp dụng đồng thời Voucher Eco-Store và Mã khuyến mãi nền tảng");
        }
        if (hasVoucher && customerId != null && incentiveModuleApi != null) {
            var preview = incentiveModuleApi.previewVoucher(
                    customerId, request.getVoucherRedemptionId(), request.getVoucherCode(), fare);
            res.setDiscountAmountVnd(preview.discountAmountVnd());
            res.setFinalAmountVnd(preview.finalFareVnd());
            res.setVoucherCode(preview.voucherCode());
            res.setVoucherTitle(preview.title());
        } else if (hasPromo && pricingModuleApi != null) {
            var preview = pricingModuleApi.previewPromo(customerId, request.getPromoCode(), request.getVehicleType(), fare);
            res.setDiscountAmountVnd(preview.discountAmountVnd());
            res.setFinalAmountVnd(preview.finalFareVnd());
            res.setPromoCode(preview.promoCode());
        } else {
            res.setDiscountAmountVnd(BigDecimal.ZERO);
            res.setFinalAmountVnd(fare);
        }
        return res;
    }

    @Transactional
    public TripResponseDto createTripRequest(UUID customerId, TripRequestDto request) {
        // Guard against outstanding overdue payments (Sprint 5 AC-18)
        if (paymentModuleApi != null && paymentModuleApi.hasOutstandingPayment(customerId)) {
            UUID outstandingTripId = paymentModuleApi.getOutstandingTripId(customerId).orElse(null);
            throw new com.greenmobility.common.exception.PaymentBusinessException(
                    org.springframework.http.HttpStatus.CONFLICT,
                    "PAYMENT_OUTSTANDING",
                    "Bạn có chuyến đi chưa hoàn tất thanh toán. Vui lòng thanh toán trước khi đặt chuyến mới.",
                    outstandingTripId != null ? java.util.Map.of("tripId", outstandingTripId) : null);
        }

        // Validate customer doesn't have an active pending/matching trip
        List<TripStatus> activeStatuses = List.of(
                TripStatus.REQUESTED,
                TripStatus.SEARCHING,
                TripStatus.MATCHED,
                TripStatus.DRIVER_ARRIVING,
                TripStatus.ARRIVED,
                TripStatus.IN_TRIP);
        if (tripRepository.existsActiveTripForCustomer(customerId, activeStatuses)) {
            throw new BadRequestException(
                    "Bạn đang có cuốc xe chưa hoàn thành! Vui lòng hoàn tất hoặc hủy trước khi đặt cuốc mới.");
        }

        // Server-side recalculation to prevent client tampering
        RoutingService.RouteInfo route = routingService.calculateRoute(
                request.getPickupLat(), request.getPickupLng(),
                request.getDropoffLat(), request.getDropoffLng(),
                request.getVehicleType() != null ? request.getVehicleType().name() : "ELECTRIC_MOTORBIKE");
        double distanceKm = route.distanceMeters() / 1000.0;
        Instant now = Instant.now();
        BigDecimal fare = fareCalculationService.calculateFare(request.getVehicleType(), distanceKm, now);
        CarbonEstimateDto carbon = carbonEstimateService.estimateCarbon(request.getVehicleType(), distanceKm);

        // Generate Trip Entity
        Trip trip = new Trip();
        trip.setTripCode(generateTripCode());
        trip.setCustomerId(customerId);
        trip.setVehicleType(request.getVehicleType());

        Point pickupPoint = geometryFactory.createPoint(new Coordinate(request.getPickupLng(), request.getPickupLat()));
        Point dropoffPoint = geometryFactory
                .createPoint(new Coordinate(request.getDropoffLng(), request.getDropoffLat()));
        trip.setPickupGeom(pickupPoint);
        trip.setPickupAddress(request.getPickupAddress());
        trip.setDropoffGeom(dropoffPoint);
        trip.setDropoffAddress(request.getDropoffAddress());

        trip.setStatus(TripStatus.SEARCHING);
        trip.setEstimatedDistanceM(route.distanceMeters());
        trip.setEstimatedDurationS(route.durationSeconds());
        trip.setFareAmount(fare);
        trip.setDiscountAmount(BigDecimal.ZERO);
        trip.setFinalAmount(fare);
        trip.setPaymentMethod(request.getPaymentMethod());
        trip.setCo2SavedGrams(carbon.getCo2SavedGrams());
        trip.setRequestedAt(Instant.now());

        Trip savedTrip = tripRepository.save(trip);

        boolean hasVoucher = request.getVoucherRedemptionId() != null
                || (request.getVoucherCode() != null && !request.getVoucherCode().isBlank());
        boolean hasPromo = request.getPromoCode() != null && !request.getPromoCode().isBlank();
        if (hasVoucher && hasPromo) {
            throw new com.greenmobility.common.exception.PaymentBusinessException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "PROMO_CANNOT_STACK",
                    "Không thể áp dụng đồng thời Voucher Eco-Store và Mã khuyến mãi nền tảng");
        }
        if (hasVoucher && incentiveModuleApi != null) {
            var reservation = incentiveModuleApi.reserveVoucherForTrip(
                    customerId,
                    savedTrip.getId(),
                    request.getVoucherRedemptionId(),
                    request.getVoucherCode(),
                    fare);
            savedTrip.setVoucherRedemptionId(reservation.voucherRedemptionId());
            savedTrip.setVoucherCode(reservation.voucherCode());
            savedTrip.setDiscountAmount(reservation.discountAmountVnd());
            savedTrip.setFinalAmount(reservation.finalFareVnd());
            savedTrip = tripRepository.save(savedTrip);
        } else if (hasPromo && pricingModuleApi != null) {
            var reservation = pricingModuleApi.reservePromoForTrip(
                    customerId, savedTrip.getId(), request.getPromoCode(), request.getVehicleType(), fare);
            savedTrip.setPromoCampaignId(reservation.campaignId());
            savedTrip.setPromoCode(reservation.promoCode());
            savedTrip.setDiscountAmount(reservation.discountAmountVnd());
            savedTrip.setFinalAmount(reservation.finalFareVnd());
            savedTrip = tripRepository.save(savedTrip);
        }

        boolean requiresPrepayment = (savedTrip.getPaymentMethod() == PaymentMethod.VNPAY
                || savedTrip.getPaymentMethod() == PaymentMethod.MOMO)
                && savedTrip.getFinalAmount() != null
                && savedTrip.getFinalAmount().compareTo(BigDecimal.ZERO) > 0;

        if (requiresPrepayment) {
            savedTrip.setStatus(TripStatus.REQUESTED);
            savedTrip = tripRepository.save(savedTrip);
            log.info("Created prepaid online trip request (awaiting payment before matching): ID={}, Code={}, method={}, amount={}",
                    savedTrip.getId(), savedTrip.getTripCode(), savedTrip.getPaymentMethod(), savedTrip.getFinalAmount());
            return mapToTripResponse(savedTrip);
        }

        log.info("Created new trip request: ID={}, Code={}, discount={}",
                savedTrip.getId(), savedTrip.getTripCode(), savedTrip.getDiscountAmount());

        dispatchMatchingAfterCommit(savedTrip);

        return mapToTripResponse(savedTrip);
    }

    @Transactional
    public void startMatchingAfterPrepayment(UUID tripId) {
        tripRepository.findById(tripId).ifPresent(trip -> {
            if (trip.getStatus() != TripStatus.REQUESTED) {
                return;
            }
            trip.setStatus(TripStatus.SEARCHING);
            Trip updated = tripRepository.save(trip);
            log.info("Prepayment confirmed for trip {} ({}) -> starting driver matching",
                    updated.getId(), updated.getTripCode());
            dispatchMatchingAfterCommit(updated);
        });
    }

    private void dispatchMatchingAfterCommit(Trip savedTrip) {
        TripRequestedEvent event = new TripRequestedEvent(
                savedTrip.getId(),
                savedTrip.getTripCode(),
                savedTrip.getCustomerId(),
                savedTrip.getVehicleType(),
                savedTrip.getPickupLat(),
                savedTrip.getPickupLng(),
                savedTrip.getPickupAddress(),
                savedTrip.getDropoffLat(),
                savedTrip.getDropoffLng(),
                savedTrip.getDropoffAddress(),
                savedTrip.getEstimatedDistanceM(),
                savedTrip.getFareAmount());

        final UUID committedTripId = savedTrip.getId();
        Runnable publishAction = () -> {
            try {
                rabbitTemplate.convertAndSend(RabbitMQConfig.EXCHANGE_NAME, RabbitMQConfig.ROUTING_KEY_TRIP_REQUESTED,
                        event);
                log.info("Published TripRequestedEvent to RabbitMQ for trip: {}", committedTripId);
            } catch (Exception e) {
                log.warn("RabbitMQ publish failed, fallback directly to asynchronous matching service: {}",
                        e.getMessage());
                matchingEngineService.matchTripAsync(committedTripId);
            }
        };

        // Đảm bảo chỉ publish sau khi transaction PostgreSQL đã COMMIT xong để
        // MatchingEngineService luôn tìm thấy Trip
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    publishAction.run();
                }
            });
        } else {
            publishAction.run();
        }
    }

    public TripResponseDto getTripDetails(UUID tripId) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chuyến đi với ID: " + tripId));
        return mapToTripResponse(trip);
    }

    public TripResponseDto getTripDetails(UUID tripId, com.greenmobility.common.security.UserPrincipal caller) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chuyến đi với ID: " + tripId));
        assertTripAccess(trip, caller);
        return mapToTripResponse(trip);
    }

    @Transactional
    public TripResponseDto cancelTrip(UUID tripId, UUID userId, String cancelReason) {
        return cancelTrip(tripId, userId, cancelReason, null);
    }

    @Transactional
    public TripResponseDto cancelTrip(UUID tripId, UUID userId, String cancelReason,
            com.greenmobility.common.security.UserPrincipal caller) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chuyến đi với ID: " + tripId));

        if (caller != null) {
            assertTripAccess(trip, caller);
        }

        if (trip.getStatus() == TripStatus.COMPLETED || trip.getStatus() == TripStatus.CANCELLED) {
            throw new BadRequestException("Chuyến đi đã kết thúc hoặc đã bị hủy trước đó.");
        }

        trip.setStatus(TripStatus.CANCELLED);
        trip.setCancelReason(cancelReason != null ? cancelReason : "Khách hàng hủy chuyến");
        trip.setCancelledBy(trip.getCustomerId().equals(userId) ? "CUSTOMER" : "DRIVER");
        Trip savedTrip = tripRepository.save(trip);

        if (incentiveModuleApi != null && savedTrip.getVoucherRedemptionId() != null) {
            incentiveModuleApi.releaseVoucherForCancelledTrip(tripId);
        }
        if (pricingModuleApi != null && savedTrip.getPromoCampaignId() != null) {
            pricingModuleApi.releasePromoForCancelledTrip(tripId);
        }

        // Notify via WebSocket STOMP
        TripStatusUpdateDto updateDto = new TripStatusUpdateDto();
        updateDto.setTripId(tripId);
        updateDto.setStatus(TripStatus.CANCELLED);
        updateDto.setMessage("Chuyến đi đã bị hủy: " + trip.getCancelReason());
        updateDto.setCancelledBy(trip.getCancelledBy());
        messagingTemplate.convertAndSend("/topic/trip/" + tripId, updateDto);

        if (notificationModuleApi != null && "CUSTOMER".equals(trip.getCancelledBy()) && trip.getDriverId() != null) {
            driverProfileRepository.findById(trip.getDriverId()).ifPresent(dp ->
                    notificationModuleApi.notifyUser(
                            dp.getUserId(),
                            "TRIP_CANCELLED_BY_CUSTOMER",
                            "Khách hàng đã hủy cuốc #" + trip.getTripCode(),
                            "Lý do: " + (trip.getCancelReason() != null ? trip.getCancelReason() : "Khách hàng hủy")
                                    + ". Bạn đã sẵn sàng nhận cuốc mới.",
                            Map.of("tripId", tripId.toString(), "tripCode", trip.getTripCode())
                    )
            );
        }

        return mapToTripResponse(savedTrip);
    }

    private void assertTripAccess(Trip trip, com.greenmobility.common.security.UserPrincipal caller) {
        if (caller == null) {
            return;
        }
        boolean isStaff = caller.getAuthorities().stream().anyMatch(a -> {
            String auth = a.getAuthority();
            return "ROLE_ADMIN".equals(auth) || "ADMIN".equals(auth)
                    || "ROLE_FINANCE".equals(auth) || "FINANCE".equals(auth)
                    || "ROLE_OPERATOR".equals(auth) || "OPERATOR".equals(auth);
        });
        if (isStaff) {
            return;
        }
        UUID callerId = caller.getId();
        if (callerId.equals(trip.getCustomerId())) {
            return;
        }
        if (trip.getDriverId() != null) {
            DriverProfile dp = driverProfileRepository.findById(trip.getDriverId()).orElse(null);
            if (dp != null && callerId.equals(dp.getUserId())) {
                return;
            }
        }
        throw new org.springframework.security.access.AccessDeniedException(
                "Bạn không có quyền truy cập chuyến đi này");
    }

    @Transactional
    public DriverTripResponseDto acceptTrip(UUID driverId, UUID tripId) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chuyến đi với ID: " + tripId));

        if (trip.getStatus() != TripStatus.SEARCHING && trip.getStatus() != TripStatus.REQUESTED) {
            throw new BadRequestException(
                    "Cuốc xe này không còn ở trạng thái tìm kiếm (Trạng thái hiện tại: " + trip.getStatus() + ")");
        }

        DriverProfile profile = driverProfileRepository.findById(driverId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy hồ sơ tài xế"));

        Vehicle vehicle = vehicleRepository.findByDriverId(driverId)
                .orElseThrow(() -> new BadRequestException("Tài xế chưa đăng ký phương tiện xe điện"));

        trip.setStatus(TripStatus.MATCHED);
        trip.setDriverId(driverId);
        trip.setVehicleId(vehicle.getId());
        trip.setMatchedAt(Instant.now());
        Trip savedTrip = tripRepository.save(trip);

        // Remove driver from Redis GEO available set
        driverGeoRepository.removeLocation(driverId, trip.getVehicleType());

        // Khởi tạo Redis tracking & chặng 1 mô phỏng (PAUSED) đúng từ tọa độ tài xế đã
        // set qua Swagger/Redis GEO
        if (tripTrackingRedisService != null && savedTrip.getPickupLat() != null && savedTrip.getPickupLng() != null) {
            double[] resolved = resolveDriverLocation(driverId, savedTrip.getPickupLat(), savedTrip.getPickupLng());
            double startLat = resolved[0];
            double startLng = resolved[1];
            RoutingResultDto toPickupRoute = routingService.getRoute(
                    startLat, startLng, savedTrip.getPickupLat(), savedTrip.getPickupLng(),
                    savedTrip.getVehicleType().name());
            tripTrackingRedisService.createTracking(
                    tripId, driverId, startLat, startLng,
                    "DRIVER_ARRIVING", toPickupRoute.getDurationS(), toPickupRoute.getDistanceM());
            if (toPickupRoute.getPolyline() != null && !toPickupRoute.getPolyline().isEmpty()) {
                tripTrackingRedisService.saveRoutePolyline(tripId, toPickupRoute.getPolyline());
            }
            if (tripDemoSimulationService != null) {
                final double fStartLat = startLat;
                final double fStartLng = startLng;
                final double fPickupLat = savedTrip.getPickupLat();
                final double fPickupLng = savedTrip.getPickupLng();
                final String fVehicleType = savedTrip.getVehicleType().name();
                final String fPoly = toPickupRoute.getPolyline();
                final Integer fDist = toPickupRoute.getDistanceM();
                final Integer fDur = toPickupRoute.getDurationS();
                runAfterCommit(() -> tripDemoSimulationService.prepareLegPaused(
                        tripId, driverId, fVehicleType, "DRIVER_ARRIVING",
                        fStartLat, fStartLng, fPickupLat, fPickupLng, fPickupLat, fPickupLng,
                        fPoly, fDist, fDur));
            }
        }

        // Get customer information
        User customer = userRepository.findById(trip.getCustomerId()).orElse(null);
        String customerName = customer != null ? customer.getFullName() : "Khách hàng";
        String customerPhone = customer != null ? customer.getPhoneNumber() : "";

        // Send STOMP update to customer via /topic/trip/{tripId}
        DriverSummaryDto driverSummary = buildDriverSummary(profile, vehicle);
        TripStatusUpdateDto statusUpdate = new TripStatusUpdateDto(
                tripId,
                TripStatus.MATCHED,
                "Đã tìm thấy tài xế xe điện! Tài xế đang trên đường đến đón bạn.",
                driverSummary);
        messagingTemplate.convertAndSend("/topic/trip/" + tripId, statusUpdate);

        if (notificationModuleApi != null) {
            String plate = vehicle != null ? vehicle.getLicensePlate() : "";
            String dName = driverSummary != null && driverSummary.getFullName() != null ? driverSummary.getFullName() : "Tài xế xe điện";
            notificationModuleApi.notifyUser(
                    trip.getCustomerId(),
                    "TRIP_MATCHED",
                    "Đã tìm thấy tài xế xe điện!",
                    String.format("%s (%s) đã nhận chuyến #%s và đang đến đón bạn.", dName, plate, savedTrip.getTripCode()),
                    Map.of("tripId", tripId.toString(), "tripCode", savedTrip.getTripCode())
            );
        }

        // Build driver response
        DriverTripResponseDto response = new DriverTripResponseDto();
        response.setTripId(savedTrip.getId());
        response.setTripCode(savedTrip.getTripCode());
        response.setStatus(savedTrip.getStatus());
        response.setCustomerName(customerName);
        response.setCustomerPhone(customerPhone);
        response.setPickupAddress(savedTrip.getPickupAddress());
        response.setPickupLat(savedTrip.getPickupLat());
        response.setPickupLng(savedTrip.getPickupLng());
        response.setDropoffAddress(savedTrip.getDropoffAddress());
        response.setDropoffLat(savedTrip.getDropoffLat());
        response.setDropoffLng(savedTrip.getDropoffLng());
        response.setEstimatedDistanceKm(
                (savedTrip.getEstimatedDistanceM() != null ? savedTrip.getEstimatedDistanceM() : 0) / 1000.0);
        response.setNetIncomeVnd(fareCalculationService.calculateDriverIncome(savedTrip.getFinalAmount()));
        response.setCo2SavedGrams(savedTrip.getCo2SavedGrams());
        response.setMatchedAt(savedTrip.getMatchedAt());

        driverGeoRepository.clearPendingDispatch(driverId);
        return response;
    }

    public void declineTrip(UUID driverId, UUID tripId, String reason) {
        log.info("Driver {} declined trip {}: {}", driverId, tripId, reason);
        driverGeoRepository.clearPendingDispatch(driverId);
        driverGeoRepository.setDriverCooldown(driverId, tripId, 60);
    }

    public Optional<TripResponseDto> getCurrentActiveTripForDriver(UUID driverId) {
        List<TripStatus> activeStatuses = List.of(
                TripStatus.MATCHED,
                TripStatus.DRIVER_ARRIVING,
                TripStatus.ARRIVED,
                TripStatus.IN_TRIP);
        return tripRepository.findFirstByDriverIdAndStatusInOrderByRequestedAtDesc(driverId, activeStatuses)
                .map(this::mapToTripResponse);
    }

    @Transactional
    public Optional<TripResponseDto> getCurrentActiveTripForCustomer(UUID customerId) {
        List<TripStatus> activeStatuses = List.of(
                TripStatus.REQUESTED,
                TripStatus.SEARCHING,
                TripStatus.MATCHED,
                TripStatus.DRIVER_ARRIVING,
                TripStatus.ARRIVED,
                TripStatus.IN_TRIP);
        Optional<Trip> opt = tripRepository.findFirstByCustomerIdAndStatusInOrderByRequestedAtDesc(customerId,
                activeStatuses);
        if (opt.isEmpty()) {
            return Optional.empty();
        }
        Trip trip = opt.get();
        // Tự động dọn chuyến SEARCHING/REQUESTED treo quá 3 phút (quá thời gian quét 3
        // tầng) để không hiện banner ma
        if ((trip.getStatus() == TripStatus.REQUESTED || trip.getStatus() == TripStatus.SEARCHING)
                && trip.getRequestedAt() != null
                && Duration.between(trip.getRequestedAt(), Instant.now()).toMinutes() >= 3) {
            trip.setStatus(TripStatus.CANCELLED);
            trip.setCancelledBy("SYSTEM");
            trip.setCancelReason("NO_DRIVER_AVAILABLE");
            tripRepository.save(trip);
            if (incentiveModuleApi != null && trip.getVoucherRedemptionId() != null) {
                incentiveModuleApi.releaseVoucherForCancelledTrip(trip.getId());
            }
            if (pricingModuleApi != null && trip.getPromoCampaignId() != null) {
                pricingModuleApi.releasePromoForCancelledTrip(trip.getId());
            }
            return Optional.empty();
        }
        return Optional.of(mapToTripResponse(trip));
    }

    public List<TripResponseDto> getLiveTrips() {
        List<TripStatus> liveStatuses = List.of(
                TripStatus.REQUESTED,
                TripStatus.SEARCHING,
                TripStatus.MATCHED,
                TripStatus.DRIVER_ARRIVING,
                TripStatus.ARRIVED,
                TripStatus.IN_TRIP);
        return tripRepository.findByStatusInOrderByRequestedAtDesc(liveStatuses).stream()
                .map(this::mapToTripResponse)
                .toList();
    }

    /**
     * SPRINT 3 PHASE 4: Get active trips enriched with real-time Redis tracking
     * telemetry
     */
    public List<LiveTripAdminDto> getLiveTripsTracking() {
        List<TripStatus> liveStatuses = List.of(
                TripStatus.MATCHED,
                TripStatus.DRIVER_ARRIVING,
                TripStatus.ARRIVED,
                TripStatus.IN_TRIP);

        List<Trip> activeTrips = tripRepository.findByStatusInOrderByRequestedAtDesc(liveStatuses);

        return activeTrips.stream().map(trip -> {
            LiveTripAdminDto dto = new LiveTripAdminDto();
            dto.setTripId(trip.getId());
            dto.setTripCode(trip.getTripCode());
            dto.setStatus(trip.getStatus());
            dto.setVehicleType(trip.getVehicleType());
            dto.setPickupAddress(trip.getPickupAddress());
            dto.setPickupLat(trip.getPickupLat());
            dto.setPickupLng(trip.getPickupLng());
            dto.setDropoffAddress(trip.getDropoffAddress());
            dto.setDropoffLat(trip.getDropoffLat());
            dto.setDropoffLng(trip.getDropoffLng());
            dto.setRequestedAt(trip.getRequestedAt());
            dto.setMatchedAt(trip.getMatchedAt());
            dto.setFareAmountVnd(trip.getFinalAmount());
            dto.setCo2SavedGrams(trip.getCo2SavedGrams());

            double distKm = (trip.getEstimatedDistanceM() != null ? trip.getEstimatedDistanceM() : 0) / 1000.0;
            dto.setEstimatedDistanceKm(BigDecimal.valueOf(distKm).setScale(1, RoundingMode.HALF_UP).doubleValue());
            dto.setEstimatedDurationMinutes(
                    (trip.getEstimatedDurationS() != null ? trip.getEstimatedDurationS() : 0) / 60);

            // Customer Info
            if (trip.getCustomerId() != null) {
                userRepository.findById(trip.getCustomerId()).ifPresent(user -> {
                    dto.setCustomerName(user.getFullName());
                    dto.setCustomerPhone(user.getPhoneNumber());
                });
            }

            // Driver Info
            if (trip.getDriverId() != null) {
                driverProfileRepository.findById(trip.getDriverId()).ifPresent(profile -> {
                    Vehicle vehicle = trip.getVehicleId() != null
                            ? vehicleRepository.findById(trip.getVehicleId()).orElse(null)
                            : null;
                    dto.setDriver(buildDriverSummary(profile, vehicle));
                });
            }

            // Tracking info from Redis
            if (tripTrackingRedisService != null) {
                Map<String, String> tracking = tripTrackingRedisService.getTracking(trip.getId());
                if (!tracking.isEmpty()) {
                    if (tracking.containsKey("driverLat"))
                        dto.setDriverLat(Double.parseDouble(tracking.get("driverLat")));
                    if (tracking.containsKey("driverLng"))
                        dto.setDriverLng(Double.parseDouble(tracking.get("driverLng")));
                    if (tracking.containsKey("bearing"))
                        dto.setBearing(Double.parseDouble(tracking.get("bearing")));
                    if (tracking.containsKey("speedKmh"))
                        dto.setSpeedKmh(Double.parseDouble(tracking.get("speedKmh")));
                    if (tracking.containsKey("batteryPercent"))
                        dto.setBatteryPercent(Integer.parseInt(tracking.get("batteryPercent")));
                    if (tracking.containsKey("etaSeconds"))
                        dto.setEtaSeconds(Integer.parseInt(tracking.get("etaSeconds")));
                    if (tracking.containsKey("distanceRemainingM"))
                        dto.setDistanceRemainingM(Integer.parseInt(tracking.get("distanceRemainingM")));
                    if (tracking.containsKey("phase"))
                        dto.setPhase(tracking.get("phase"));
                    if (tracking.containsKey("lastPingEpoch"))
                        dto.setLastPingEpoch(Long.parseLong(tracking.get("lastPingEpoch")));
                }
                String polyline = tripTrackingRedisService.getRoutePolyline(trip.getId());
                dto.setRoutePolyline(polyline);
            }

            // Fallback for driver coordinates if redis has not received a ping yet
            if (dto.getDriverLat() == null && dto.getPickupLat() != null) {
                dto.setDriverLat(dto.getPickupLat());
                dto.setDriverLng(dto.getPickupLng());
            }

            // Vị trí hành khách: đứng tại điểm đón trước khi lên xe, và đi cùng xe khi
            // IN_TRIP
            if (trip.getStatus() == TripStatus.IN_TRIP) {
                dto.setCustomerLat(dto.getDriverLat());
                dto.setCustomerLng(dto.getDriverLng());
            } else {
                dto.setCustomerLat(dto.getPickupLat());
                dto.setCustomerLng(dto.getPickupLng());
            }

            // Trạng thái mô phỏng di chuyển (1 phút = 1 giây)
            if (tripDemoSimulationService != null) {
                dto.setSimulation(tripDemoSimulationService.getStatus(trip.getId()));
            }

            return dto;
        }).toList();
    }

    /**
     * SPRINT 3 PHASE 4: Operations KPI Cards stats for Today
     */
    public TodayTripStatsDto getTodayTripStats() {
        Instant startOfDay = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"))
                .atStartOfDay(java.time.ZoneId.of("Asia/Ho_Chi_Minh"))
                .toInstant();

        List<Trip> tripsToday = tripRepository.findTripsToday(startOfDay);

        long activeCount = tripsToday.stream()
                .filter(t -> t.getStatus() == TripStatus.DRIVER_ARRIVING ||
                        t.getStatus() == TripStatus.ARRIVED ||
                        t.getStatus() == TripStatus.IN_TRIP ||
                        t.getStatus() == TripStatus.MATCHED)
                .count();

        long completedCount = tripsToday.stream()
                .filter(t -> t.getStatus() == TripStatus.COMPLETED)
                .count();

        // Calculate average pickup time (from matchedAt to arrivedPickupAt)
        List<Long> pickupTimesSeconds = tripsToday.stream()
                .filter(t -> t.getMatchedAt() != null && t.getArrivedPickupAt() != null
                        && !t.getArrivedPickupAt().isBefore(t.getMatchedAt()))
                .map(t -> java.time.Duration.between(t.getMatchedAt(), t.getArrivedPickupAt()).getSeconds())
                .filter(s -> s > 0 && s < 3600)
                .toList();

        long avgPickupSec = pickupTimesSeconds.isEmpty() ? 0
                : (long) pickupTimesSeconds.stream().mapToLong(Long::longValue).average().orElse(0.0);
        double avgPickupMin = BigDecimal.valueOf(avgPickupSec / 60.0).setScale(1, RoundingMode.HALF_UP).doubleValue();

        // Calculate total km and CO2
        double totalKm = tripsToday.stream()
                .mapToDouble(t -> {
                    if (t.getActualDistanceM() != null && t.getActualDistanceM() > 0) {
                        return t.getActualDistanceM() / 1000.0;
                    } else if (t.getEstimatedDistanceM() != null) {
                        return t.getEstimatedDistanceM() / 1000.0;
                    }
                    return 0.0;
                })
                .sum();
        totalKm = BigDecimal.valueOf(totalKm).setScale(1, RoundingMode.HALF_UP).doubleValue();

        BigDecimal co2Grams = tripsToday.stream()
                .map(t -> t.getCo2SavedGrams() != null ? t.getCo2SavedGrams() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        double co2Kg = co2Grams.divide(BigDecimal.valueOf(1000), 2, RoundingMode.HALF_UP).doubleValue();

        return new TodayTripStatsDto(
                activeCount,
                avgPickupMin,
                avgPickupSec,
                totalKm,
                co2Grams,
                co2Kg,
                completedCount);
    }

    public List<TripResponseDto> getAllTrips() {
        return tripRepository.findAll(
                org.springframework.data.domain.Sort.by(
                        org.springframework.data.domain.Sort.Direction.DESC, "requestedAt"))
                .stream()
                .map(this::mapToTripResponse)
                .toList();
    }

    // ==========================================
    // SPRINT 3 PHASE 1: TRIP EXECUTION METHODS
    // ==========================================

    /**
     * 1. Driver starts moving to pickup point (MATCHED -> DRIVER_ARRIVING).
     */
    @Transactional
    public DriverArrivingResponseDto startArriving(UUID driverId, UUID tripId) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chuyến đi với ID: " + tripId));

        if (!driverId.equals(trip.getDriverId())) {
            throw new BadRequestException("Cuốc xe này không thuộc quyền quản lý của bạn.");
        }

        if (trip.getStatus() != TripStatus.MATCHED) {
            throw new BadRequestException("Cuốc xe không ở trạng thái cho phép bắt đầu di chuyển (status hiện tại: "
                    + trip.getStatus() + ")");
        }

        // Determine driver's current coordinates (check latest location + driver:meta
        // from Swagger/GEO)
        double[] resolved = resolveDriverLocation(driverId, trip.getPickupLat(), trip.getPickupLng());
        double driverLat = resolved[0];
        double driverLng = resolved[1];

        // Call RoutingService (driverLocation -> pickup)
        RoutingResultDto route = routingService.getRoute(
                driverLat, driverLng,
                trip.getPickupLat(), trip.getPickupLng(),
                trip.getVehicleType().name());

        // Update trip status
        trip.setStatus(TripStatus.DRIVER_ARRIVING);
        tripRepository.save(trip);

        // Ensure driver is removed from available GEO pool
        driverGeoRepository.removeLocation(driverId, trip.getVehicleType());

        // Create Redis tracking hash & save polyline
        tripTrackingRedisService.createTracking(
                tripId, driverId, driverLat, driverLng,
                "DRIVER_ARRIVING", route.getDurationS(), route.getDistanceM());
        if (route.getPolyline() != null && !route.getPolyline().isEmpty()) {
            tripTrackingRedisService.saveRoutePolyline(tripId, route.getPolyline());
        }

        // Get driver & customer info
        DriverProfile profile = driverProfileRepository.findById(driverId).orElse(null);
        Vehicle vehicle = trip.getVehicleId() != null ? vehicleRepository.findById(trip.getVehicleId()).orElse(null)
                : null;
        DriverSummaryDto driverSummary = profile != null ? buildDriverSummary(profile, vehicle) : null;

        User customer = userRepository.findById(trip.getCustomerId()).orElse(null);
        String customerName = customer != null ? customer.getFullName() : "Khách hàng";
        String customerPhone = customer != null ? customer.getPhoneNumber() : "";

        // WebSocket broadcast to /topic/trip/{tripId}
        Map<String, Object> wsPayload = new HashMap<>();
        wsPayload.put("tripId", tripId);
        wsPayload.put("status", "DRIVER_ARRIVING");
        wsPayload.put("message", "Tài xế đang trên đường đến đón bạn!");
        wsPayload.put("driver", driverSummary);
        wsPayload.put("routing", route);
        wsPayload.put("timestamp", Instant.now());
        messagingTemplate.convertAndSend("/topic/trip/" + tripId, wsPayload);

        log.info("Driver {} started arriving for trip {}", driverId, tripId);

        // Đảm bảo chặng 1 mô phỏng sẵn sàng ở trạng thái PAUSED (không ghi đè nếu đã
        // khởi tạo)
        if (tripDemoSimulationService != null && trip.getPickupLat() != null && trip.getPickupLng() != null) {
            final double fDriverLat = driverLat;
            final double fDriverLng = driverLng;
            final double fPickupLat = trip.getPickupLat();
            final double fPickupLng = trip.getPickupLng();
            final String fVehicleType = trip.getVehicleType().name();
            final String fPoly = route.getPolyline();
            final Integer fDist = route.getDistanceM();
            final Integer fDur = route.getDurationS();
            runAfterCommit(() -> tripDemoSimulationService.prepareLegPaused(
                    tripId, driverId, fVehicleType, "DRIVER_ARRIVING",
                    fDriverLat, fDriverLng, fPickupLat, fPickupLng, fPickupLat, fPickupLng,
                    fPoly, fDist, fDur));
        }

        return new DriverArrivingResponseDto(
                tripId,
                "DRIVER_ARRIVING",
                route,
                new DriverArrivingResponseDto.LocationInfo(trip.getPickupAddress(), trip.getPickupLat(),
                        trip.getPickupLng()),
                new DriverArrivingResponseDto.CustomerInfo(customerName, customerPhone));
    }

    /**
     * 2. Driver arrives at pickup location (DRIVER_ARRIVING -> ARRIVED).
     */
    @Transactional
    public DriverArriveResponseDto arriveAtPickup(UUID driverId, UUID tripId) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chuyến đi với ID: " + tripId));

        if (!driverId.equals(trip.getDriverId())) {
            throw new BadRequestException("Cuốc xe này không thuộc quyền quản lý của bạn.");
        }

        if (trip.getStatus() != TripStatus.DRIVER_ARRIVING && trip.getStatus() != TripStatus.MATCHED) {
            throw new BadRequestException(
                    "Cuốc xe không ở trạng thái đang đến đón (status hiện tại: " + trip.getStatus() + ")");
        }

        // Verify distance <= 200m if location is available in Redis
        verifyDriverWithinManualGeofence(
                driverId, tripId, trip.getPickupLat(), trip.getPickupLng(),
                "điểm đón", "xác nhận đã đến");

        boolean wasMatched = trip.getStatus() == TripStatus.MATCHED;
        Instant arrivedAt = Instant.now();
        trip.setStatus(TripStatus.ARRIVED);
        trip.setArrivedPickupAt(arrivedAt);
        tripRepository.save(trip);

        if (tripDemoSimulationService != null) {
            tripDemoSimulationService.stopSimulation(tripId);
        }
        if (wasMatched) {
            driverGeoRepository.removeLocation(driverId, trip.getVehicleType());
            tripTrackingRedisService.createTracking(
                    tripId, driverId, trip.getPickupLat(), trip.getPickupLng(),
                    "ARRIVED", 0, 0);
        } else {
            tripTrackingRedisService.updateDriverLocation(
                    tripId, driverId, trip.getPickupLat(), trip.getPickupLng(),
                    0.0, 0.0, 92, 0, 0);
            tripTrackingRedisService.updatePhase(tripId, "ARRIVED");
        }

        User customer = userRepository.findById(trip.getCustomerId()).orElse(null);
        String customerName = customer != null ? customer.getFullName() : "Khách hàng";
        String customerPhone = customer != null ? customer.getPhoneNumber() : "";

        // WebSocket broadcast
        Map<String, Object> wsPayload = new HashMap<>();
        wsPayload.put("tripId", tripId);
        wsPayload.put("status", "ARRIVED");
        wsPayload.put("message", "Tài xế đã đến điểm đón! Vui lòng ra xe.");
        wsPayload.put("arrivedAt", arrivedAt);
        wsPayload.put("waitingTimeoutSeconds", 300);
        wsPayload.put("timestamp", Instant.now());
        messagingTemplate.convertAndSend("/topic/trip/" + tripId, wsPayload);

        if (notificationModuleApi != null) {
            notificationModuleApi.notifyUser(
                    trip.getCustomerId(),
                    "DRIVER_ARRIVED",
                    "Tài xế đã đến điểm đón!",
                    "Tài xế đang chờ bạn tại " + trip.getPickupAddress() + ". Vui lòng ra xe trong vòng 5 phút.",
                    Map.of("tripId", tripId.toString(), "tripCode", trip.getTripCode())
            );
        }

        log.info("Driver {} arrived at pickup for trip {}", driverId, tripId);

        return new DriverArriveResponseDto(
                tripId,
                "ARRIVED",
                arrivedAt,
                300,
                customerName,
                customerPhone);
    }

    /**
     * Automatic arrival triggered by Geofence (≤ 50m) during location update.
     */
    @Transactional
    public DriverArriveResponseDto autoArriveAtPickup(UUID tripId) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chuyến đi với ID: " + tripId));

        if (trip.getStatus() != TripStatus.DRIVER_ARRIVING && trip.getStatus() != TripStatus.MATCHED) {
            log.debug("Auto arrive skipped: trip {} is already in status {}", tripId, trip.getStatus());
            return null;
        }

        boolean wasMatched = trip.getStatus() == TripStatus.MATCHED;
        Instant arrivedAt = Instant.now();
        trip.setStatus(TripStatus.ARRIVED);
        trip.setArrivedPickupAt(arrivedAt);
        tripRepository.save(trip);

        if (wasMatched && trip.getDriverId() != null) {
            driverGeoRepository.removeLocation(trip.getDriverId(), trip.getVehicleType());
            tripTrackingRedisService.createTracking(
                    tripId, trip.getDriverId(), trip.getPickupLat(), trip.getPickupLng(),
                    "ARRIVED", 0, 0);
        } else {
            tripTrackingRedisService.updatePhase(tripId, "ARRIVED");
        }

        User customer = userRepository.findById(trip.getCustomerId()).orElse(null);
        String customerName = customer != null ? customer.getFullName() : "Khách hàng";
        String customerPhone = customer != null ? customer.getPhoneNumber() : "";

        // WebSocket broadcast
        Map<String, Object> wsPayload = new HashMap<>();
        wsPayload.put("tripId", tripId);
        wsPayload.put("status", "ARRIVED");
        wsPayload.put("message", "Tài xế đã đến điểm đón! Vui lòng ra xe.");
        wsPayload.put("arrivedAt", arrivedAt);
        wsPayload.put("waitingTimeoutSeconds", 300);
        wsPayload.put("timestamp", Instant.now());
        messagingTemplate.convertAndSend("/topic/trip/" + tripId, wsPayload);

        log.info("Geofence auto-arrived triggered for trip {}", tripId);

        return new DriverArriveResponseDto(
                tripId,
                "ARRIVED",
                arrivedAt,
                300,
                customerName,
                customerPhone);
    }

    /**
     * 3. Driver starts the trip with customer on board (ARRIVED -> IN_TRIP).
     */
    @Transactional
    public DriverStartTripResponseDto startTrip(UUID driverId, UUID tripId) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chuyến đi với ID: " + tripId));

        if (!driverId.equals(trip.getDriverId())) {
            throw new BadRequestException("Cuốc xe này không thuộc quyền quản lý của bạn.");
        }

        if (trip.getStatus() != TripStatus.ARRIVED) {
            throw new BadRequestException(
                    "Cuốc xe chưa ở trạng thái đã đến điểm đón (status hiện tại: " + trip.getStatus() + ")");
        }

        // Calculate route from pickup to dropoff
        RoutingResultDto route = routingService.getRoute(
                trip.getPickupLat(), trip.getPickupLng(),
                trip.getDropoffLat(), trip.getDropoffLng(),
                trip.getVehicleType().name());

        Instant startedAt = Instant.now();
        trip.setStatus(TripStatus.IN_TRIP);
        trip.setStartedTripAt(startedAt);
        tripRepository.save(trip);

        tripTrackingRedisService.updateDriverLocation(
                tripId, driverId, trip.getPickupLat(), trip.getPickupLng(),
                0.0, 0.0, 92, route.getDurationS(), route.getDistanceM());
        tripTrackingRedisService.updatePhase(tripId, "IN_TRIP");
        if (route.getPolyline() != null && !route.getPolyline().isEmpty()) {
            tripTrackingRedisService.saveRoutePolyline(tripId, route.getPolyline());
        }

        // WebSocket broadcast
        Map<String, Object> wsPayload = new HashMap<>();
        wsPayload.put("tripId", tripId);
        wsPayload.put("status", "IN_TRIP");
        wsPayload.put("message", "Chuyến đi đã bắt đầu! Cùng di chuyển xanh nào!");
        wsPayload.put("routing", route);
        wsPayload.put("startedAt", startedAt);
        wsPayload.put("timestamp", Instant.now());
        messagingTemplate.convertAndSend("/topic/trip/" + tripId, wsPayload);

        log.info("Driver {} started trip {}", driverId, tripId);

        // Khởi tạo chặng 2 mô phỏng (điểm đón -> điểm trả, 1 phút = 1 giây) ở trạng
        // thái TẠM DỪNG mặc định
        if (tripDemoSimulationService != null && trip.getPickupLat() != null && trip.getDropoffLat() != null) {
            final UUID simTripId = tripId;
            final UUID simDriverId = driverId;
            final String simVehicleType = trip.getVehicleType().name();
            final double pLat = trip.getPickupLat();
            final double pLng = trip.getPickupLng();
            final double dLat = trip.getDropoffLat();
            final double dLng = trip.getDropoffLng();
            final String simPolyline = route.getPolyline();
            final Integer simDistanceM = route.getDistanceM();
            final Integer simDurationS = route.getDurationS();

            runAfterCommit(() -> tripDemoSimulationService.prepareLegPaused(
                    simTripId, simDriverId, simVehicleType, "IN_TRIP",
                    pLat, pLng, pLat, pLng, dLat, dLng,
                    simPolyline, simDistanceM, simDurationS));
        }

        return new DriverStartTripResponseDto(
                tripId,
                "IN_TRIP",
                startedAt,
                route,
                new DriverStartTripResponseDto.LocationInfo(trip.getDropoffAddress(), trip.getDropoffLat(),
                        trip.getDropoffLng()));
    }

    /**
     * 4. Driver completes the trip at dropoff location (IN_TRIP -> COMPLETED).
     */
    @Transactional
    public TripCompleteSummaryDto completeTrip(UUID driverId, UUID tripId) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chuyến đi với ID: " + tripId));

        if (!driverId.equals(trip.getDriverId())) {
            throw new BadRequestException("Cuốc xe này không thuộc quyền quản lý của bạn.");
        }

        if (trip.getStatus() != TripStatus.IN_TRIP) {
            throw new BadRequestException(
                    "Cuốc xe không ở trạng thái đang chở khách (status hiện tại: " + trip.getStatus() + ")");
        }

        // Verify driver is within <= 200m of dropoff location before allowing completion
        verifyDriverWithinManualGeofence(
                driverId, tripId, trip.getDropoffLat(), trip.getDropoffLng(),
                "điểm trả", "hoàn thành chuyến đi");

        Instant completedAt = Instant.now();

        // 1. Query MongoDB GPS points for phase IN_TRIP
        List<TripGpsPoint> points = gpsTelemetryService.getPointsByTripAndPhase(tripId.toString(), "IN_TRIP");

        // 2. Calculate actual distance using ActualDistanceCalculator with noise
        // filtering
        int rawDistanceM = actualDistanceCalculator.calculateActualDistance(points);
        int estDistanceM = trip.getEstimatedDistanceM() != null ? trip.getEstimatedDistanceM() : 0;
        int finalDistanceM = rawDistanceM > 0
                ? actualDistanceCalculator.getFallbackDistance(rawDistanceM, estDistanceM)
                : estDistanceM;

        // 3. Calculate actual duration in seconds
        int actualDurationS = trip.getStartedTripAt() != null
                ? (int) Duration.between(trip.getStartedTripAt(), completedAt).getSeconds()
                : (trip.getEstimatedDurationS() != null ? trip.getEstimatedDurationS() : 0);

        // 4. Calculate CO2 saved
        double distanceKm = finalDistanceM / 1000.0;
        CarbonEstimateDto carbon = carbonEstimateService.estimateCarbon(trip.getVehicleType(), distanceKm);
        BigDecimal co2SavedGrams = carbon.getCo2SavedGrams();

        // 5. Update Trip entity
        trip.setActualDistanceM(finalDistanceM);
        trip.setActualDurationS(actualDurationS);
        trip.setCo2SavedGrams(co2SavedGrams);
        trip.setStatus(TripStatus.COMPLETED);
        trip.setCompletedAt(completedAt);
        if (trip.getFareAmount() != null) {
            BigDecimal disc = trip.getDiscountAmount() != null ? trip.getDiscountAmount() : BigDecimal.ZERO;
            trip.setFinalAmount(trip.getFareAmount().subtract(disc).max(BigDecimal.ZERO));
        }
        Trip savedTrip = tripRepository.save(trip);

        if (incentiveModuleApi != null && savedTrip.getVoucherRedemptionId() != null) {
            incentiveModuleApi.markVoucherUsedForTrip(tripId);
        }
        if (pricingModuleApi != null && savedTrip.getPromoCampaignId() != null) {
            pricingModuleApi.markPromoUsedForTrip(tripId);
        }

        // 6. Update Driver Profile: total_trips_completed += 1 and total CO2 saved
        DriverProfile driverProfile = driverProfileRepository.findById(driverId).orElse(null);
        String driverName = "Tài xế";
        if (driverProfile != null) {
            int completedCount = driverProfile.getTotalTripsCompleted() != null
                    ? driverProfile.getTotalTripsCompleted() + 1
                    : 1;
            driverProfile.setTotalTripsCompleted(completedCount);

            BigDecimal co2Kg = co2SavedGrams.divide(BigDecimal.valueOf(1000), 3, RoundingMode.HALF_UP);
            BigDecimal totalCo2 = driverProfile.getTotalCo2SavedKg() != null
                    ? driverProfile.getTotalCo2SavedKg().add(co2Kg)
                    : co2Kg;
            driverProfile.setTotalCo2SavedKg(totalCo2);
            driverProfileRepository.save(driverProfile);

            User driverUser = userRepository.findById(driverProfile.getUserId()).orElse(null);
            if (driverUser != null) {
                driverName = driverUser.getFullName();
            }
        }

        // 7. Calculate driver earnings on gross fare_amount using configured commission
        // rate
        BigDecimal grossAmount = savedTrip.getFareAmount() != null ? savedTrip.getFareAmount()
                : savedTrip.getFinalAmount();
        BigDecimal commissionRate = platformSettingsService != null
                ? platformSettingsService.getCommissionRate()
                : new BigDecimal("0.20");
        BigDecimal platformFee = grossAmount.multiply(commissionRate).setScale(0, RoundingMode.HALF_UP);
        BigDecimal netEarnings = grossAmount.subtract(platformFee);

        // 8. Clean up Redis tracking & restore driver to available GEO pool
        if (tripDemoSimulationService != null) {
            tripDemoSimulationService.stopSimulation(tripId);
        }
        tripTrackingRedisService.deleteTracking(tripId, driverId);
        tripTrackingRedisService.saveDriverLatestLocation(
                driverId, trip.getDropoffLat(), trip.getDropoffLng(), 0.0, 0.0, 100);
        if (trip.getCustomerId() != null) {
            tripTrackingRedisService.saveCustomerLatestLocation(
                    trip.getCustomerId(), trip.getDropoffLat(), trip.getDropoffLng(), "TRIP_DROPOFF");
        }
        driverGeoRepository.updateLocation(
                driverId,
                trip.getVehicleType(),
                trip.getDropoffLat(),
                trip.getDropoffLng(),
                100);

        // 9. Customer details
        User customer = userRepository.findById(trip.getCustomerId()).orElse(null);
        String customerName = customer != null ? customer.getFullName() : "Khách hàng";

        // 10. Build summary DTO
        TripCompleteSummaryDto.TripSummaryDetail summaryDetail = new TripCompleteSummaryDto.TripSummaryDetail();
        summaryDetail.setTripCode(savedTrip.getTripCode());
        summaryDetail.setPickupAddress(savedTrip.getPickupAddress());
        summaryDetail.setDropoffAddress(savedTrip.getDropoffAddress());
        summaryDetail.setEstimatedDistanceM(savedTrip.getEstimatedDistanceM());
        summaryDetail.setActualDistanceM(finalDistanceM);
        summaryDetail.setEstimatedDurationS(savedTrip.getEstimatedDurationS());
        summaryDetail.setActualDurationS(actualDurationS);
        summaryDetail.setFareAmountVnd(savedTrip.getFareAmount());
        summaryDetail.setFinalAmountVnd(savedTrip.getFinalAmount());
        summaryDetail
                .setPaymentMethod(savedTrip.getPaymentMethod() != null ? savedTrip.getPaymentMethod().name() : "CASH");
        summaryDetail.setPaymentStatus(
                savedTrip.getPaymentStatus() != null ? savedTrip.getPaymentStatus().name() : "PENDING");
        summaryDetail.setCo2SavedGrams(co2SavedGrams);
        summaryDetail.setCustomerName(customerName);
        summaryDetail.setDriverName(driverName);

        TripCompleteSummaryDto.DriverEarningsDetail earningsDetail = new TripCompleteSummaryDto.DriverEarningsDetail(
                grossAmount, platformFee, netEarnings);

        TripCompleteSummaryDto responseDto = new TripCompleteSummaryDto(
                tripId,
                savedTrip.getTripCode(),
                "COMPLETED",
                completedAt,
                summaryDetail,
                earningsDetail);

        // 11. WebSocket broadcast to /topic/trip/{tripId}
        Map<String, Object> wsPayload = new HashMap<>();
        wsPayload.put("tripId", tripId);
        wsPayload.put("status", "COMPLETED");
        wsPayload.put("message", "Chuyến đi hoàn thành! Cảm ơn bạn đã đi xe điện xanh!");
        wsPayload.put("tripSummary", summaryDetail);
        wsPayload.put("driverEarnings", earningsDetail);
        wsPayload.put("completedAt", completedAt);

        if (notificationModuleApi != null) {
            double pcc = co2SavedGrams != null ? co2SavedGrams.doubleValue() / 1000.0 : 0.0;
            int ecoPts = co2SavedGrams != null ? (int) Math.floor(co2SavedGrams.doubleValue() / 100.0) : 0;
            notificationModuleApi.notifyUser(
                    trip.getCustomerId(),
                    "TRIP_COMPLETED_CARBON",
                    "Hoàn thành chuyến đi xanh #" + savedTrip.getTripCode() + "!",
                    String.format("Bạn vừa cắt giảm %.1fg CO₂ (+%.3f PCC, +%d EcoPoints). Mở Chứng nhận Xanh ngay!",
                            co2SavedGrams != null ? co2SavedGrams.doubleValue() : 0.0, pcc, ecoPts),
                    Map.of("tripId", tripId.toString(), "tripCode", savedTrip.getTripCode())
            );
        }
        wsPayload.put("timestamp", Instant.now());
        messagingTemplate.convertAndSend("/topic/trip/" + tripId, wsPayload);

        // 12. Publish TripCompletedEvent to RabbitMQ
        TripCompletedEvent completedEvent = new TripCompletedEvent(
                savedTrip.getId(),
                savedTrip.getTripCode(),
                savedTrip.getCustomerId(),
                savedTrip.getDriverId(),
                savedTrip.getVehicleId(),
                savedTrip.getVehicleType().name(),
                savedTrip.getEstimatedDistanceM(),
                savedTrip.getActualDistanceM(),
                savedTrip.getEstimatedDurationS(),
                savedTrip.getActualDurationS(),
                savedTrip.getFareAmount(),
                savedTrip.getFinalAmount(),
                savedTrip.getPaymentMethod() != null ? savedTrip.getPaymentMethod().name() : "CASH",
                savedTrip.getCo2SavedGrams(),
                savedTrip.getStartedTripAt(),
                savedTrip.getCompletedAt());

        if (outboxService != null) {
            outboxService.recordEvent(
                    "TRIP",
                    savedTrip.getId().toString(),
                    RabbitMQConfig.ROUTING_KEY_TRIP_COMPLETED,
                    completedEvent);
            log.info("Recorded TripCompletedEvent to Outbox for trip {}", tripId);
        } else {
            try {
                rabbitTemplate.convertAndSend(
                        RabbitMQConfig.EXCHANGE_NAME,
                        RabbitMQConfig.ROUTING_KEY_TRIP_COMPLETED,
                        completedEvent);
                log.info("Published TripCompletedEvent to RabbitMQ for trip {}", tripId);
            } catch (Exception e) {
                log.warn("Failed to publish TripCompletedEvent to RabbitMQ: {}", e.getMessage());
            }
        }

        log.info("Trip {} completed successfully. Actual dist: {}m, CO2 saved: {}g", tripId, finalDistanceM,
                co2SavedGrams);
        return responseDto;
    }

    /**
     * 5. Driver cancels the trip (DRIVER_ARRIVING or ARRIVED -> CANCELLED).
     */
    @Transactional
    public DriverCancelResponseDto cancelByDriver(UUID driverId, UUID tripId, String reason) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chuyến đi với ID: " + tripId));

        if (!driverId.equals(trip.getDriverId())) {
            throw new BadRequestException("Cuốc xe này không thuộc quyền quản lý của bạn.");
        }

        if (trip.getStatus() == TripStatus.IN_TRIP) {
            throw new BadRequestException("Không thể hủy cuốc xe khi đang chở khách.");
        }

        if (trip.getStatus() != TripStatus.DRIVER_ARRIVING && trip.getStatus() != TripStatus.ARRIVED) {
            throw new BadRequestException(
                    "Cuốc xe không ở trạng thái cho phép hủy (status hiện tại: " + trip.getStatus() + ")");
        }

        boolean isPenalized = trip.getStatus() == TripStatus.DRIVER_ARRIVING;

        trip.setStatus(TripStatus.CANCELLED);
        trip.setCancelledBy("DRIVER");
        trip.setCancelReason(reason != null ? reason : "Tài xế hủy cuốc");
        tripRepository.save(trip);

        if (incentiveModuleApi != null && trip.getVoucherRedemptionId() != null) {
            incentiveModuleApi.releaseVoucherForCancelledTrip(tripId);
        }
        if (pricingModuleApi != null && trip.getPromoCampaignId() != null) {
            pricingModuleApi.releasePromoForCancelledTrip(tripId);
        }

        // Clean up Redis & return driver to pool
        if (tripDemoSimulationService != null) {
            tripDemoSimulationService.stopSimulation(tripId);
        }
        tripTrackingRedisService.deleteTracking(tripId, driverId);
        driverGeoRepository.updateLocation(
                driverId,
                trip.getVehicleType(),
                trip.getPickupLat(),
                trip.getPickupLng(),
                100);

        // WebSocket broadcast
        TripStatusUpdateDto updateDto = new TripStatusUpdateDto();
        updateDto.setTripId(tripId);
        updateDto.setStatus(TripStatus.CANCELLED);
        updateDto.setMessage("Chuyến đi đã bị hủy bởi tài xế: " + trip.getCancelReason());
        updateDto.setCancelledBy("DRIVER");
        messagingTemplate.convertAndSend("/topic/trip/" + tripId, updateDto);

        if (notificationModuleApi != null) {
            notificationModuleApi.notifyUser(
                    trip.getCustomerId(),
                    "TRIP_CANCELLED_BY_DRIVER",
                    "Chuyến #" + trip.getTripCode() + " đã bị tài xế hủy",
                    "Lý do: " + (trip.getCancelReason() != null ? trip.getCancelReason() : "Tài xế hủy cuốc")
                            + ". Bạn có thể đặt lại xe điện khác ngay.",
                    Map.of("tripId", tripId.toString(), "tripCode", trip.getTripCode())
            );
        }

        log.info("Driver {} cancelled trip {}: {}", driverId, tripId, reason);

        return new DriverCancelResponseDto(
                tripId,
                "CANCELLED",
                "DRIVER",
                trip.getCancelReason(),
                isPenalized);
    }

    /**
     * Get current trip tracking state (used by Customer REST fallback).
     */
    public TripTrackingDto getTripTrackingState(UUID tripId) {
        return getTripTrackingState(tripId, null);
    }

    public TripTrackingDto getTripTrackingState(UUID tripId, com.greenmobility.common.security.UserPrincipal caller) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chuyến đi với ID: " + tripId));
        assertTripAccess(trip, caller);

        TripTrackingDto dto = new TripTrackingDto();
        dto.setTripId(trip.getId().toString());
        dto.setTripCode(trip.getTripCode());
        dto.setStatus(trip.getStatus().name());

        if (trip.getDriverId() != null) {
            DriverProfile profile = driverProfileRepository.findById(trip.getDriverId()).orElse(null);
            Vehicle vehicle = trip.getVehicleId() != null ? vehicleRepository.findById(trip.getVehicleId()).orElse(null)
                    : null;
            if (profile != null) {
                dto.setDriver(buildDriverSummary(profile, vehicle));
            }
        }

        Map<String, String> tracking = tripTrackingRedisService.getTracking(tripId);
        if (tracking.isEmpty() && tripDemoSimulationService != null
                && (trip.getStatus() == TripStatus.MATCHED || trip.getStatus() == TripStatus.DRIVER_ARRIVING
                        || trip.getStatus() == TripStatus.IN_TRIP)) {
            tripDemoSimulationService.getStatus(tripId);
            tracking = tripTrackingRedisService.getTracking(tripId);
        }
        TripTrackingDto.TrackingData trackingData = new TripTrackingDto.TrackingData();
        if (!tracking.isEmpty()) {
            if (tracking.containsKey("driverLat"))
                trackingData.setDriverLat(Double.parseDouble(tracking.get("driverLat")));
            if (tracking.containsKey("driverLng"))
                trackingData.setDriverLng(Double.parseDouble(tracking.get("driverLng")));
            if (tracking.containsKey("bearing"))
                trackingData.setBearing(Double.parseDouble(tracking.get("bearing")));
            if (tracking.containsKey("speedKmh"))
                trackingData.setSpeedKmh(Double.parseDouble(tracking.get("speedKmh")));
            if (tracking.containsKey("batteryPercent"))
                trackingData.setBatteryPercent(Integer.parseInt(tracking.get("batteryPercent")));
            if (tracking.containsKey("etaSeconds"))
                trackingData.setEtaSeconds(Integer.parseInt(tracking.get("etaSeconds")));
            if (tracking.containsKey("distanceRemainingM"))
                trackingData.setDistanceRemainingM(Integer.parseInt(tracking.get("distanceRemainingM")));
            if (tracking.containsKey("phase"))
                trackingData.setPhase(tracking.get("phase"));
        } else {
            double[] resolved = trip.getDriverId() != null
                    ? resolveDriverLocation(trip.getDriverId(), trip.getPickupLat(), trip.getPickupLng())
                    : new double[] { trip.getPickupLat(), trip.getPickupLng() };
            trackingData.setDriverLat(resolved[0]);
            trackingData.setDriverLng(resolved[1]);
            trackingData.setPhase(trip.getStatus().name());
        }

        String polyline = tripTrackingRedisService.getRoutePolyline(tripId);
        trackingData.setRoutePolyline(polyline);
        trackingData.setLastUpdatedAt(Instant.now());
        dto.setTracking(trackingData);

        dto.setPickup(
                new TripTrackingDto.LocationDto(trip.getPickupAddress(), trip.getPickupLat(), trip.getPickupLng()));
        dto.setDropoff(
                new TripTrackingDto.LocationDto(trip.getDropoffAddress(), trip.getDropoffLat(), trip.getDropoffLng()));

        return dto;
    }

    /**
     * Get route polyline and navigation steps for a trip.
     */
    public TripRouteResponseDto getTripRoute(UUID tripId) {
        return getTripRoute(tripId, null);
    }

    public TripRouteResponseDto getTripRoute(UUID tripId, com.greenmobility.common.security.UserPrincipal caller) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chuyến đi với ID: " + tripId));
        assertTripAccess(trip, caller);

        boolean isArriving = trip.getStatus() == TripStatus.MATCHED || trip.getStatus() == TripStatus.DRIVER_ARRIVING;

        double originLat;
        double originLng;
        String originLabel;
        double destLat;
        double destLng;
        String destLabel;

        if (isArriving) {
            Map<String, String> driverLoc = trip.getDriverId() != null
                    ? tripTrackingRedisService.getDriverLatestLocation(trip.getDriverId())
                    : Collections.emptyMap();

            if (driverLoc.containsKey("lat") && driverLoc.containsKey("lng")) {
                originLat = Double.parseDouble(driverLoc.get("lat"));
                originLng = Double.parseDouble(driverLoc.get("lng"));
            } else {
                originLat = trip.getPickupLat();
                originLng = trip.getPickupLng();
            }
            originLabel = "Vị trí tài xế";
            destLat = trip.getPickupLat();
            destLng = trip.getPickupLng();
            destLabel = trip.getPickupAddress();
        } else {
            originLat = trip.getPickupLat();
            originLng = trip.getPickupLng();
            originLabel = trip.getPickupAddress();
            destLat = trip.getDropoffLat();
            destLng = trip.getDropoffLng();
            destLabel = trip.getDropoffAddress();
        }

        RoutingResultDto route = routingService.getRoute(
                originLat, originLng, destLat, destLng, trip.getVehicleType().name());

        String cachedPolyline = tripTrackingRedisService.getRoutePolyline(tripId);
        String finalPolyline = (cachedPolyline != null && !cachedPolyline.isEmpty()) ? cachedPolyline
                : route.getPolyline();

        return new TripRouteResponseDto(
                tripId,
                trip.getStatus().name(),
                new TripRouteResponseDto.EndpointInfo(originLat, originLng, originLabel),
                new TripRouteResponseDto.EndpointInfo(destLat, destLng, destLabel),
                finalPolyline,
                route.getDistanceM(),
                route.getDurationS(),
                route.getSteps());
    }

    private TripResponseDto mapToTripResponse(Trip trip) {
        TripResponseDto dto = new TripResponseDto();
        dto.setTripId(trip.getId());
        dto.setTripCode(trip.getTripCode());
        dto.setStatus(trip.getStatus());
        dto.setVehicleType(trip.getVehicleType());
        dto.setPickupAddress(trip.getPickupAddress());
        dto.setPickupLat(trip.getPickupLat());
        dto.setPickupLng(trip.getPickupLng());
        dto.setDropoffAddress(trip.getDropoffAddress());
        dto.setDropoffLat(trip.getDropoffLat());
        dto.setDropoffLng(trip.getDropoffLng());
        dto.setFareAmountVnd(trip.getFareAmount());
        dto.setDiscountAmountVnd(trip.getDiscountAmount());
        dto.setFinalAmountVnd(trip.getFinalAmount());
        dto.setVoucherRedemptionId(trip.getVoucherRedemptionId());
        dto.setVoucherCode(trip.getVoucherCode());
        dto.setPromoCode(trip.getPromoCode());
        dto.setPaymentMethod(trip.getPaymentMethod());
        dto.setPaymentStatus(trip.getPaymentStatus());

        double distKm = (trip.getEstimatedDistanceM() != null ? trip.getEstimatedDistanceM() : 0) / 1000.0;
        dto.setEstimatedDistanceKm(BigDecimal.valueOf(distKm).setScale(1, RoundingMode.HALF_UP).doubleValue());
        dto.setEstimatedDurationMinutes((trip.getEstimatedDurationS() != null ? trip.getEstimatedDurationS() : 0) / 60);
        dto.setCo2SavedGrams(trip.getCo2SavedGrams());
        dto.setCancelReason(trip.getCancelReason());
        dto.setCancelledBy(trip.getCancelledBy());
        dto.setRequestedAt(trip.getRequestedAt());
        dto.setMatchedAt(trip.getMatchedAt());
        dto.setArrivedPickupAt(trip.getArrivedPickupAt());
        dto.setStartedTripAt(trip.getStartedTripAt());
        dto.setCompletedAt(trip.getCompletedAt());
        dto.setActualDistanceM(trip.getActualDistanceM());
        dto.setActualDurationS(trip.getActualDurationS());

        if (trip.getDriverId() != null) {
            DriverProfile profile = driverProfileRepository.findById(trip.getDriverId()).orElse(null);
            Vehicle vehicle = trip.getVehicleId() != null ? vehicleRepository.findById(trip.getVehicleId()).orElse(null)
                    : null;
            if (profile != null) {
                dto.setDriver(buildDriverSummary(profile, vehicle));
            }
        }

        return dto;
    }

    private DriverSummaryDto buildDriverSummary(DriverProfile profile, Vehicle vehicle) {
        User driverUser = userRepository.findById(profile.getUserId()).orElse(null);
        String name = driverUser != null ? driverUser.getFullName() : "Tài xế";
        String phone = driverUser != null ? driverUser.getPhoneNumber() : "";
        String avatar = driverUser != null ? driverUser.getAvatarUrl() : profile.getFacePortraitUrl();

        String model = vehicle != null ? (vehicle.getMake() + " " + vehicle.getModel()) : "Xe điện";
        String plate = vehicle != null ? vehicle.getLicensePlate() : "";

        Double currentLat = null;
        Double currentLng = null;
        double[] resolved = resolveDriverLocationOrNull(profile.getId());
        if (resolved != null) {
            currentLat = resolved[0];
            currentLng = resolved[1];
        }

        return new DriverSummaryDto(
                profile.getId(),
                name,
                phone,
                avatar,
                profile.getRatingAvg(),
                model,
                plate,
                currentLat,
                currentLng);
    }

    public TripSimulationStatusDto getTripSimulationStatus(UUID tripId,
            com.greenmobility.common.security.UserPrincipal caller) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chuyến đi với ID: " + tripId));
        assertTripAccess(trip, caller);
        if (tripDemoSimulationService == null) {
            TripSimulationStatusDto idle = new TripSimulationStatusDto();
            idle.setTripId(tripId);
            idle.setPhase("NONE");
            idle.setStatus("IDLE");
            return idle;
        }
        return tripDemoSimulationService.getStatus(tripId);
    }

    public TripSimulationStatusDto toggleTripSimulation(UUID tripId,
            com.greenmobility.common.security.UserPrincipal caller) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chuyến đi với ID: " + tripId));
        assertTripAccess(trip, caller);
        if (tripDemoSimulationService == null) {
            throw new BadRequestException("Dịch vụ mô phỏng chưa được kích hoạt.");
        }
        return tripDemoSimulationService.toggle(tripId);
    }

    public TripSimulationStatusDto startTripSimulation(UUID tripId,
            com.greenmobility.common.security.UserPrincipal caller) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chuyến đi với ID: " + tripId));
        assertTripAccess(trip, caller);
        if (tripDemoSimulationService == null) {
            throw new BadRequestException("Dịch vụ mô phỏng chưa được kích hoạt.");
        }
        return tripDemoSimulationService.startOrResume(tripId);
    }

    public TripSimulationStatusDto pauseTripSimulation(UUID tripId,
            com.greenmobility.common.security.UserPrincipal caller) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chuyến đi với ID: " + tripId));
        assertTripAccess(trip, caller);
        if (tripDemoSimulationService == null) {
            throw new BadRequestException("Dịch vụ mô phỏng chưa được kích hoạt.");
        }
        return tripDemoSimulationService.pause(tripId);
    }

    public Map<String, String> updateCustomerLocation(UUID customerId, double lat, double lng) {
        if (tripTrackingRedisService != null) {
            tripTrackingRedisService.saveCustomerLatestLocation(customerId, lat, lng);
            return tripTrackingRedisService.getCustomerLatestLocation(customerId);
        }
        return Map.of("lat", String.valueOf(lat), "lng", String.valueOf(lng));
    }

    public Map<String, String> getCustomerLocation(UUID customerId) {
        if (tripTrackingRedisService != null) {
            return tripTrackingRedisService.getCustomerLatestLocation(customerId);
        }
        return Map.of();
    }

    @Transactional(readOnly = true)
    public List<TripResponseDto> getCustomerTripHistory(UUID customerId, int limit) {
        int safeLimit = Math.max(1, Math.min(100, limit));
        return tripRepository.findByCustomerIdOrderByRequestedAtDesc(customerId).stream()
                .limit(safeLimit)
                .map(this::mapToTripResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<TripResponseDto> getDriverTripHistory(UUID driverUserId, int limit) {
        int safeLimit = Math.max(1, Math.min(100, limit));
        Optional<DriverProfile> profileOpt = driverProfileRepository.findByUserId(driverUserId);
        if (profileOpt.isEmpty()) {
            return List.of();
        }
        return tripRepository.findByDriverIdOrderByRequestedAtDesc(profileOpt.get().getId()).stream()
                .limit(safeLimit)
                .map(this::mapToTripResponse)
                .toList();
    }

    private void verifyDriverWithinManualGeofence(UUID driverId, UUID tripId,
                                                  Double targetLat, Double targetLng,
                                                  String targetLabel, String actionLabel) {
        if (targetLat == null || targetLng == null || geofenceService == null) {
            return;
        }
        double[] driverCoords = resolveDriverLocationForGeofence(driverId, tripId);
        if (driverCoords == null) {
            return;
        }
        double distance = geofenceService.calculateHaversineDistance(
                driverCoords[0], driverCoords[1], targetLat, targetLng
        );
        double maxDistance = geofenceService.getManualArriveMaxDistanceM() > 0
                ? geofenceService.getManualArriveMaxDistanceM()
                : GeofenceService.MANUAL_ARRIVE_MAX_DISTANCE_M;
        if (distance > maxDistance) {
            throw new BadRequestException(String.format(
                    "Bạn còn cách %s %.0fm. Vui lòng di chuyển đến gần hơn (≤ %.0fm) để %s.",
                    targetLabel, distance, maxDistance, actionLabel
            ));
        }
    }

    private double[] resolveDriverLocationForGeofence(UUID driverId, UUID tripId) {
        if (tripTrackingRedisService != null) {
            if (driverId != null) {
                Map<String, String> loc = tripTrackingRedisService.getDriverLatestLocation(driverId);
                if (loc != null && loc.containsKey("lat") && loc.containsKey("lng")) {
                    try {
                        return new double[]{Double.parseDouble(loc.get("lat")), Double.parseDouble(loc.get("lng"))};
                    } catch (NumberFormatException ignored) {}
                }
            }
            if (tripId != null) {
                Map<String, String> tracking = tripTrackingRedisService.getTracking(tripId);
                if (tracking != null && tracking.containsKey("driverLat") && tracking.containsKey("driverLng")) {
                    try {
                        return new double[]{
                                Double.parseDouble(tracking.get("driverLat")),
                                Double.parseDouble(tracking.get("driverLng"))
                        };
                    } catch (NumberFormatException ignored) {}
                }
            }
        }
        return resolveDriverLocationOrNull(driverId);
    }

    private double[] resolveDriverLocationOrNull(UUID driverId) {
        if (driverId == null)
            return null;
        if (tripTrackingRedisService != null) {
            Map<String, String> loc = tripTrackingRedisService.getDriverLatestLocation(driverId);
            if (loc.containsKey("lat") && loc.containsKey("lng")) {
                try {
                    return new double[] { Double.parseDouble(loc.get("lat")), Double.parseDouble(loc.get("lng")) };
                } catch (NumberFormatException ignored) {
                }
            }
        }
        if (driverGeoRepository != null) {
            double[] meta = driverGeoRepository.getDriverMetaLocation(driverId);
            if (meta != null) {
                return meta;
            }
        }
        return null;
    }

    private double[] resolveDriverLocation(UUID driverId, double fallbackLat, double fallbackLng) {
        double[] loc = resolveDriverLocationOrNull(driverId);
        return loc != null ? loc : new double[] { fallbackLat, fallbackLng };
    }

    private void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    private String generateTripCode() {
        String date = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        int rand = 1000 + random.nextInt(9000);
        return "GM-" + date + "-" + rand;
    }
}
