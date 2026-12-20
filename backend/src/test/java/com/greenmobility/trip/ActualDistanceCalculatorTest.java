package com.greenmobility.trip;

import com.greenmobility.modules.trip.entity.TripGpsPoint;
import com.greenmobility.modules.trip.service.ActualDistanceCalculator;
import com.greenmobility.modules.trip.service.GeofenceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ActualDistanceCalculatorTest {

    private ActualDistanceCalculator calculator;
    private GeofenceService geofenceService;

    @BeforeEach
    void setUp() {
        geofenceService = new GeofenceService();
        calculator = new ActualDistanceCalculator(geofenceService);
    }

    @Test
    @DisplayName("Tính tổng quãng đường bình thường với chuỗi điểm liên tiếp")
    void testCalculateActualDistance_NormalPath() {
        Instant baseTime = Instant.parse("2026-10-19T08:00:00Z");
        List<TripGpsPoint> points = new ArrayList<>();

        // 3 điểm dọc theo đường Lê Lợi, mỗi điểm cách nhau khoảng 100m, thời gian 10s
        points.add(createPoint(10.776530, 106.700981, 30.0, 5.0, baseTime));
        points.add(createPoint(10.777000, 106.701500, 30.0, 5.0, baseTime.plusSeconds(10)));
        points.add(createPoint(10.777500, 106.702000, 30.0, 5.0, baseTime.plusSeconds(20)));

        int distance = calculator.calculateActualDistance(points);
        assertTrue(distance > 100 && distance < 300, "Quãng đường phải khoảng 150m-200m: " + distance);
    }

    @Test
    @DisplayName("Lọc bỏ điểm có vận tốc tức thời bất thường (> 120 km/h)")
    void testFilterSpeedSpike() {
        Instant baseTime = Instant.parse("2026-10-19T08:00:00Z");
        List<TripGpsPoint> points = new ArrayList<>();

        // P0 -> P1: bình thường (30m trong 5s = ~21.6 km/h)
        points.add(createPoint(10.776530, 106.700981, 25.0, 5.0, baseTime));
        points.add(createPoint(10.776700, 106.701100, 25.0, 5.0, baseTime.plusSeconds(5)));

        // P2: Nhảy vọt tới Q.7 trong 1 giây (> 5km / 1s = > 18000 km/h)
        points.add(createPoint(10.730000, 106.720000, 150.0, 5.0, baseTime.plusSeconds(6)));

        // P3: Quay lại điểm gần P1
        points.add(createPoint(10.776900, 106.701300, 25.0, 5.0, baseTime.plusSeconds(10)));

        int distance = calculator.calculateActualDistance(points);
        // Điểm nhảy bất thường phải bị lọc bỏ
        assertTrue(distance < 500, "Khoảng cách phải được lọc, không tính bước nhảy vọt: " + distance);
    }

    @Test
    @DisplayName("Lọc bỏ điểm có độ chính xác thấp (accuracy > 50m)")
    void testFilterLowAccuracy() {
        Instant baseTime = Instant.parse("2026-10-19T08:00:00Z");
        List<TripGpsPoint> points = new ArrayList<>();

        points.add(createPoint(10.776530, 106.700981, 30.0, 5.0, baseTime));
        // Điểm có accuracy = 80m (> 50m threshold)
        points.add(createPoint(10.777000, 106.701500, 30.0, 80.0, baseTime.plusSeconds(5)));
        points.add(createPoint(10.777500, 106.702000, 30.0, 5.0, baseTime.plusSeconds(10)));

        int distance = calculator.calculateActualDistance(points);
        assertTrue(distance >= 0);
    }

    @Test
    @DisplayName("Kiểm tra tỷ lệ đối chiếu khoảng cách (Sanity Check Ratio)")
    void testValidateDistanceRatio() {
        // Hợp lý (0.85 - 1.30)
        ActualDistanceCalculator.DistanceValidation normal = calculator.validateDistanceRatio(10500, 10000);
        assertTrue(normal.isValid());
        assertFalse(normal.isFraudSuspect());
        assertEquals(1.05, normal.ratio(), 0.01);

        // Nghi ngờ gian lận (ratio > 1.30)
        ActualDistanceCalculator.DistanceValidation fraud = calculator.validateDistanceRatio(15000, 10000);
        assertFalse(fraud.isValid());
        assertTrue(fraud.isFraudSuspect());

        // Quá ngắn (ratio < 0.85, ví dụ mất GPS)
        ActualDistanceCalculator.DistanceValidation tooShort = calculator.validateDistanceRatio(6000, 10000);
        assertFalse(tooShort.isValid());

        // Fallback distance test
        int fallback = calculator.getFallbackDistance(6000, 10000);
        assertEquals(10000, fallback, "Khi actual quá ngắn, sử dụng estimated làm fallback");
    }

    @Test
    @DisplayName("Bỏ qua 1 điểm accuracy=100m xen giữa -> vẫn nối đúng từ điểm hợp lệ trước sang sau")
    void testBridgesOverLowAccuracyPoint() {
        Instant baseTime = Instant.parse("2026-10-19T08:00:00Z");
        TripGpsPoint p0 = createPoint(10.776530, 106.700981, 30.0, 5.0, baseTime);
        TripGpsPoint bad = createPoint(10.785000, 106.710000, 30.0, 100.0, baseTime.plusSeconds(5));
        TripGpsPoint p2 = createPoint(10.777500, 106.702000, 30.0, 5.0, baseTime.plusSeconds(15));

        int expected = (int) Math.round(geofenceService.calculateHaversineDistance(
                p0.getLat(), p0.getLng(), p2.getLat(), p2.getLng()));
        int actual = calculator.calculateActualDistance(List.of(p0, bad, p2));

        assertEquals(expected, actual);
    }

    @Test
    @DisplayName("Bỏ qua 1 điểm nhảy tốc độ 200 km/h xen giữa -> nối đúng P1 sang P3")
    void testBridgesOverSpeedSpikePoint() {
        Instant baseTime = Instant.parse("2026-10-19T08:00:00Z");
        TripGpsPoint p0 = createPoint(10.776530, 106.700981, 30.0, 5.0, baseTime);
        TripGpsPoint p1 = createPoint(10.777000, 106.701000, 30.0, 5.0, baseTime.plusSeconds(10));
        // ~278m in 5s = ~200 km/h
        TripGpsPoint spike = createPoint(10.779500, 106.701000, 200.0, 5.0, baseTime.plusSeconds(15));
        TripGpsPoint p3 = createPoint(10.777500, 106.701000, 30.0, 5.0, baseTime.plusSeconds(20));

        int expected = (int) Math.round(
                geofenceService.calculateHaversineDistance(p0.getLat(), p0.getLng(), p1.getLat(), p1.getLng())
                + geofenceService.calculateHaversineDistance(p1.getLat(), p1.getLng(), p3.getLat(), p3.getLng()));
        int actual = calculator.calculateActualDistance(List.of(p0, p1, spike, p3));

        assertEquals(expected, actual);
    }

    @Test
    @DisplayName("Bỏ qua timestamp <= 0 và nhiễu đứng yên < 5m")
    void testSkipsNonIncreasingTimestampAndStationaryJitter() {
        Instant baseTime = Instant.parse("2026-10-19T08:00:00Z");
        double baseLat = 10.776530;
        double baseLng = 106.700981;

        List<TripGpsPoint> points = List.of(
                createPoint(baseLat, baseLng, 0.0, 5.0, baseTime),
                // Duplicate timestamp -> skipped
                createPoint(baseLat + 0.001, baseLng, 0.0, 5.0, baseTime),
                // Backward timestamp -> skipped
                createPoint(baseLat + 0.002, baseLng, 0.0, 5.0, baseTime.minusSeconds(2)),
                // Stationary jitter (~2.2m < 5m) -> contributes 0m
                createPoint(baseLat + 0.00002, baseLng, 0.0, 5.0, baseTime.plusSeconds(3)),
                // Stationary jitter (~3.3m < 5m) -> contributes 0m
                createPoint(baseLat - 0.00003, baseLng, 0.0, 5.0, baseTime.plusSeconds(6))
        );

        assertEquals(0, calculator.calculateActualDistance(points));
    }

    @Test
    @DisplayName("Ngưỡng tốc độ theo loại xe: 105 km/h bị lọc với xe máy điện (90 km/h), chấp nhận với ô tô điện (120 km/h)")
    void testSpeedThresholdByVehicleType() {
        Instant baseTime = Instant.parse("2026-10-19T08:00:00Z");
        // Move ~292m North in 10s => ~105 km/h
        double startLat = 10.776530;
        double startLng = 106.700981;
        double endLat = startLat + 292.0 / 111_194.9;

        List<TripGpsPoint> motorbikePoints = List.of(
                createPointWithVehicle(startLat, startLng, 105.0, 5.0, baseTime, "ELECTRIC_MOTORBIKE"),
                createPointWithVehicle(endLat, startLng, 105.0, 5.0, baseTime.plusSeconds(10), "ELECTRIC_MOTORBIKE")
        );
        List<TripGpsPoint> carPoints = List.of(
                createPointWithVehicle(startLat, startLng, 105.0, 5.0, baseTime, "ELECTRIC_CAR_4SEAT"),
                createPointWithVehicle(endLat, startLng, 105.0, 5.0, baseTime.plusSeconds(10), "ELECTRIC_CAR_4SEAT")
        );

        assertEquals(0, calculator.calculateActualDistance(motorbikePoints));
        int carDistance = calculator.calculateActualDistance(carPoints);
        assertTrue(carDistance >= 285 && carDistance <= 300,
                "Car distance should accept 105 km/h segment: " + carDistance);
    }

    private TripGpsPoint createPoint(double lat, double lng, Double speedKmh, Double accuracy, Instant timestamp) {
        return createPointWithVehicle(lat, lng, speedKmh, accuracy, timestamp, "ELECTRIC_MOTORBIKE");
    }

    private TripGpsPoint createPointWithVehicle(double lat, double lng, Double speedKmh,
                                                Double accuracy, Instant timestamp, String vehicleType) {
        return new TripGpsPoint(
                "trip-1", "driver-1", vehicleType, "IN_TRIP",
                lng, lat, speedKmh, 0.0, 10.0, accuracy, 80, false, timestamp
        );
    }
}
