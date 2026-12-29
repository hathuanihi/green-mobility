package com.greenmobility.modules.notification.dto;

import com.greenmobility.modules.notification.entity.Notification;
import java.time.Instant;
import java.util.UUID;

public class NotificationDto {
    private UUID id;
    private UUID userId;
    private String audience;
    private String type;
    private String title;
    private String body;
    private String payload;
    private String fcmDeliveryStatus;
    private boolean read;
    private Instant readAt;
    private Instant createdAt;

    public NotificationDto() {}

    public static NotificationDto fromEntity(Notification n) {
        NotificationDto dto = new NotificationDto();
        dto.setId(n.getId());
        dto.setUserId(n.getUserId());
        dto.setAudience(n.getAudience());
        dto.setType(n.getType());
        dto.setTitle(n.getTitle());
        dto.setBody(n.getBody());
        dto.setPayload(n.getPayload());
        dto.setFcmDeliveryStatus(n.getFcmDeliveryStatus());
        dto.setRead(Boolean.TRUE.equals(n.getIsRead()));
        dto.setReadAt(n.getReadAt());
        dto.setCreatedAt(n.getCreatedAt());
        return dto;
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }

    public UUID getUserId() { return userId; }
    public void setUserId(UUID userId) { this.userId = userId; }

    public String getAudience() { return audience; }
    public void setAudience(String audience) { this.audience = audience; }

    public String getType() { return type; }
    public void setType(String type) { this.type = type; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getBody() { return body; }
    public void setBody(String body) { this.body = body; }

    public String getPayload() { return payload; }
    public void setPayload(String payload) { this.payload = payload; }

    public String getFcmDeliveryStatus() { return fcmDeliveryStatus; }
    public void setFcmDeliveryStatus(String fcmDeliveryStatus) { this.fcmDeliveryStatus = fcmDeliveryStatus; }

    public boolean isRead() { return read; }
    public void setRead(boolean read) { this.read = read; }

    public Instant getReadAt() { return readAt; }
    public void setReadAt(Instant readAt) { this.readAt = readAt; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
