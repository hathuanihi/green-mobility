package com.greenmobility.trip;

import com.greenmobility.modules.drivervehicle.entity.VehicleType;
import com.greenmobility.modules.fraud.api.FraudModuleApi;
import com.greenmobility.modules.trip.config.TrackingFilterProperties;
import com.greenmobility.modules.trip.controller.DriverLocationController;
import com.greenmobility.modules.trip.dto.DriverLocationBroadcastDto;
import com.greenmobility.modules.trip.dto.DriverLocationUpdateMessage;
import com.greenmobility.modules.trip.entity.Trip;
import com.greenmobility.modules.trip.entity.TripStatus;
import com.greenmobility.modules.trip.repository.TripRepository;
import com.greenmobility.modules.trip.service.GeofenceService;
import com.greenmobility.modules.trip.service.GpsKalmanFilterService;
import com.greenmobility.modules.trip.service.GpsTelemetryService;
import com.greenmobility.modules.trip.service.MapMatchingService;
import com.greenmobility.modules.trip.service.TripDemoSimulationService;
import com.greenmobility.modules.trip.service.TripEtaService;
import com.greenmobility.modules.trip.service.TripService;
import com.greenmobility.modules.trip.service.TripTrackingRedisService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.PrecisionModel;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.security.Principal;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DriverLocationControllerTest {

    @Mock private TripRepository tripRepository;
    @Mock private TripService tripService;
    @Mock private GpsTelemetryService gpsTelemetryService;
    @Mock private TripTrackingRedisService tripTrackingRedisService;
    @Mock private GeofenceService geofenceService;
    @Mock private TripEtaService tripEtaService;
    @Mock private SimpMessagingTemplate messagingTemplate;
    @Mock private GpsKalmanFilterService gpsKalmanFilterService;
    @Mock private MapMatchingService mapMatchingService;
    @Mock private FraudModuleApi fraudModuleApi;
    @Mock private TripDemoSimulationService tripDemoSimulationService;
    @Mock private SimpMessageHeaderAccessor headerAccessor;
    @Mock private Principal principal;

    private TrackingFilterProperties trackingFilterProperties;
    private DriverLocationController locationController;
    private final GeometryFactory geometryFactory = new GeometryFactory(new PrecisionModel(), 4326);

    private UUID tripId;
    private UUID driverId;
    private UUID customerId;
    private Trip mockTrip;

    @BeforeEach
    void setUp() {
        trackingFilterProperties = new TrackingFilterProperties();
        locationController = new DriverLocationController(
                tripRepository,
                tripService,
                gpsTelemetryService,
                tripTrackingRedisService,
                geofenceService,
                tripEtaService,
                messagingTemplate,
                gpsKalmanFilterService,
                mapMatchingService,
                trackingFilterProperties
        );
        ReflectionTestUtils.setField(locationController, "fraudModuleApi", fraudModuleApi);
        ReflectionTestUtils.setField(locationController, "tripDemoSimulationService", tripDemoSimulationService);

        tripId = UUID.randomUUID();
        driverId = UUID.randomUUID();
        customerId = UUID.randomUUID();

        mockTrip = new Trip();
        mockTrip.setId(tripId);
        mockTrip.setDriverId(driverId);
        mockTrip.setCustomerId(customerId);
        mockTrip.setVehicleType(VehicleType.ELECTRIC_MOTORBIKE);
        mockTrip.setStatus(TripStatus.DRIVER_ARRIVING);
        mockTrip.setPickupGeom(geometryFactory.createPoint(new Coordinate(106.700981, 10.776530)));
        mockTrip.setDropoffGeom(geometryFactory.createPoint(new Coordinate(106.803054, 10.870020)));
    }

    @Test
    @DisplayName("AC-02: Luồng đầy đủ Kalman -> MapMatching -> lưu Mongo (filtered + raw) -> ETA -> Redis -> Broadcast")
    void testHandleLocationUpdate_FullPipelineSuccess() {
        when(tripRepository.findById(tripId)).thenReturn(Optional.of(mockTrip));
        when(principal.getName()).thenReturn(driverId.toString());
        when(tripTrackingRedisService.getDriverLatestLocation(driverId)).thenReturn(Map.of());
        when(gpsKalmanFilterService.getState(tripId)).thenReturn(Optional.empty());

        double rawLat = 10.777120;
        double rawLng = 106.701540;
        double kalmanLat = 10.777100;
        double kalmanLng = 106.701520;
        double snappedLat = 10.777050;
        double snappedLng = 106.701500;
        double snappedBearing = 90.0;

        when(gpsKalmanFilterService.filter(eq(tripId), eq("DRIVER_ARRIVING"), eq(rawLat), eq(rawLng), eq(4.0), eq(24.5), anyLong()))
                .thenReturn(new GpsKalmanFilterService.KalmanResult(kalmanLat, kalmanLng, 16.0, false, false));
        when(mapMatchingService.snapToRoute(tripId, kalmanLat, kalmanLng, 182.0))
                .thenReturn(new MapMatchingService.SnapResult(snappedLat, snappedLng, snappedBearing, true, 5.5, 0));
        when(tripEtaService.calculateEta(eq(tripId), eq(snappedLat), eq(snappedLng), anyDouble(), anyDouble(), eq("ELECTRIC_MOTORBIKE"), eq(24.5)))
                .thenReturn(new TripEtaService.EtaResult(180, 842, false, "polyline_abc"));

        DriverLocationUpdateMessage msg = new DriverLocationUpdateMessage(
                tripId, rawLat, rawLng, 24.5, 182.0, 12.0, 4.0, 85, false, Instant.now()
        );

        locationController.handleLocationUpdate(msg, headerAccessor, principal);

        // Verify pipeline order: Kalman -> MapMatching -> Mongo -> ETA -> Redis -> Broadcast
        InOrder inOrder = inOrder(gpsKalmanFilterService, mapMatchingService, gpsTelemetryService,
                tripEtaService, tripTrackingRedisService, messagingTemplate);
        inOrder.verify(gpsKalmanFilterService).filter(eq(tripId), eq("DRIVER_ARRIVING"), eq(rawLat), eq(rawLng), eq(4.0), eq(24.5), anyLong());
        inOrder.verify(mapMatchingService).snapToRoute(tripId, kalmanLat, kalmanLng, 182.0);
        inOrder.verify(gpsTelemetryService).saveGpsPoint(
                eq(tripId.toString()), eq(driverId.toString()), eq("ELECTRIC_MOTORBIKE"),
                eq("DRIVER_ARRIVING"), eq(snappedLat), eq(snappedLng), eq(rawLat), eq(rawLng),
                eq(24.5), eq(snappedBearing), eq(12.0), eq(4.0), eq(85), eq(false), any(Instant.class)
        );
        inOrder.verify(tripEtaService).calculateEta(eq(tripId), eq(snappedLat), eq(snappedLng), anyDouble(), anyDouble(), eq("ELECTRIC_MOTORBIKE"), eq(24.5));
        inOrder.verify(tripTrackingRedisService).updateDriverLocation(
                eq(tripId), eq(driverId), eq(snappedLat), eq(snappedLng), eq(snappedBearing),
                eq(24.5), eq(85), eq(180), eq(842)
        );

        ArgumentCaptor<DriverLocationBroadcastDto> broadcastCaptor = ArgumentCaptor.forClass(DriverLocationBroadcastDto.class);
        inOrder.verify(messagingTemplate).convertAndSend(eq("/topic/driver-location/" + driverId), broadcastCaptor.capture());

        DriverLocationBroadcastDto broadcast = broadcastCaptor.getValue();
        assertEquals(driverId, broadcast.getDriverId());
        assertEquals(snappedLat, broadcast.getLat());
        assertEquals(snappedLng, broadcast.getLng());
        assertEquals(snappedBearing, broadcast.getBearing());
        assertEquals(180, broadcast.getEtaSeconds());
        assertEquals(842, broadcast.getDistanceRemainingM());
        assertEquals("DRIVER_ARRIVING", broadcast.getPhase());

        // Auto-arrive remains intentionally disabled for manual demo control
        verify(tripService, never()).autoArriveAtPickup(any());
    }

    @Test
    @DisplayName("Anti-Fraud chạy trên tọa độ THÔ trước Pre-filter: accuracy=80m vẫn bị kiểm tra gian lận trước khi drop")
    void testFraudRunsOnRawCoordinatesBeforePreFilterDrop() {
        when(tripRepository.findById(tripId)).thenReturn(Optional.of(mockTrip));
        when(principal.getName()).thenReturn(driverId.toString());
        when(tripTrackingRedisService.getDriverLatestLocation(driverId)).thenReturn(Map.of());
        when(gpsKalmanFilterService.getState(tripId)).thenReturn(Optional.empty());

        double rawLat = 10.777120;
        double rawLng = 106.701540;
        // isMockLocation = true AND low accuracy = 80m (> 50m pre-filter threshold)
        DriverLocationUpdateMessage msg = new DriverLocationUpdateMessage(
                tripId, rawLat, rawLng, 30.0, 90.0, 10.0, 80.0, 85, true, Instant.now()
        );

        locationController.handleLocationUpdate(msg, headerAccessor, principal);

        // Fraud MUST still run on RAW coords
        verify(fraudModuleApi, times(1)).evaluateTelemetryForFraud(
                eq(tripId), eq(driverId), eq(customerId),
                isNull(), isNull(), isNull(), isNull(),
                eq(rawLat), eq(rawLng), eq(30.0), eq(85), eq(true), eq(true)
        );

        // Pre-filter MUST drop before Kalman / MapMatching / Mongo / ETA / Redis / Broadcast
        verify(gpsKalmanFilterService, never()).filter(any(), any(), anyDouble(), anyDouble(), any(), any(), anyLong());
        verify(mapMatchingService, never()).snapToRoute(any(), anyDouble(), anyDouble(), any());
        verify(gpsTelemetryService, never()).saveGpsPoint(any(), any(), any(), any(), anyDouble(), anyDouble(), any(), any(), any(), any(), any(), any(), any(), any(), any());
        verify(tripEtaService, never()).calculateEta(any(), anyDouble(), anyDouble(), anyDouble(), anyDouble(), any(), any());
        verify(tripTrackingRedisService, never()).updateDriverLocation(any(), any(), anyDouble(), anyDouble(), any(), any(), any(), any(), any());
        verify(messagingTemplate, never()).convertAndSend(anyString(), any(Object.class));
    }

    @Test
    @DisplayName("Không ghi đè khi Demo Simulation đang chạy ở trạng thái IN_TRIP")
    void testDemoSimulationGuardSkipsPipeline() {
        mockTrip.setStatus(TripStatus.IN_TRIP);
        when(tripRepository.findById(tripId)).thenReturn(Optional.of(mockTrip));
        when(principal.getName()).thenReturn(driverId.toString());
        when(tripDemoSimulationService.isSimulating(tripId)).thenReturn(true);

        DriverLocationUpdateMessage msg = new DriverLocationUpdateMessage(
                tripId, 10.777120, 106.701540, 25.0, 90.0, 10.0, 5.0, 85, false, Instant.now()
        );

        locationController.handleLocationUpdate(msg, headerAccessor, principal);

        verify(fraudModuleApi, never()).evaluateTelemetryForFraud(any(), any(), any(), any(), any(), any(), any(), anyDouble(), anyDouble(), any(), any(), any(), anyBoolean());
        verify(gpsKalmanFilterService, never()).filter(any(), any(), anyDouble(), anyDouble(), any(), any(), anyLong());
        verify(mapMatchingService, never()).snapToRoute(any(), anyDouble(), anyDouble(), any());
        verify(gpsTelemetryService, never()).saveGpsPoint(any(), any(), any(), any(), anyDouble(), anyDouble(), any(), any(), any(), any(), any(), any(), any(), any(), any());
        verify(messagingTemplate, never()).convertAndSend(anyString(), any(Object.class));
    }

    @Test
    @DisplayName("Bảo mật: Từ chối cập nhật vị trí nếu principal không khớp với tài xế của cuốc xe")
    void testHandleLocationUpdate_RejectUnauthorizedDriver() {
        when(tripRepository.findById(tripId)).thenReturn(Optional.of(mockTrip));
        when(principal.getName()).thenReturn(UUID.randomUUID().toString());

        DriverLocationUpdateMessage msg = new DriverLocationUpdateMessage(
                tripId, 10.777120, 106.701540, 20.0, 180.0, 10.0, 5.0, 90, false, Instant.now()
        );

        locationController.handleLocationUpdate(msg, headerAccessor, principal);

        verify(gpsTelemetryService, never()).saveGpsPoint(any(), any(), any(), any(), anyDouble(), anyDouble(), any(), any(), any(), any(), any(), any(), any(), any(), any());
        verify(messagingTemplate, never()).convertAndSend(anyString(), any(Object.class));
    }
}
