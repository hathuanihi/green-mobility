package com.greenmobility.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.greenmobility.common.exception.ResourceNotFoundException;
import com.greenmobility.modules.notification.dto.NotificationDto;
import com.greenmobility.modules.notification.entity.Notification;
import com.greenmobility.modules.notification.entity.UserDeviceToken;
import com.greenmobility.modules.notification.repository.NotificationRepository;
import com.greenmobility.modules.notification.repository.UserDeviceTokenRepository;
import com.greenmobility.modules.notification.service.FcmPushAdapter;
import com.greenmobility.modules.notification.service.NotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    @Mock
    private NotificationRepository notificationRepository;

    @Mock
    private UserDeviceTokenRepository deviceTokenRepository;

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    private FcmPushAdapter fcmPushAdapter;
    private NotificationService notificationService;

    @BeforeEach
    void setUp() {
        fcmPushAdapter = new FcmPushAdapter();
        notificationService = new NotificationService(
                notificationRepository,
                deviceTokenRepository,
                fcmPushAdapter,
                messagingTemplate,
                new ObjectMapper()
        );
    }

    @Test
    @DisplayName("notifyUser: persists notification in Hybrid mode and broadcasts to /topic/user-notifications/{userId}")
    void testNotifyUser_PersistsAndBroadcastsToUserTopic() {
        UUID userId = UUID.randomUUID();
        UserDeviceToken token = new UserDeviceToken(userId, "fcm-ios-token-001", "IOS", "iPhone 15 Pro");
        when(deviceTokenRepository.findByUserIdAndIsActiveTrue(userId)).thenReturn(List.of(token));
        when(notificationRepository.save(any(Notification.class))).thenAnswer(inv -> {
            Notification n = inv.getArgument(0);
            n.setId(UUID.randomUUID());
            return n;
        });

        notificationService.notifyUser(
                userId,
                "TRIP_COMPLETED_CARBON",
                "Hoàn thành chuyến đi xanh #GM-2026!",
                "Tiết kiệm 540g CO2 và cộng +18 Điểm Xanh.",
                Map.of("tripCode", "GM-2026", "co2SavedGrams", 540)
        );

        ArgumentCaptor<Notification> savedCaptor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(savedCaptor.capture());
        Notification saved = savedCaptor.getValue();
        assertEquals(userId, saved.getUserId());
        assertEquals("USER", saved.getAudience());
        assertEquals("TRIP_COMPLETED_CARBON", saved.getType());
        assertEquals("DELIVERED_REALTIME", saved.getFcmDeliveryStatus());
        assertTrue(saved.getPayload().contains("GM-2026"));

        ArgumentCaptor<NotificationDto> dtoCaptor = ArgumentCaptor.forClass(NotificationDto.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/user-notifications/" + userId), dtoCaptor.capture());
        assertEquals("TRIP_COMPLETED_CARBON", dtoCaptor.getValue().getType());
        assertEquals("DELIVERED_REALTIME", dtoCaptor.getValue().getFcmDeliveryStatus());
    }

    @Test
    @DisplayName("notifyAdmins: persists ADMIN audience notification and broadcasts to /topic/admin-notifications")
    void testNotifyAdmins_PersistsAndBroadcastsToAdminTopic() {
        when(notificationRepository.save(any(Notification.class))).thenAnswer(inv -> {
            Notification n = inv.getArgument(0);
            n.setId(UUID.randomUUID());
            return n;
        });

        notificationService.notifyAdmins(
                "FRAUD_ALERT_DETECTED",
                "Cảnh báo gian lận GPS_SPOOFING (Risk 92%)",
                "Phát hiện tốc độ bất thường 240 km/h",
                Map.of("riskScore", 92)
        );

        ArgumentCaptor<Notification> savedCaptor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(savedCaptor.capture());
        assertNull(savedCaptor.getValue().getUserId());
        assertEquals("ADMIN", savedCaptor.getValue().getAudience());
        assertEquals("FRAUD_ALERT_DETECTED", savedCaptor.getValue().getType());

        verify(messagingTemplate).convertAndSend(eq("/topic/admin-notifications"), any(NotificationDto.class));
    }

    @Test
    @DisplayName("markRead: owner can mark their own notification as read")
    void testMarkRead_OwnerMarksReadSuccessfully() {
        UUID ownerId = UUID.randomUUID();
        UUID notifId = UUID.randomUUID();
        Notification n = new Notification(ownerId, "USER", "KYC_APPROVED", "KYC duyệt", "OK", "{}");
        n.setId(notifId);
        when(notificationRepository.findById(notifId)).thenReturn(Optional.of(n));
        when(notificationRepository.save(any(Notification.class))).thenAnswer(inv -> inv.getArgument(0));

        NotificationDto dto = notificationService.markRead(ownerId, false, notifId);

        assertTrue(dto.isRead());
        assertNotNull(dto.getReadAt());
        verify(notificationRepository).save(n);
    }

    @Test
    @DisplayName("markRead: blocks IDOR when another user attempts to mark someone else's notification")
    void testMarkRead_OtherUserThrowsIdorNotFound() {
        UUID ownerId = UUID.randomUUID();
        UUID attackerId = UUID.randomUUID();
        UUID notifId = UUID.randomUUID();
        Notification n = new Notification(ownerId, "USER", "WITHDRAWAL_APPROVED", "Rút tiền", "OK", "{}");
        n.setId(notifId);
        when(notificationRepository.findById(notifId)).thenReturn(Optional.of(n));

        assertThrows(ResourceNotFoundException.class,
                () -> notificationService.markRead(attackerId, false, notifId));
        verify(notificationRepository, never()).save(any());
    }

    @Test
    @DisplayName("markRead: admin principal can read ADMIN broadcast notifications")
    void testMarkRead_AdminCanReadAdminBroadcast() {
        UUID adminId = UUID.randomUUID();
        UUID notifId = UUID.randomUUID();
        Notification n = new Notification(null, "ADMIN", "NEW_KYC_SUBMISSION", "KYC mới", "Body", "{}");
        n.setId(notifId);
        when(notificationRepository.findById(notifId)).thenReturn(Optional.of(n));
        when(notificationRepository.save(any(Notification.class))).thenAnswer(inv -> inv.getArgument(0));

        NotificationDto dto = notificationService.markRead(adminId, true, notifId);

        assertTrue(dto.isRead());
        assertNotNull(dto.getReadAt());
    }

    @Test
    @DisplayName("registerDeviceToken & deactivateDeviceToken: upserts token idempotently and deactivates cleanly")
    void testRegisterAndDeactivateDeviceToken() {
        UUID userId = UUID.randomUUID();
        String fcmToken = "fcm-web-token-xyz";

        // First registration creates a new record
        when(deviceTokenRepository.findByUserIdAndFcmToken(userId, fcmToken)).thenReturn(Optional.empty());
        when(deviceTokenRepository.save(any(UserDeviceToken.class))).thenAnswer(inv -> inv.getArgument(0));

        UserDeviceToken created = notificationService.registerDeviceToken(userId, fcmToken, "web", "Chrome macOS");
        assertEquals("WEB", created.getPlatform());
        assertTrue(created.getIsActive());

        // Deactivation sets isActive = false
        when(deviceTokenRepository.findByUserIdAndFcmToken(userId, fcmToken)).thenReturn(Optional.of(created));
        notificationService.deactivateDeviceToken(userId, fcmToken);
        assertFalse(created.getIsActive());

        // Re-registration reactivates the existing token without duplicating
        UserDeviceToken reactivated = notificationService.registerDeviceToken(userId, fcmToken, "ios", "iPhone 15");
        assertTrue(reactivated.getIsActive());
        assertEquals("IOS", reactivated.getPlatform());
        assertEquals("iPhone 15", reactivated.getDeviceName());
    }

    @Test
    @DisplayName("FcmPushAdapter: defaults to Hybrid DELIVERED_REALTIME when Firebase credentials are not mounted")
    void testFcmPushAdapter_HybridFallbackWhenNotConfigured() {
        assertFalse(fcmPushAdapter.isFcmConfigured());
        String status = fcmPushAdapter.dispatchToDevices(
                List.of(new UserDeviceToken(UUID.randomUUID(), "tok-1", "IOS", "iPhone")),
                "Title",
                "Body",
                Map.of()
        );
        assertEquals("DELIVERED_REALTIME", status);
    }
}
