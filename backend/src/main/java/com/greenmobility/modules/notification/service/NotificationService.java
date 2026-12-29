package com.greenmobility.modules.notification.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.greenmobility.common.exception.ResourceNotFoundException;
import com.greenmobility.modules.notification.api.NotificationModuleApi;
import com.greenmobility.modules.notification.dto.NotificationDto;
import com.greenmobility.modules.notification.entity.Notification;
import com.greenmobility.modules.notification.entity.UserDeviceToken;
import com.greenmobility.modules.notification.repository.NotificationRepository;
import com.greenmobility.modules.notification.repository.UserDeviceTokenRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class NotificationService implements NotificationModuleApi {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationRepository notificationRepository;
    private final UserDeviceTokenRepository deviceTokenRepository;
    private final FcmPushAdapter fcmPushAdapter;
    private final SimpMessagingTemplate messagingTemplate;
    private final ObjectMapper objectMapper;

    public NotificationService(NotificationRepository notificationRepository,
                               UserDeviceTokenRepository deviceTokenRepository,
                               FcmPushAdapter fcmPushAdapter,
                               SimpMessagingTemplate messagingTemplate,
                               ObjectMapper objectMapper) {
        this.notificationRepository = notificationRepository;
        this.deviceTokenRepository = deviceTokenRepository;
        this.fcmPushAdapter = fcmPushAdapter;
        this.messagingTemplate = messagingTemplate;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void notifyUser(UUID userId, String type, String title, String body, Map<String, Object> payload) {
        if (userId == null) return;
        try {
            String payloadJson = serializePayload(payload);
            Notification entity = new Notification(userId, "USER", type, title, body, payloadJson);

            List<UserDeviceToken> tokens = deviceTokenRepository.findByUserIdAndIsActiveTrue(userId);
            String fcmStatus = fcmPushAdapter.dispatchToDevices(tokens, title, body, payload);
            entity.setFcmDeliveryStatus(fcmStatus);

            Notification saved = notificationRepository.save(entity);
            NotificationDto dto = NotificationDto.fromEntity(saved);

            if (messagingTemplate != null) {
                messagingTemplate.convertAndSend("/topic/user-notifications/" + userId, dto);
            }
            log.debug("Notification sent to user {} [{}]: {}", userId, type, title);
        } catch (Exception e) {
            log.warn("Failed to deliver notification [{}] to user {}: {}", type, userId, e.getMessage());
        }
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void notifyAdmins(String type, String title, String body, Map<String, Object> payload) {
        try {
            String payloadJson = serializePayload(payload);
            Notification entity = new Notification(null, "ADMIN", type, title, body, payloadJson);
            entity.setFcmDeliveryStatus("DELIVERED_REALTIME");

            Notification saved = notificationRepository.save(entity);
            NotificationDto dto = NotificationDto.fromEntity(saved);

            if (messagingTemplate != null) {
                messagingTemplate.convertAndSend("/topic/admin-notifications", dto);
            }
            log.debug("Admin broadcast notification sent [{}]: {}", type, title);
        } catch (Exception e) {
            log.warn("Failed to deliver admin notification [{}]: {}", type, e.getMessage());
        }
    }

    @Transactional(readOnly = true)
    public List<NotificationDto> getFeed(UUID userId, boolean isAdmin, int limit) {
        int safeLimit = Math.max(1, Math.min(100, limit));
        List<Notification> rows = isAdmin
                ? notificationRepository.findAdminFeed(userId, PageRequest.of(0, safeLimit))
                : notificationRepository.findByUserIdOrderByCreatedAtDesc(userId, PageRequest.of(0, safeLimit));
        return rows.stream().map(NotificationDto::fromEntity).toList();
    }

    @Transactional(readOnly = true)
    public long getUnreadCount(UUID userId, boolean isAdmin) {
        return isAdmin
                ? notificationRepository.countAdminUnread(userId)
                : notificationRepository.countByUserIdAndIsReadFalse(userId);
    }

    @Transactional
    public NotificationDto markRead(UUID userId, boolean isAdmin, UUID notificationId) {
        Notification n = notificationRepository.findById(notificationId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy thông báo"));
        boolean allowed = isAdmin && "ADMIN".equalsIgnoreCase(n.getAudience())
                || (n.getUserId() != null && n.getUserId().equals(userId));
        if (!allowed) {
            throw new ResourceNotFoundException("Không tìm thấy thông báo thuộc tài khoản của bạn");
        }
        if (!Boolean.TRUE.equals(n.getIsRead())) {
            n.setIsRead(true);
            n.setReadAt(Instant.now());
            notificationRepository.save(n);
        }
        return NotificationDto.fromEntity(n);
    }

    @Transactional
    public int markAllRead(UUID userId, boolean isAdmin) {
        Instant now = Instant.now();
        return isAdmin
                ? notificationRepository.markAllReadForAdmin(userId, now)
                : notificationRepository.markAllReadForUser(userId, now);
    }

    @Transactional
    public UserDeviceToken registerDeviceToken(UUID userId, String fcmToken, String platform, String deviceName) {
        return deviceTokenRepository.findByUserIdAndFcmToken(userId, fcmToken)
                .map(existing -> {
                    existing.setIsActive(true);
                    existing.setPlatform(platform != null ? platform.toUpperCase() : existing.getPlatform());
                    if (deviceName != null && !deviceName.isBlank()) existing.setDeviceName(deviceName);
                    existing.setUpdatedAt(Instant.now());
                    return deviceTokenRepository.save(existing);
                })
                .orElseGet(() -> deviceTokenRepository.save(
                        new UserDeviceToken(userId, fcmToken, platform, deviceName)
                ));
    }

    @Transactional
    public void deactivateDeviceToken(UUID userId, String fcmToken) {
        deviceTokenRepository.findByUserIdAndFcmToken(userId, fcmToken).ifPresent(t -> {
            t.setIsActive(false);
            t.setUpdatedAt(Instant.now());
            deviceTokenRepository.save(t);
        });
    }

    private String serializePayload(Map<String, Object> payload) {
        if (payload == null || payload.isEmpty()) return "{}";
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            return "{}";
        }
    }
}
