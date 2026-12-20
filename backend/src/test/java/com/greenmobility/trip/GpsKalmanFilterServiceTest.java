package com.greenmobility.trip;

import com.greenmobility.common.util.GeoProjectionUtil;
import com.greenmobility.modules.trip.config.TrackingFilterProperties;
import com.greenmobility.modules.trip.service.GpsKalmanFilterService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GpsKalmanFilterServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private HashOperations<String, Object, Object> hashOperations;

    private Map<String, Map<Object, Object>> store;
    private TrackingFilterProperties properties;
    private GpsKalmanFilterService service;
    private UUID tripId;

    @BeforeEach
    void setUp() {
        store = new HashMap<>();
        properties = new TrackingFilterProperties();
        service = new GpsKalmanFilterService(redisTemplate, properties);
        tripId = UUID.randomUUID();

        lenient().when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        lenient().when(hashOperations.entries(anyString())).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            Map<Object, Object> map = store.get(key);
            return map != null ? new HashMap<>(map) : new HashMap<>();
        });
        lenient().doAnswer(inv -> {
            String key = inv.getArgument(0);
            Map<Object, Object> values = inv.getArgument(1);
            store.computeIfAbsent(key, k -> new HashMap<>()).putAll(values);
            return null;
        }).when(hashOperations).putAll(anyString(), any(Map.class));
        lenient().when(redisTemplate.delete(anyString())).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            return store.remove(key) != null;
        });
        lenient().when(redisTemplate.expire(anyString(), any(Duration.class))).thenReturn(true);
    }

    @Test
    @DisplayName("Làm mượt chuỗi tọa độ răng cưa ±20m dọc đường thẳng -> giảm rõ rệt sai số trung bình")
    void testSmoothZigZagTrajectory() {
        double baseLat = 10.776530;
        double baseLng = 106.700981;
        double metersPerDegLat = GeoProjectionUtil.EARTH_RADIUS_METERS * Math.toRadians(1.0);
        double metersPerDegLng = metersPerDegLat * Math.cos(Math.toRadians(baseLat));

        double speedMs = 10.0; // 36 km/h going straight East
        double dtS = 3.0;
        long baseTimeMs = 1_760_000_000_000L;

        double rawErrorSum = 0.0;
        double filteredErrorSum = 0.0;
        int samples = 20;

        for (int i = 0; i < samples; i++) {
            double trueLat = baseLat;
            double trueLng = baseLng + (speedMs * dtS * i) / metersPerDegLng;

            // Alternating ±20m lateral zigzag noise
            double lateralNoiseM = (i % 2 == 0 ? 20.0 : -20.0);
            double noisyLat = trueLat + lateralNoiseM / metersPerDegLat;
            double noisyLng = trueLng;

            GpsKalmanFilterService.KalmanResult res = service.filter(
                    tripId, "IN_TRIP", noisyLat, noisyLng, 20.0, 36.0, baseTimeMs + (long) (i * dtS * 1000)
            );

            assertFalse(res.stationaryHeld());
            if (i == 0) {
                assertTrue(res.stateReset());
            } else {
                assertFalse(res.stateReset());
                double rawErr = GeoProjectionUtil.haversineMeters(trueLat, trueLng, noisyLat, noisyLng);
                double filteredErr = GeoProjectionUtil.haversineMeters(trueLat, trueLng, res.lat(), res.lng());
                rawErrorSum += rawErr;
                filteredErrorSum += filteredErr;
            }
        }

        double rawAvgErr = rawErrorSum / (samples - 1);
        double filteredAvgErr = filteredErrorSum / (samples - 1);

        assertTrue(filteredAvgErr < rawAvgErr * 0.65,
                String.format("Expected filteredAvgErr (%.2fm) < 65%% of rawAvgErr (%.2fm)",
                        filteredAvgErr, rawAvgErr));
    }

    @Test
    @DisplayName("Xe đứng yên dao động 3-4m -> giữ nguyên tọa độ cũ, không trôi")
    void testStationaryDriftSuppression() {
        double anchorLat = 10.776530;
        double anchorLng = 106.700981;
        double metersPerDegLat = GeoProjectionUtil.EARTH_RADIUS_METERS * Math.toRadians(1.0);
        long t0 = 1_760_000_000_000L;

        GpsKalmanFilterService.KalmanResult first = service.filter(
                tripId, "DRIVER_ARRIVING", anchorLat, anchorLng, 10.0, 0.0, t0
        );
        assertTrue(first.stateReset());
        assertEquals(anchorLat, first.lat(), 1e-9);
        assertEquals(anchorLng, first.lng(), 1e-9);

        // Oscillate 3m - 4m north/south at 0.5 km/h
        double[] offsetsM = {3.0, -3.5, 4.0, -2.5, 3.8};
        for (int i = 0; i < offsetsM.length; i++) {
            double jitterLat = anchorLat + offsetsM[i] / metersPerDegLat;
            GpsKalmanFilterService.KalmanResult res = service.filter(
                    tripId, "DRIVER_ARRIVING", jitterLat, anchorLng, 10.0, 0.5, t0 + (i + 1) * 3000L
            );
            assertTrue(res.stationaryHeld(), "Iteration " + i + " must hold stationary position");
            assertEquals(anchorLat, res.lat(), 1e-9);
            assertEquals(anchorLng, res.lng(), 1e-9);
        }
    }

    @Test
    @DisplayName("Đổi phase (DRIVER_ARRIVING -> IN_TRIP) -> tự động reset trạng thái")
    void testResetOnPhaseChange() {
        long t0 = 1_760_000_000_000L;
        service.filter(tripId, "DRIVER_ARRIVING", 10.776530, 106.700981, 10.0, 20.0, t0);

        double newLat = 10.780000;
        double newLng = 106.705000;
        GpsKalmanFilterService.KalmanResult res = service.filter(
                tripId, "IN_TRIP", newLat, newLng, 10.0, 20.0, t0 + 3000L
        );

        assertTrue(res.stateReset());
        assertEquals(newLat, res.lat(), 1e-9);
        assertEquals(newLng, res.lng(), 1e-9);
    }

    @Test
    @DisplayName("Mất tín hiệu quá lâu (> 60s) -> tự động reset trạng thái")
    void testResetOnTimeGapOver60Seconds() {
        long t0 = 1_760_000_000_000L;
        service.filter(tripId, "IN_TRIP", 10.776530, 106.700981, 10.0, 30.0, t0);

        double newLat = 10.790000;
        double newLng = 106.715000;
        GpsKalmanFilterService.KalmanResult res = service.filter(
                tripId, "IN_TRIP", newLat, newLng, 12.0, 30.0, t0 + 65_000L
        );

        assertTrue(res.stateReset());
        assertEquals(newLat, res.lat(), 1e-9);
        assertEquals(newLng, res.lng(), 1e-9);
    }

    @Test
    @DisplayName("Feature flag kalman.enabled = false -> trả về tọa độ thô và không gọi Redis")
    void testDisabledFeatureFlagBypassesRedis() {
        properties.getKalman().setEnabled(false);

        GpsKalmanFilterService.KalmanResult res = service.filter(
                tripId, "IN_TRIP", 10.776530, 106.700981, 10.0, 30.0, 1_760_000_000_000L
        );

        assertEquals(10.776530, res.lat(), 1e-9);
        assertEquals(106.700981, res.lng(), 1e-9);
        assertFalse(res.stateReset());
        assertFalse(res.stationaryHeld());
        verify(redisTemplate, never()).opsForHash();
    }

    @Test
    @DisplayName("Redis lỗi -> fallback trả về tọa độ thô an toàn, không ném exception")
    void testRedisExceptionFallback() {
        when(hashOperations.entries(anyString())).thenThrow(new RuntimeException("Redis timeout"));
        doThrow(new RuntimeException("Redis timeout")).when(hashOperations).putAll(anyString(), any(Map.class));

        GpsKalmanFilterService.KalmanResult res = service.filter(
                tripId, "IN_TRIP", 10.776530, 106.700981, 10.0, 30.0, 1_760_000_000_000L
        );

        assertEquals(10.776530, res.lat(), 1e-9);
        assertEquals(106.700981, res.lng(), 1e-9);
        assertTrue(res.stateReset());
    }
}
