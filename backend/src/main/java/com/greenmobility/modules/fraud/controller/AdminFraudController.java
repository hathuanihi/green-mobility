package com.greenmobility.modules.fraud.controller;

import com.greenmobility.common.exception.BadRequestException;
import com.greenmobility.common.exception.ResourceNotFoundException;
import com.greenmobility.common.platform.service.AuditLogService;
import com.greenmobility.common.response.ApiResponse;
import com.greenmobility.common.security.UserPrincipal;
import com.greenmobility.modules.drivervehicle.entity.DriverProfile;
import com.greenmobility.modules.drivervehicle.entity.Vehicle;
import com.greenmobility.modules.drivervehicle.repository.DriverProfileRepository;
import com.greenmobility.modules.drivervehicle.repository.VehicleRepository;
import com.greenmobility.modules.fraud.dto.FraudAlertDto;
import com.greenmobility.modules.fraud.dto.FraudEnforceRequest;
import com.greenmobility.modules.fraud.dto.FraudStatsDto;
import com.greenmobility.modules.fraud.entity.FraudAlert;
import com.greenmobility.modules.fraud.repository.FraudAlertRepository;
import com.greenmobility.modules.identity.entity.User;
import com.greenmobility.modules.identity.entity.UserStatus;
import com.greenmobility.modules.identity.repository.UserRepository;
import com.greenmobility.modules.ledger.api.LedgerModuleApi;
import com.greenmobility.modules.ledger.domain.AccountType;
import com.greenmobility.modules.ledger.domain.LedgerAccount;
import com.greenmobility.modules.matching.repository.DriverGeoRedisRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Tag(name = "4. Admin Fraud & Safety Monitoring", description = "Các API Giám sát Gian lận GPS, Tốc độ dị thường và Chế tài xử lý tài xế vi phạm")
@RestController
@RequestMapping("/admin/fraud")
@PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_FINANCE', 'ROLE_OPERATOR')")
public class AdminFraudController {

    private final FraudAlertRepository fraudAlertRepository;
    private final DriverProfileRepository driverProfileRepository;
    private final UserRepository userRepository;
    private final VehicleRepository vehicleRepository;

    @Autowired(required = false)
    private LedgerModuleApi ledgerModuleApi;

    @Autowired(required = false)
    private DriverGeoRedisRepository driverGeoRepository;

    @Autowired(required = false)
    private SimpMessagingTemplate messagingTemplate;

    @Autowired(required = false)
    private AuditLogService auditLogService;

    @Autowired(required = false)
    private com.greenmobility.modules.notification.api.NotificationModuleApi notificationModuleApi;

    public AdminFraudController(
            FraudAlertRepository fraudAlertRepository,
            DriverProfileRepository driverProfileRepository,
            UserRepository userRepository,
            VehicleRepository vehicleRepository) {
        this.fraudAlertRepository = fraudAlertRepository;
        this.driverProfileRepository = driverProfileRepository;
        this.userRepository = userRepository;
        this.vehicleRepository = vehicleRepository;
    }

