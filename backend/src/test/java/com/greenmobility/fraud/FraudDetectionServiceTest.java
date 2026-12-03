package com.greenmobility.fraud;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.greenmobility.modules.fraud.entity.FraudAlert;
import com.greenmobility.modules.fraud.repository.FraudAlertRepository;
import com.greenmobility.modules.fraud.service.FraudDetectionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FraudDetectionServiceTest {

    @Mock
    private FraudAlertRepository fraudAlertRepository;

    private FraudDetectionService fraudDetectionService;

    private final UUID tripId = UUID.randomUUID();
    private final UUID driverId = UUID.randomUUID();
    private final UUID customerId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        fraudDetectionService = new FraudDetectionService(fraudAlertRepository, new ObjectMapper());
    }

    @Test
    @DisplayName("Ping hợp lệ (35 km/h, 250m, pin giảm 1%) không tạo cảnh báo gian lận")
    void testNormalTelemetry_NoAlert() {
        long prevMs = System.currentTimeMillis() - 25_000;
        List<String> alerts = fraudDetectionService.evaluateTelemetryForFraud(
                tripId, driverId, customerId,
                10.7765, 106.7009, 85, prevMs,
                10.7785, 106.7015, 35.0, 84,
                false, true
        );

        assertTrue(alerts.isEmpty());
        verify(fraudAlertRepository, never()).save(any(FraudAlert.class));
    }

    @Test
    @DisplayName("Phát hiện GPS_SPOOFING khi isMockLocation = true")
    void testMockLocationFlag_TriggersGpsSpoofing() {
        List<String> alerts = fraudDetectionService.evaluateTelemetryForFraud(
                tripId, driverId, customerId,
                10.8700, 106.8030, 90, System.currentTimeMillis() - 4_000,
                10.7769, 106.7009, 25.0, 90,
                true, true
        );

        assertEquals(List.of("GPS_SPOOFING"), alerts);
        ArgumentCaptor<FraudAlert> captor = ArgumentCaptor.forClass(FraudAlert.class);
        verify(fraudAlertRepository).save(captor.capture());
        FraudAlert saved = captor.getValue();
        assertEquals("GPS_SPOOFING", saved.getAlertType());
        assertEquals("PENDING", saved.getResolutionStatus());
        assertTrue(saved.getDetails().contains("isMockLocation=true"));
    }

    @Test
    @DisplayName("Phát hiện GPS_SPOOFING (Teleportation) khi nhảy cóc 15km trong 5 giây")
    void testTeleportationJump_TriggersGpsSpoofing() {
        long prevMs = System.currentTimeMillis() - 5_000;
        List<String> alerts = fraudDetectionService.evaluateTelemetryForFraud(
                tripId, driverId, customerId,
                10.8700, 106.8030, 90, prevMs,
                10.7769, 106.7009, 30.0, 90,
                false, false
        );

        assertEquals(List.of("GPS_SPOOFING"), alerts);
        ArgumentCaptor<FraudAlert> captor = ArgumentCaptor.forClass(FraudAlert.class);
        verify(fraudAlertRepository).save(captor.capture());
        FraudAlert saved = captor.getValue();
        assertEquals("GPS_SPOOFING", saved.getAlertType());
        assertEquals("PENDING", saved.getResolutionStatus());
        assertTrue(saved.getDetails().contains("Teleportation"));
    }

    @Test
    @DisplayName("Phát hiện HIGH_SPEED_ANOMALY khi speedKmh > 120 km/h")
    void testHighSpeedReported_TriggersHighSpeedAnomaly() {
        List<String> alerts = fraudDetectionService.evaluateTelemetryForFraud(
                tripId, driverId, customerId,
                null, null, null, null,
                10.7769, 106.7009, 165.0, 88,
                false, true
        );

        assertEquals(List.of("HIGH_SPEED_ANOMALY"), alerts);
        ArgumentCaptor<FraudAlert> captor = ArgumentCaptor.forClass(FraudAlert.class);
        verify(fraudAlertRepository).save(captor.capture());
        assertEquals("HIGH_SPEED_ANOMALY", captor.getValue().getAlertType());
        assertEquals("PENDING", captor.getValue().getResolutionStatus());
    }

    @Test
    @DisplayName("Phát hiện BATTERY_DRAIN_MISMATCH khi đi >= 3km trong 240s nhưng pin giảm 0%")
    void testBatteryDrainMismatch_TriggersAlert() {
        long prevMs = System.currentTimeMillis() - 240_000; // 4 phút -> ~60 km/h (hợp lệ tốc độ)
        List<String> alerts = fraudDetectionService.evaluateTelemetryForFraud(
                tripId, driverId, customerId,
                10.7765, 106.7009, 90, prevMs,
                10.8125, 106.7009, 45.0, 90, // ~4.0 km nhưng pin vẫn 90%
                false, true
        );

        assertEquals(List.of("BATTERY_DRAIN_MISMATCH"), alerts);
        ArgumentCaptor<FraudAlert> captor = ArgumentCaptor.forClass(FraudAlert.class);
        verify(fraudAlertRepository).save(captor.capture());
        assertEquals("BATTERY_DRAIN_MISMATCH", captor.getValue().getAlertType());
        assertEquals("PENDING", captor.getValue().getResolutionStatus());
    }
}
