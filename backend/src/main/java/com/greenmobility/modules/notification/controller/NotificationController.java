package com.greenmobility.modules.notification.controller;

import com.greenmobility.common.response.ApiResponse;
import com.greenmobility.common.security.UserPrincipal;
import com.greenmobility.modules.notification.dto.DeviceTokenRequest;
import com.greenmobility.modules.notification.dto.NotificationDto;
import com.greenmobility.modules.notification.service.FcmPushAdapter;
import com.greenmobility.modules.notification.service.NotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Tag(name = "7. Hybrid Notifications & FCM Device Tokens", description = "Hộp thư thông báo thời gian thực (WebSocket STOMP + FCM-ready) cho Khách hàng, Tài xế và Quản trị viên")
@RestController
@RequestMapping("/notifications")
public class NotificationController {

    private final NotificationService notificationService;
    private final FcmPushAdapter fcmPushAdapter;

    public NotificationController(NotificationService notificationService, FcmPushAdapter fcmPushAdapter) {
        this.notificationService = notificationService;
        this.fcmPushAdapter = fcmPushAdapter;
    }

    private boolean isAdminPrincipal(UserPrincipal user) {
        if (user == null || user.getAuthorities() == null) return false;
        return user.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(a -> a.equals("ROLE_ADMIN") || a.equals("ROLE_OPERATOR") || a.equals("ROLE_FINANCE"));
    }

    @Operation(summary = "Lấy danh sách thông báo gần nhất & số lượng chưa đọc")
    @GetMapping
    public ResponseEntity<ApiResponse<Map<String, Object>>> getNotifications(
            @AuthenticationPrincipal UserPrincipal currentUser,
            @RequestParam(defaultValue = "30") int limit) {
        boolean isAdmin = isAdminPrincipal(currentUser);
        List<NotificationDto> items = notificationService.getFeed(currentUser.getId(), isAdmin, limit);
        long unreadCount = notificationService.getUnreadCount(currentUser.getId(), isAdmin);

        return ResponseEntity.ok(ApiResponse.ok(Map.of(
                "items", items,
                "unreadCount", unreadCount,
                "fcmConfigured", fcmPushAdapter.isFcmConfigured(),
                "deliveryMode", fcmPushAdapter.isFcmConfigured() ? "FCM_AND_STOMP" : "HYBRID_STOMP_LOCAL"
        )));
    }

    @Operation(summary = "Đánh dấu 1 thông báo đã đọc")
    @PatchMapping("/{id}/read")
    public ResponseEntity<ApiResponse<NotificationDto>> markRead(
            @AuthenticationPrincipal UserPrincipal currentUser,
            @PathVariable UUID id) {
        boolean isAdmin = isAdminPrincipal(currentUser);
        NotificationDto dto = notificationService.markRead(currentUser.getId(), isAdmin, id);
        return ResponseEntity.ok(ApiResponse.ok("Đã đánh dấu đã đọc", dto));
    }

    @Operation(summary = "Đánh dấu tất cả thông báo đã đọc")
    @PatchMapping("/read-all")
    public ResponseEntity<ApiResponse<Map<String, Object>>> markAllRead(
            @AuthenticationPrincipal UserPrincipal currentUser) {
        boolean isAdmin = isAdminPrincipal(currentUser);
        int updated = notificationService.markAllRead(currentUser.getId(), isAdmin);
        return ResponseEntity.ok(ApiResponse.ok("Đã đánh dấu tất cả thông báo đã đọc", Map.of("updatedCount", updated)));
    }

    @Operation(summary = "Đăng ký FCM Device Token cho thiết bị (Android / iOS / Web)")
    @PostMapping("/device-token")
    public ResponseEntity<ApiResponse<Map<String, Object>>> registerDeviceToken(
            @AuthenticationPrincipal UserPrincipal currentUser,
            @Valid @RequestBody DeviceTokenRequest request) {
        var saved = notificationService.registerDeviceToken(
                currentUser.getId(), request.getFcmToken(), request.getPlatform(), request.getDeviceName());
        return ResponseEntity.ok(ApiResponse.ok("Đăng ký thiết bị nhận thông báo thành công", Map.of(
                "id", saved.getId(),
                "platform", saved.getPlatform(),
                "fcmConfigured", fcmPushAdapter.isFcmConfigured()
        )));
    }

    @Operation(summary = "Hủy kích hoạt FCM Device Token khi đăng xuất")
    @DeleteMapping("/device-token")
    public ResponseEntity<ApiResponse<Void>> deactivateDeviceToken(
            @AuthenticationPrincipal UserPrincipal currentUser,
            @RequestParam String fcmToken) {
        notificationService.deactivateDeviceToken(currentUser.getId(), fcmToken);
        return ResponseEntity.ok(ApiResponse.ok("Đã hủy đăng ký thiết bị", null));
    }
}