    private void seedInitialAlertsIfEmpty() {
        if (fraudAlertRepository.count() == 0) {
            List<DriverProfile> drivers = driverProfileRepository.findAll();
            UUID sampleDriverId = drivers.isEmpty() ? null : drivers.get(0).getId();

            FraudAlert alert1 = new FraudAlert(
                    null,
                    sampleDriverId,
                    null,
                    "GPS_SPOOFING",
                    new BigDecimal("96.50"),
                    "{\"reason\":\"Phát hiện Mock Location Provider trên thiết bị tài xế. Tọa độ nhảy vọt 5.2km trong 3 giây.\",\"app\":\"FakeGPS Pro v4.1\",\"speed_recorded\":\"1240 km/h\"}"
            );

            FraudAlert alert2 = new FraudAlert(
                    null,
                    sampleDriverId,
                    null,
                    "HIGH_SPEED_ANOMALY",
                    new BigDecimal("82.00"),
                    "{\"reason\":\"Xe máy điện VinFast Feliz vượt quá tốc độ an toàn đô thị.\",\"speed_recorded\":\"118 km/h\",\"speed_limit\":\"50 km/h\",\"route\":\"Đại lộ Thăng Long\"}"
            );

            FraudAlert alert3 = new FraudAlert(
                    null,
                    sampleDriverId,
                    null,
                    "BATTERY_DRAIN_MISMATCH",
                    new BigDecimal("74.20"),
                    "{\"reason\":\"Lượng tiêu hao pin không tương thích với quãng đường di chuyển thực tế (Nghi vấn khống hành trình để nhận thưởng Carbon).\"," +
                            "\"expected_kwh\":\"1.8 kWh\",\"actual_kwh\":\"0.05 kWh\",\"distance\":\"12.4 km\"}"
            );
            alert3.setResolutionStatus("RESOLVED");
            alert3.setResolvedAt(Instant.now());

            fraudAlertRepository.saveAll(Arrays.asList(alert1, alert2, alert3));
        }
    }

    private FraudAlertDto enrichAlertDto(FraudAlert a) {
        String driverName = "Tài xế Hệ Thống";
        String driverPhone = "-";
        String vehiclePlate = "-";
        UUID driverUserId = null;
        String driverAccountStatus = "ACTIVE";
        Boolean driverShiftActive = false;
        Boolean carbonWalletFrozen = false;

        if (a.getDriverId() != null) {
            Optional<DriverProfile> p = driverProfileRepository.findById(a.getDriverId());
            if (p.isPresent()) {
                DriverProfile profile = p.get();
                driverUserId = profile.getUserId();
                driverShiftActive = Boolean.TRUE.equals(profile.getIsActiveShift());
                if (driverUserId != null) {
                    Optional<User> u = userRepository.findById(driverUserId);
                    if (u.isPresent()) {
                        driverName = u.get().getFullName();
                        driverPhone = u.get().getPhoneNumber();
                        driverAccountStatus = u.get().getStatus() != null ? u.get().getStatus().name() : "ACTIVE";
                    }
                    if (ledgerModuleApi != null) {
                        Optional<LedgerAccount> pccAcc = ledgerModuleApi.findAccount(
                                driverUserId, AccountType.USER_CARBON_WALLET, "PCC");
                        carbonWalletFrozen = pccAcc.map(acc -> "FROZEN".equalsIgnoreCase(acc.getStatus())).orElse(false);
                    }
                }
                Optional<Vehicle> vehOpt = vehicleRepository.findByDriverId(profile.getId());
                if (vehOpt.isPresent()) {
                    vehiclePlate = vehOpt.get().getLicensePlate();
                }
            }
        }

        FraudAlertDto dto = FraudAlertDto.fromEntity(a, driverUserId, driverName, driverPhone, vehiclePlate);
        dto.setDriverAccountStatus(driverAccountStatus);
        dto.setDriverShiftActive(driverShiftActive);
        dto.setCarbonWalletFrozen(carbonWalletFrozen);
        return dto;
    }

    @Operation(summary = "Lấy danh sách cảnh báo gian lận GPS & an toàn")
    @GetMapping("/alerts")
    public ResponseEntity<ApiResponse<List<FraudAlertDto>>> getAlerts(
            @RequestParam(required = false) String status) {
        List<FraudAlert> list;
        if (status != null && !status.trim().isEmpty() && !status.equalsIgnoreCase("ALL")) {
            list = fraudAlertRepository.findByResolutionStatusOrderByCreatedAtDesc(status.toUpperCase());
        } else {
            list = fraudAlertRepository.findByOrderByCreatedAtDesc();
        }

        List<FraudAlertDto> dtos = list.stream()
                .map(this::enrichAlertDto)
                .collect(Collectors.toList());

        return ResponseEntity.ok(ApiResponse.ok("Lấy danh sách cảnh báo thành công", dtos));
    }

