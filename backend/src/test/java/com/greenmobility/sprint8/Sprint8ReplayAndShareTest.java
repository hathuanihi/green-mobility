package com.greenmobility.sprint8;

import com.greenmobility.common.exception.PaymentBusinessException;
import com.greenmobility.modules.drivervehicle.entity.DriverProfile;
import com.greenmobility.modules.drivervehicle.entity.Vehicle;
import com.greenmobility.modules.drivervehicle.entity.VehicleType;
import com.greenmobility.modules.drivervehicle.repository.DriverProfileRepository;
import com.greenmobility.modules.drivervehicle.repository.VehicleRepository;
import com.greenmobility.modules.fraud.api.FraudModuleApi;
import com.greenmobility.modules.identity.entity.User;
import com.greenmobility.modules.identity.repository.UserRepository;
import com.greenmobility.modules.trip.entity.Trip;
import com.greenmobility.modules.trip.entity.TripGpsPoint;
import com.greenmobility.modules.trip.entity.TripStatus;
import com.greenmobility.modules.trip.replay.dto.TripReplayDto;
import com.greenmobility.modules.trip.replay.service.TripReplayService;
import com.greenmobility.modules.trip.repository.TripRepository;
import com.greenmobility.modules.trip.service.GpsTelemetryService;
import com.greenmobility.modules.trip.service.TripTrackingRedisService;
import com.greenmobility.modules.trip.share.dto.TripShareDtos;
import com.greenmobility.modules.trip.share.entity.TripShareLink;
import com.greenmobility.modules.trip.share.repository.TripShareLinkRepository;
import com.greenmobility.modules.trip.share.service.TripShareService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.PrecisionModel;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class Sprint8ReplayAndShareTest {

    private static final GeometryFactory GF = new GeometryFactory(new PrecisionModel(), 4326);

    @Mock private TripRepository tripRepository;
    @Mock private GpsTelemetryService gpsTelemetryService;
    @Mock private FraudModuleApi fraudModuleApi;
    @Mock private TripShareLinkRepository shareLinkRepository;
    @Mock private DriverProfileRepository driverProfileRepository;
    @Mock private VehicleRepository vehicleRepository;
    @Mock private UserRepository userRepository;
    @Mock private TripTrackingRedisService trackingRedisService;

    @Test
    @DisplayName("AC-15: Replay tổng hợp Kalman + Raw GPS + thống kê tốc độ/pin + Fraud markers")
    void tripReplayAggregatesTelemetryAndFraudMarkers() {
        UUID tripId = UUID.randomUUID();
        Trip trip = new Trip();
        trip.setId(tripId);
        trip.setTripCode("GM-RPL-001");
        trip.setStatus(TripStatus.COMPLETED);
        trip.setVehicleType(VehicleType.ELECTRIC_CAR_4SEAT);
        trip.setPickupGeom(GF.createPoint(new Coordinate(106.7009, 10.7765)));
        trip.setDropoffGeom(GF.createPoint(new Coordinate(106.7219, 10.7951)));
        trip.setEstimatedDistanceM(5000);
        trip.setActualDistanceM(5200);
        trip.setCo2SavedGrams(new BigDecimal("356.10"));

        TripGpsPoint p1 = new TripGpsPoint(tripId.toString(), "d1", "ELECTRIC_CAR_4SEAT", "IN_TRIP",
                106.701, 10.776, 10.7761, 106.7012, 30.0, 90.0, 10.0, 5.0, 88, false, Instant.now().minusSeconds(60));
        TripGpsPoint p2 = new TripGpsPoint(tripId.toString(), "d1", "ELECTRIC_CAR_4SEAT", "IN_TRIP",
                106.710, 10.785, 10.7855, 106.7104, 50.0, 85.0, 10.0, 6.0, 86, true, Instant.now());

        when(tripRepository.findById(tripId)).thenReturn(Optional.of(trip));
        when(gpsTelemetryService.getAllPointsByTrip(tripId.toString())).thenReturn(List.of(p1, p2));
        when(fraudModuleApi.getAlertsForTrip(tripId)).thenReturn(List.of(
                new FraudModuleApi.FraudAlertSummaryDto(
                        UUID.randomUUID(), "GPS_SPOOFING", new BigDecimal("95.00"),
                        "HYBRID", new BigDecimal("0.8200"), "PENDING", "{}", "{}", Instant.now())
        ));

        TripReplayService replayService = new TripReplayService(tripRepository, gpsTelemetryService, null, fraudModuleApi);
        TripReplayDto.TripReplayResponse res = replayService.getTripReplay(tripId);

        assertThat(res.stats().hasTelemetry()).isTrue();
        assertThat(res.stats().totalPoints()).isEqualTo(2);
        assertThat(res.stats().maxSpeedKmh()).isEqualTo(50.0);
        assertThat(res.stats().avgSpeedKmh()).isEqualTo(40.0);
        assertThat(res.stats().mockPointCount()).isEqualTo(1);
        assertThat(res.stats().batteryStart()).isEqualTo(88);
        assertThat(res.stats().batteryEnd()).isEqualTo(86);
        assertThat(res.fraudMarkers()).hasSize(1);
        assertThat(res.points().get(0).rawLat()).isEqualTo(10.7761);
    }

    @Test
    @DisplayName("AC-17: Live Trip Share mask PII (tên, biển số), chặn IDOR và trả 410 khi hết hạn/thu hồi")
    void tripShareMasksPiiAndEnforcesExpiryAndOwnership() {
        UUID tripId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        UUID strangerId = UUID.randomUUID();
        UUID driverProfileId = UUID.randomUUID();
        UUID driverUserId = UUID.randomUUID();
        UUID vehicleId = UUID.randomUUID();

        Trip trip = new Trip();
        trip.setId(tripId);
        trip.setTripCode("GM-SHR-001");
        trip.setCustomerId(customerId);
        trip.setDriverId(driverProfileId);
        trip.setVehicleId(vehicleId);
        trip.setStatus(TripStatus.IN_TRIP);
        trip.setVehicleType(VehicleType.ELECTRIC_CAR_4SEAT);
        trip.setPickupAddress("12 Lê Lợi, Bến Nghé, Quận 1, TP.HCM");
        trip.setDropoffAddress("Landmark 81, Bình Thạnh, TP.HCM");
        trip.setPickupGeom(GF.createPoint(new Coordinate(106.7009, 10.7765)));
        trip.setDropoffGeom(GF.createPoint(new Coordinate(106.7219, 10.7951)));
        trip.setCo2SavedGrams(new BigDecimal("250.00"));

        when(tripRepository.findById(tripId)).thenReturn(Optional.of(trip));
        when(shareLinkRepository.findFirstByTripIdAndRevokedAtIsNullOrderByCreatedAtDesc(tripId)).thenReturn(Optional.empty());
        when(shareLinkRepository.save(any(TripShareLink.class))).thenAnswer(inv -> {
            TripShareLink s = inv.getArgument(0);
            s.setId(UUID.randomUUID());
            return s;
        });

        TripShareService shareService = new TripShareService(
                shareLinkRepository, tripRepository, driverProfileRepository,
                vehicleRepository, userRepository, trackingRedisService);

        // Stranger blocked 403
        assertThatThrownBy(() -> shareService.createOrGetShareLink(tripId, strangerId))
                .isInstanceOf(PaymentBusinessException.class)
                .extracting(e -> ((PaymentBusinessException) e).getErrorCode())
                .isEqualTo("FORBIDDEN");

        TripShareDtos.ShareLinkResponse created = shareService.createOrGetShareLink(tripId, customerId);
        assertThat(created.shareToken().length()).isGreaterThanOrEqualTo(40);
        assertThat(created.sharePath()).startsWith("/track/");

        // Setup public view lookup
        TripShareLink savedLink = new TripShareLink();
        savedLink.setId(UUID.randomUUID());
        savedLink.setTripId(tripId);
        savedLink.setShareToken(created.shareToken());
        savedLink.setExpiresAt(Instant.now().plusSeconds(3600));

        DriverProfile dp = new DriverProfile();
        dp.setId(driverProfileId);
        dp.setUserId(driverUserId);
        dp.setRatingAvg(new BigDecimal("4.90"));

        User driverUser = new User();
        driverUser.setFullName("Nguyễn Minh Thiện");
        driverUser.setPhoneNumber("0909123456");

        Vehicle veh = new Vehicle();
        veh.setMake("VinFast");
        veh.setModel("VF e34");
        veh.setLicensePlate("51K-889.12");

        when(shareLinkRepository.findByShareToken(created.shareToken())).thenReturn(Optional.of(savedLink));
        when(driverProfileRepository.findById(driverProfileId)).thenReturn(Optional.of(dp));
        when(userRepository.findById(driverUserId)).thenReturn(Optional.of(driverUser));
        when(vehicleRepository.findById(vehicleId)).thenReturn(Optional.of(veh));
        when(trackingRedisService.getTracking(tripId)).thenReturn(Map.of(
                "driverLat", "10.780", "driverLng", "106.710", "etaSeconds", "240"
        ));

        TripShareDtos.PublicTripShareViewDto view = shareService.getPublicShareView(created.shareToken());
        assertThat(view.driverDisplayName()).isEqualTo("Thiện N.");
        assertThat(view.maskedPlate()).contains("***").doesNotContain("889");
        assertThat(view.driverLat()).isEqualTo(10.780);
        assertThat(view.etaSeconds()).isEqualTo(240);
        verify(shareLinkRepository).incrementAccessCount(savedLink.getId());

        // Revoked link -> 410 SHARE_LINK_EXPIRED
        savedLink.setRevokedAt(Instant.now());
        assertThatThrownBy(() -> shareService.getPublicShareView(created.shareToken()))
                .isInstanceOf(PaymentBusinessException.class)
                .extracting(e -> ((PaymentBusinessException) e).getErrorCode())
                .isEqualTo("SHARE_LINK_EXPIRED");
    }
}
