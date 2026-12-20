package com.greenmobility.trip;

import com.greenmobility.common.util.GeoProjectionUtil;
import com.greenmobility.common.util.PolylineUtil;
import com.greenmobility.modules.trip.config.TrackingFilterProperties;
import com.greenmobility.modules.trip.service.GeofenceService;
import com.greenmobility.modules.trip.service.MapMatchingService;
import com.greenmobility.modules.trip.service.RoutingService;
import com.greenmobility.modules.trip.service.TripEtaService;
import com.greenmobility.modules.trip.service.TripTrackingRedisService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MapMatchingServiceTest {

    @Mock
    private TripTrackingRedisService tripTrackingRedisService;

    @Mock
    private RoutingService routingService;

    @Mock
    private StringRedisTemplate redisTemplate;

    private TrackingFilterProperties properties;
    private MapMatchingService mapMatchingService;
    private TripEtaService tripEtaService;
    private UUID tripId;
    private String straightEastPolyline;
    private double baseLat;
    private double midLng;
    private double metersPerDegLat;

    @BeforeEach
    void setUp() {
        properties = new TrackingFilterProperties();
        mapMatchingService = new MapMatchingService(tripTrackingRedisService, properties);
        tripEtaService = new TripEtaService(
                routingService, new GeofenceService(), tripTrackingRedisService, redisTemplate
        );
        tripId = UUID.randomUUID();

        // Long straight East-bound segment (~1km) so midpoint is ~500m from both vertices
        baseLat = 10.776530;
        double startLng = 106.700000;
        double endLng = 106.709000;
        midLng = (startLng + endLng) / 2.0;
        metersPerDegLat = GeoProjectionUtil.EARTH_RADIUS_METERS * Math.toRadians(1.0);

        straightEastPolyline = PolylineUtil.encode(List.of(
                new PolylineUtil.LatLngPoint(baseLat, startLng),
                new PolylineUtil.LatLngPoint(baseLat, endLng)
        ));
    }

    @Test
    @DisplayName("Điểm lệch 15m so với giữa đoạn thẳng polyline -> snap chính xác và cập nhật bearing theo hướng đường")
    void testSnapWithin15mOntoMidSegment() {
        when(tripTrackingRedisService.getRoutePolyline(tripId)).thenReturn(straightEastPolyline);

        double offsetLat = baseLat + 15.0 / metersPerDegLat;
        MapMatchingService.SnapResult res = mapMatchingService.snapToRoute(tripId, offsetLat, midLng, 42.0);

        assertTrue(res.snapped());
        assertEquals(0, res.matchedSegmentIndex());
        assertEquals(baseLat, res.lat(), 1e-5);
        assertEquals(midLng, res.lng(), 1e-5);
        assertTrue(res.distanceToRouteM() > 14.0 && res.distanceToRouteM() < 16.0);
        // East-bound segment bearing should be ~90 degrees
        assertNotNull(res.bearing());
        assertEquals(90.0, res.bearing(), 1.0);

        // Verify snapped point on long segment is NOT falsely considered deviated by TripEtaService
        assertFalse(tripEtaService.isDriverDeviatedFromRoute(res.lat(), res.lng(), straightEastPolyline));
    }

    @Test
    @DisplayName("Điểm lệch 120m so với polyline -> không snap và TripEtaService vẫn nhận diện lệch lộ trình > 100m")
    void testDoNotSnapWhenDeviated120m() {
        when(tripTrackingRedisService.getRoutePolyline(tripId)).thenReturn(straightEastPolyline);

        double offsetLat = baseLat + 120.0 / metersPerDegLat;
        MapMatchingService.SnapResult res = mapMatchingService.snapToRoute(tripId, offsetLat, midLng, 15.0);

        assertFalse(res.snapped());
        assertEquals(offsetLat, res.lat(), 1e-9);
        assertEquals(midLng, res.lng(), 1e-9);
        assertEquals(15.0, res.bearing(), 1e-9);
        assertTrue(res.distanceToRouteM() > 115.0 && res.distanceToRouteM() < 125.0);

        assertTrue(tripEtaService.isDriverDeviatedFromRoute(res.lat(), res.lng(), straightEastPolyline));
    }

    @Test
    @DisplayName("Kiểm tra ranh giới 35m: 34m được snap, 38m không snap")
    void testSnapThresholdBoundary() {
        when(tripTrackingRedisService.getRoutePolyline(tripId)).thenReturn(straightEastPolyline);

        double lat34m = baseLat + 34.0 / metersPerDegLat;
        double lat38m = baseLat + 38.0 / metersPerDegLat;

        MapMatchingService.SnapResult snap34 = mapMatchingService.snapToRoute(tripId, lat34m, midLng, 0.0);
        MapMatchingService.SnapResult snap38 = mapMatchingService.snapToRoute(tripId, lat38m, midLng, 0.0);

        assertTrue(snap34.snapped());
        assertFalse(snap38.snapped());
        assertEquals(lat38m, snap38.lat(), 1e-9);
    }

    @Test
    @DisplayName("Chưa có polyline / polyline rỗng -> giữ nguyên tọa độ gốc")
    void testMissingPolylineReturnsUnsnapped() {
        when(tripTrackingRedisService.getRoutePolyline(tripId)).thenReturn(null);

        MapMatchingService.SnapResult res = mapMatchingService.snapToRoute(tripId, 10.776530, 106.701000, 120.0);

        assertFalse(res.snapped());
        assertEquals(10.776530, res.lat(), 1e-9);
        assertEquals(106.701000, res.lng(), 1e-9);
        assertEquals(120.0, res.bearing(), 1e-9);
    }

    @Test
    @DisplayName("Feature flag map-matching.enabled = false -> không snap và không gọi Redis")
    void testDisabledFeatureFlagSkipsRedis() {
        properties.getMapMatching().setEnabled(false);

        MapMatchingService.SnapResult res = mapMatchingService.snapToRoute(tripId, baseLat, midLng, 45.0);

        assertFalse(res.snapped());
        assertEquals(baseLat, res.lat(), 1e-9);
        assertEquals(midLng, res.lng(), 1e-9);
        assertEquals(45.0, res.bearing(), 1e-9);
        verify(tripTrackingRedisService, never()).getRoutePolyline(any());
    }
}