    @Operation(summary = "Thống kê tổng quan rủi ro & gian lận")
    @GetMapping("/stats")
    public ResponseEntity<ApiResponse<FraudStatsDto>> getStats() {
        long total = fraudAlertRepository.count();
        long pending = fraudAlertRepository.countByResolutionStatus("PENDING");
        long resolved = fraudAlertRepository.countByResolutionStatus("RESOLVED");
        double highRiskRatio = total > 0 ? (double) pending / total * 100.0 : 0.0;

        return ResponseEntity.ok(ApiResponse.ok(new FraudStatsDto(total, pending, resolved, Math.round(highRiskRatio * 10.0) / 10.0)));
    }

    @Operation(summary = "Xử lý / Giải quyết cảnh báo gian lận")
    @PatchMapping("/alerts/{id}/resolve")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_FINANCE')")
    public ResponseEntity<ApiResponse<FraudAlertDto>> resolveAlert(
            @AuthenticationPrincipal UserPrincipal admin,
            @PathVariable UUID id,
            @RequestParam String status) {
        FraudAlert alert = fraudAlertRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy cảnh báo với ID: " + id));

        alert.setResolutionStatus(status.toUpperCase());
        alert.setResolvedBy(admin != null ? admin.getId() : null);
        alert.setResolvedAt(Instant.now());
        FraudAlert saved = fraudAlertRepository.save(alert);

        return ResponseEntity.ok(ApiResponse.ok("Cập nhật trạng thái xử lý cảnh báo thành công",
                enrichAlertDto(saved)));
    }

