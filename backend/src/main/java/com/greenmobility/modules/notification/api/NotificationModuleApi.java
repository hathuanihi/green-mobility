package com.greenmobility.modules.notification.api;

import java.util.Map;
import java.util.UUID;

/**
 * Public cross-module Notification API.
 * Persists notifications, dispatches real-time WebSocket STOMP pushes,
 * and triggers FCM delivery whenever device tokens + Firebase credentials are configured.
 */
public interface NotificationModuleApi {

    void notifyUser(UUID userId, String type, String title, String body, Map<String, Object> payload);

    void notifyAdmins(String type, String title, String body, Map<String, Object> payload);
}