    @Operation(summary = "Thực thi chế tài đối với tài xế từ cảnh báo gian lận",
            description = "Hỗ trợ: WARN_DRIVER, FORCE_OFFLINE, FREEZE_WALLET, UNFREEZE_WALLET, LOCK_ACCOUNT, UNLOCK_ACCOUNT, LOCK_AND_FREEZE")
    @PostMapping("/alerts/{id}/enforce")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_FINANCE')")
    @Transactional
    public ResponseEntity<ApiResponse<FraudAlertDto>> enforceDriverAction(
            @AuthenticationPrincipal UserPrincipal admin,
            @PathVariable UUID id,
            @RequestBody FraudEnforceRequest request,
            HttpServletRequest httpRequest) {

        FraudAlert alert = fraudAlertRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy cảnh báo với ID: " + id));

        if (alert.getDriverId() == null) {
            throw new BadRequestException("Cảnh báo này không gắn với hồ sơ tài xế cụ thể.");
        }

        DriverProfile profile = driverProfileRepository.findById(alert.getDriverId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy hồ sơ tài xế."));

        User driverUser = userRepository.findById(profile.getUserId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài khoản người dùng của tài xế."));

        String action = request != null && request.getAction() != null
                ? request.getAction().trim().toUpperCase()
                : "";
        String reason = (request != null && request.getReason() != null && !request.getReason().isBlank())
                ? request.getReason().trim()
                : defaultReasonForAlert(alert.getAlertType());

        UUID adminId = admin != null ? admin.getId() : null;
        String adminEmail = admin != null ? admin.getUsername() : "admin";
        String ipAddress = httpRequest != null ? httpRequest.getRemoteAddr() : "unknown";

        String resultMessage;
        switch (action) {
            case "WARN_DRIVER" -> {
                pushDriverEnforcement(profile.getId(), "WARNING",
                        "Cảnh cáo vi phạm an toàn & GPS", reason, alert);
                recordAudit(adminId, adminEmail, "FRAUD_WARN_DRIVER", "DriverProfile",
                        profile.getId().toString(), null, Map.of("reason", reason, "alertId", alert.getId().toString()), ipAddress);
                resultMessage = "Đã gửi cảnh cáo trực tiếp tới ứng dụng tài xế " + driverUser.getFullName() + "!";
            }
            case "FORCE_OFFLINE" -> {
                forceDriverOffline(profile);
                pushDriverEnforcement(profile.getId(), "FORCE_OFFLINE",
                        "Ca làm việc đã bị tạm dừng", reason, alert);
                recordAudit(adminId, adminEmail, "FRAUD_FORCE_OFFLINE", "DriverProfile",
                        profile.getId().toString(), Map.of("isActiveShift", true),
                        Map.of("isActiveShift", false, "reason", reason), ipAddress);
                resultMessage = "Đã đình chỉ ca làm việc (Offline) và gỡ tài xế " + driverUser.getFullName() + " khỏi hàng đợi nhận chuyến!";
            }
            case "FREEZE_WALLET" -> {
                if (ledgerModuleApi == null) {
                    throw new BadRequestException("Dịch vụ sổ cái Carbon chưa sẵn sàng.");
                }
                ledgerModuleApi.freezeUserCarbonWallets(driverUser.getId(), adminId, adminEmail, reason, ipAddress);
                pushDriverEnforcement(profile.getId(), "WALLET_FROZEN",
                        "Ví Carbon & Điểm Xanh đã bị đóng băng", reason, alert);
                resultMessage = "Đã ĐÓNG BĂNG Ví Carbon & Điểm Xanh của tài xế " + driverUser.getFullName() + "!";
            }
            case "UNFREEZE_WALLET" -> {
                if (ledgerModuleApi == null) {
                    throw new BadRequestException("Dịch vụ sổ cái Carbon chưa sẵn sàng.");
                }
                ledgerModuleApi.unfreezeUserCarbonWallets(driverUser.getId(), adminId, adminEmail, reason, ipAddress);
                pushDriverEnforcement(profile.getId(), "WALLET_UNFROZEN",
                        "Ví Carbon & Điểm Xanh đã được mở khóa", reason, alert);
                resultMessage = "Đã MỞ KHÓA Ví Carbon & Điểm Xanh của tài xế " + driverUser.getFullName() + "!";
            }
            case "LOCK_ACCOUNT" -> {
                String prevStatus = driverUser.getStatus().name();
                driverUser.setStatus(UserStatus.SUSPENDED);
                userRepository.save(driverUser);
                forceDriverOffline(profile);
                pushDriverEnforcement(profile.getId(), "ACCOUNT_LOCKED",
                        "Tài khoản tài xế đã bị tạm khóa", reason, alert);
                recordAudit(adminId, adminEmail, "FRAUD_LOCK_DRIVER_ACCOUNT", "User",
                        driverUser.getId().toString(), Map.of("status", prevStatus),
                        Map.of("status", "SUSPENDED", "reason", reason, "alertId", alert.getId().toString()), ipAddress);
                resultMessage = "Đã KHÓA tài khoản (SUSPENDED) và đình chỉ ca làm việc của tài xế " + driverUser.getFullName() + "!";
            }
            case "UNLOCK_ACCOUNT" -> {
                String prevStatus = driverUser.getStatus().name();
                driverUser.setStatus(UserStatus.ACTIVE);
                userRepository.save(driverUser);
                recordAudit(adminId, adminEmail, "FRAUD_UNLOCK_DRIVER_ACCOUNT", "User",
                        driverUser.getId().toString(), Map.of("status", prevStatus),
                        Map.of("status", "ACTIVE", "reason", reason), ipAddress);
                resultMessage = "Đã MỞ KHÓA tài khoản tài xế " + driverUser.getFullName() + " (ACTIVE)!";
            }
            case "LOCK_AND_FREEZE" -> {
                String prevStatus = driverUser.getStatus().name();
                driverUser.setStatus(UserStatus.SUSPENDED);
                userRepository.save(driverUser);
                forceDriverOffline(profile);
                if (ledgerModuleApi != null) {
                    ledgerModuleApi.freezeUserCarbonWallets(driverUser.getId(), adminId, adminEmail, reason, ipAddress);
                }
                alert.setResolutionStatus("RESOLVED");
                alert.setResolvedBy(adminId);
                alert.setResolvedAt(Instant.now());
                fraudAlertRepository.save(alert);

                pushDriverEnforcement(profile.getId(), "ACCOUNT_LOCKED",
                        "Tài khoản bị khóa & Ví Carbon bị đóng băng", reason, alert);
                recordAudit(adminId, adminEmail, "FRAUD_LOCK_AND_FREEZE", "User",
                        driverUser.getId().toString(), Map.of("status", prevStatus),
                        Map.of("status", "SUSPENDED", "walletFrozen", true, "reason", reason, "alertId", alert.getId().toString()), ipAddress);
                resultMessage = "Đã KHÓA tài khoản, ĐÓNG BĂNG ví Carbon, đình chỉ ca và đóng cảnh báo cho tài xế " + driverUser.getFullName() + "!";
            }
            default -> throw new BadRequestException("Hành động xử lý không hợp lệ: " + action);
        }

        if (Boolean.TRUE.equals(request != null ? request.getMarkResolved() : null)
                && !"RESOLVED".equalsIgnoreCase(alert.getResolutionStatus())) {
            alert.setResolutionStatus("RESOLVED");
            alert.setResolvedBy(adminId);
            alert.setResolvedAt(Instant.now());
            fraudAlertRepository.save(alert);
        }

        return ResponseEntity.ok(ApiResponse.ok(resultMessage, enrichAlertDto(alert)));
    }

    private void forceDriverOffline(DriverProfile profile) {
        profile.setIsActiveShift(false);
        driverProfileRepository.save(profile);
        if (driverGeoRepository != null) {
            vehicleRepository.findByDriverId(profile.getId())
                    .ifPresent(v -> driverGeoRepository.removeLocation(profile.getId(), v.getVehicleType()));
        }
    }

    private void pushDriverEnforcement(UUID driverId, String action, String title, String message, FraudAlert alert) {
        if (messagingTemplate == null || driverId == null) return;
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("action", action);
        payload.put("title", title);
        payload.put("message", message);
        payload.put("alertId", alert.getId());
        payload.put("alertType", alert.getAlertType());
        payload.put("riskScore", alert.getRiskScore());
        payload.put("timestamp", Instant.now().toString());
        messagingTemplate.convertAndSend("/topic/driver-enforcement/" + driverId, payload);
        if (notificationModuleApi != null) {
            driverProfileRepository.findById(driverId).ifPresent(p -> {
                if (p.getUserId() != null) {
                    notificationModuleApi.notifyUser(
                            p.getUserId(),
                            "FRAUD_ENFORCEMENT_" + action,
                            title,
                            message,
                            Map.of("action", action, "alertId", alert.getId().toString())
                    );
                }
            });
        }
    }

    private void recordAudit(UUID adminId, String adminEmail, String action, String targetType,
                             String targetId, Object before, Object after, String ipAddress) {
        if (auditLogService != null) {
            auditLogService.record(adminId, adminEmail, action, targetType, targetId, before, after, ipAddress);
        }
    }

    private String defaultReasonForAlert(String alertType) {
        return switch (alertType != null ? alertType : "") {
            case "GPS_SPOOFING" -> "Phát hiện giả lập vị trí GPS (Mock Location / nhảy cóc tọa độ) bất thường.";
            case "HIGH_SPEED_ANOMALY" -> "Vi phạm tốc độ an toàn vượt ngưỡng 120 km/h.";
            case "BATTERY_DRAIN_MISMATCH" -> "Lệch tiêu hao pin so với quãng đường (nghi vấn cày điểm Carbon).";
            default -> "Vi phạm chính sách an toàn và chống gian lận hệ thống.";
        };
    }
}
