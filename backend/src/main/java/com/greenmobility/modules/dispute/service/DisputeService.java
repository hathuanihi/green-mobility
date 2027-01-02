package com.greenmobility.modules.dispute.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.greenmobility.common.exception.PaymentBusinessException;
import com.greenmobility.common.platform.service.AuditLogService;
import com.greenmobility.modules.dispute.dto.DisputeDtos;
import com.greenmobility.modules.dispute.entity.DisputeCategory;
import com.greenmobility.modules.dispute.entity.DisputeStatus;
import com.greenmobility.modules.dispute.entity.TripDispute;
import com.greenmobility.modules.dispute.repository.TripDisputeRepository;
import com.greenmobility.modules.fraud.api.FraudModuleApi;
import com.greenmobility.modules.ledger.api.LedgerModuleApi;
import com.greenmobility.modules.ledger.api.PostingEntry;
import com.greenmobility.modules.ledger.api.PostingRequest;
import com.greenmobility.modules.ledger.domain.AccountType;
import com.greenmobility.modules.ledger.domain.EntryType;
import com.greenmobility.modules.ledger.domain.LedgerAccount;
import com.greenmobility.modules.ledger.domain.LedgerTransaction;
import com.greenmobility.modules.ledger.domain.LedgerTxType;
import com.greenmobility.modules.notification.api.NotificationModuleApi;
import com.greenmobility.modules.payment.api.PaymentModuleApi;
import com.greenmobility.modules.trip.api.TripModuleApi;
import com.greenmobility.modules.trip.api.TripSnapshotDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class DisputeService {

    private static final Logger log = LoggerFactory.getLogger(DisputeService.class);
    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter CODE_DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final List<DisputeStatus> ACTIVE_STATUSES = List.of(DisputeStatus.OPEN, DisputeStatus.INVESTIGATING);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final TripDisputeRepository disputeRepository;
    private final TripModuleApi tripModuleApi;
    private final PaymentModuleApi paymentModuleApi;
    private final LedgerModuleApi ledgerModuleApi;
    private final FraudModuleApi fraudModuleApi;
    private final ObjectMapper objectMapper;
    private final AuditLogService auditLogService;
    private final SimpMessagingTemplate messagingTemplate;

    @Autowired(required = false)
    private NotificationModuleApi notificationModuleApi;

    @Autowired
    public DisputeService(TripDisputeRepository disputeRepository,
                          TripModuleApi tripModuleApi,
                          @Autowired(required = false) PaymentModuleApi paymentModuleApi,
                          @Autowired(required = false) LedgerModuleApi ledgerModuleApi,
                          @Autowired(required = false) FraudModuleApi fraudModuleApi,
                          ObjectMapper objectMapper,
                          @Autowired(required = false) AuditLogService auditLogService,
                          @Autowired(required = false) SimpMessagingTemplate messagingTemplate) {
        this.disputeRepository = disputeRepository;
        this.tripModuleApi = tripModuleApi;
        this.paymentModuleApi = paymentModuleApi;
        this.ledgerModuleApi = ledgerModuleApi;
        this.fraudModuleApi = fraudModuleApi;
        this.objectMapper = objectMapper;
        this.auditLogService = auditLogService;
        this.messagingTemplate = messagingTemplate;
    }

    @Transactional
    public DisputeDtos.TripDisputeDto createDispute(UUID reporterId, String reporterRole,
                                                    DisputeDtos.CreateDisputeRequest req) {
        TripSnapshotDto trip = tripModuleApi.getTrip(req.tripId())
                .orElseThrow(() -> new PaymentBusinessException(HttpStatus.NOT_FOUND, "TRIP_NOT_FOUND",
                        "Không tìm thấy chuyến đi"));

        boolean isCustomer = reporterId.equals(trip.customerId());
        boolean isDriver = trip.driverUserId() != null && reporterId.equals(trip.driverUserId());
        if (!isCustomer && !isDriver) {
            throw new PaymentBusinessException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                    "Bạn chỉ có thể khiếu nại chuyến đi mà bạn tham gia");
        }

        if (disputeRepository.existsByTripIdAndReporterIdAndStatusIn(req.tripId(), reporterId, ACTIVE_STATUSES)) {
            throw new PaymentBusinessException(HttpStatus.CONFLICT, "DISPUTE_ALREADY_OPEN",
                    "Bạn đã có một khiếu nại đang được xử lý cho chuyến đi này");
        }

        TripDispute d = new TripDispute();
        d.setDisputeCode(generateDisputeCode());
        d.setTripId(trip.id());
        d.setReporterId(reporterId);
        d.setReporterRole(isDriver && !isCustomer ? "DRIVER" : "CUSTOMER");
        d.setCategory(req.category());
        d.setDescription(req.description().trim());
        d.setEvidenceUrls(serializeList(req.evidenceUrls()));
        d.setStatus(DisputeStatus.OPEN);
        d.setPriority(resolvePriority(req.category()));

        TripDispute saved = disputeRepository.save(d);
        DisputeDtos.TripDisputeDto dto = toDto(saved, trip.tripCode());
        pushAdminNotification("DISPUTE_CREATED", dto);
        sendDisputeCreatedNotifications(saved, trip.tripCode());
        log.info("Created dispute {} for trip {} by user {} ({})",
                saved.getDisputeCode(), trip.tripCode(), reporterId, saved.getReporterRole());
        return dto;
    }

    @Transactional(readOnly = true)
    public List<DisputeDtos.TripDisputeDto> getMyDisputes(UUID userId) {
        return disputeRepository.findByReporterIdOrderByCreatedAtDesc(userId).stream()
                .map(d -> toDto(d, resolveTripCode(d.getTripId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public DisputeDtos.TripDisputeDto getMyDisputeDetail(UUID disputeId, UUID userId) {
        TripDispute d = disputeRepository.findById(disputeId)
                .orElseThrow(() -> new PaymentBusinessException(HttpStatus.NOT_FOUND, "DISPUTE_NOT_FOUND",
                        "Không tìm thấy khiếu nại"));
        if (!userId.equals(d.getReporterId())) {
            throw new PaymentBusinessException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                    "Bạn không có quyền xem khiếu nại của người khác");
        }
        return toDto(d, resolveTripCode(d.getTripId()));
    }

    @Transactional(readOnly = true)
    public List<DisputeDtos.TripDisputeDto> searchAdmin(DisputeStatus status, String priority, DisputeCategory category) {
        String normPriority = (priority != null && !priority.isBlank() && !"ALL".equalsIgnoreCase(priority))
                ? priority.trim().toUpperCase(Locale.ROOT) : null;
        return disputeRepository.searchAdmin(status, normPriority, category).stream()
                .map(d -> toDto(d, resolveTripCode(d.getTripId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public DisputeDtos.AdminDisputeDetailDto getAdminDetail(UUID disputeId) {
        TripDispute d = disputeRepository.findById(disputeId)
                .orElseThrow(() -> new PaymentBusinessException(HttpStatus.NOT_FOUND, "DISPUTE_NOT_FOUND",
                        "Không tìm thấy khiếu nại"));
        TripSnapshotDto trip = tripModuleApi.getTrip(d.getTripId()).orElse(null);
        List<FraudModuleApi.FraudAlertSummaryDto> alerts = fraudModuleApi != null
                ? fraudModuleApi.getAlertsForTrip(d.getTripId())
                : List.of();
        return new DisputeDtos.AdminDisputeDetailDto(
                toDto(d, trip != null ? trip.tripCode() : null), trip, alerts
        );
    }

    @Transactional
    public DisputeDtos.TripDisputeDto assignDispute(UUID disputeId, UUID adminId, String adminEmail, String ipAddress) {
        TripDispute d = disputeRepository.findById(disputeId)
                .orElseThrow(() -> new PaymentBusinessException(HttpStatus.NOT_FOUND, "DISPUTE_NOT_FOUND",
                        "Không tìm thấy khiếu nại"));
        if (d.getStatus().isTerminal()) {
            throw new PaymentBusinessException(HttpStatus.CONFLICT, "DISPUTE_ALREADY_RESOLVED",
                    "Khiếu nại này đã được giải quyết");
        }
        d.setAssignedAdminId(adminId);
        d.setStatus(DisputeStatus.INVESTIGATING);
        d.setUpdatedAt(Instant.now());
        TripDispute saved = disputeRepository.save(d);

        recordAudit(adminId, adminEmail, "DISPUTE_ASSIGNED", saved.getId().toString(),
                Map.of("status", "OPEN"), Map.of("status", "INVESTIGATING", "assignedAdminId", String.valueOf(adminId)), ipAddress);
        DisputeDtos.TripDisputeDto dto = toDto(saved, resolveTripCode(saved.getTripId()));
        pushAdminNotification("DISPUTE_UPDATED", dto);
        sendDisputeAssignedNotification(saved, dto.tripCode());
        return dto;
    }

    @Transactional
    public DisputeDtos.TripDisputeDto resolveDispute(UUID disputeId, UUID adminId, String adminEmail,
                                                     DisputeDtos.ResolveDisputeRequest req, String ipAddress) {
        TripDispute d = disputeRepository.findById(disputeId)
                .orElseThrow(() -> new PaymentBusinessException(HttpStatus.NOT_FOUND, "DISPUTE_NOT_FOUND",
                        "Không tìm thấy khiếu nại"));
        if (d.getStatus().isTerminal()) {
            throw new PaymentBusinessException(HttpStatus.CONFLICT, "DISPUTE_ALREADY_RESOLVED",
                    "Khiếu nại này đã được giải quyết trước đó");
        }
        if (req.resolutionStatus() == null || !req.resolutionStatus().isTerminal()) {
            throw new PaymentBusinessException(HttpStatus.BAD_REQUEST, "DISPUTE_INVALID_RESOLUTION",
                    "Trạng thái kết thúc phải là RESOLVED_REFUNDED, RESOLVED_COMPENSATED, RESOLVED_NO_ACTION hoặc REJECTED");
        }
        if (req.resolutionNote() == null || req.resolutionNote().trim().length() < 10) {
            throw new PaymentBusinessException(HttpStatus.BAD_REQUEST, "DISPUTE_INVALID_RESOLUTION",
                    "Ghi chú xử lý phải có ít nhất 10 ký tự");
        }

        DisputeStatus prevStatus = d.getStatus();
        Instant now = Instant.now();

        switch (req.resolutionStatus()) {
            case RESOLVED_REFUNDED -> {
                long amount = req.refundAmountVnd() != null ? req.refundAmountVnd() : 0L;
                if (amount <= 0) {
                    throw new PaymentBusinessException(HttpStatus.BAD_REQUEST, "DISPUTE_INVALID_RESOLUTION",
                            "Số tiền hoàn phải lớn hơn 0 khi chọn RESOLVED_REFUNDED");
                }
                if (paymentModuleApi == null) {
                    throw new PaymentBusinessException(HttpStatus.INTERNAL_SERVER_ERROR, "PAYMENT_UNAVAILABLE",
                            "Dịch vụ hoàn tiền hiện không khả dụng");
                }
                UUID paymentId = paymentModuleApi.refundTripForDispute(
                        adminId, adminEmail, d.getTripId(), amount,
                        "Hoàn tiền khiếu nại " + d.getDisputeCode() + ": " + req.resolutionNote().trim(),
                        ipAddress
                );
                d.setRefundPaymentId(paymentId);
                d.setRefundAmountVnd(BigDecimal.valueOf(amount));
                d.setResolutionAction("REFUND_TO_WALLET");
            }
            case RESOLVED_COMPENSATED -> {
                int pts = req.compensationEcoPoints() != null ? req.compensationEcoPoints() : 0;
                if (pts < 1 || pts > 5000) {
                    throw new PaymentBusinessException(HttpStatus.BAD_REQUEST, "DISPUTE_INVALID_RESOLUTION",
                            "Điểm EcoPoints đền bù phải nằm trong khoảng [1, 5000]");
                }
                if (ledgerModuleApi == null) {
                    throw new PaymentBusinessException(HttpStatus.INTERNAL_SERVER_ERROR, "LEDGER_UNAVAILABLE",
                            "Dịch vụ sổ cái hiện không khả dụng");
                }
                LedgerAccount reserve = ledgerModuleApi.getSystemAccount(AccountType.SYSTEM_LOYALTY_RESERVE, "ECO_POINT");
                LedgerAccount userPts = ledgerModuleApi.getOrCreatePointsWallet(d.getReporterId());
                PostingRequest postReq = new PostingRequest(
                        null,
                        d.getTripId(),
                        LedgerTxType.DISPUTE_COMPENSATION,
                        "Đền bù thiện chí khiếu nại " + d.getDisputeCode() + ": " + req.resolutionNote().trim(),
                        "DISP-COMP:" + d.getId(),
                        "DISPUTE",
                        d.getId(),
                        null,
                        List.of(
                                new PostingEntry(reserve.getId(), EntryType.DEBIT, BigDecimal.valueOf(pts)),
                                new PostingEntry(userPts.getId(), EntryType.CREDIT, BigDecimal.valueOf(pts))
                        ),
                        true
                );
                LedgerTransaction tx = ledgerModuleApi.post(postReq);
                d.setCompensationLedgerTxId(tx.getId());
                d.setCompensationEcoPoints(pts);
                d.setResolutionAction("COMPENSATE_ECO_POINTS");
            }
            case RESOLVED_NO_ACTION -> d.setResolutionAction("NO_FINANCIAL_ADJUSTMENT");
            case REJECTED -> d.setResolutionAction("REJECTED");
            default -> { /* unreachable */ }
        }

        d.setStatus(req.resolutionStatus());
        d.setResolutionNote(req.resolutionNote().trim());
        d.setResolvedBy(adminId);
        d.setResolvedAt(now);
        d.setUpdatedAt(now);
        if (d.getAssignedAdminId() == null) {
            d.setAssignedAdminId(adminId);
        }

        TripDispute saved = disputeRepository.save(d);
        recordAudit(adminId, adminEmail, "DISPUTE_RESOLVED", saved.getId().toString(),
                Map.of("status", prevStatus.name()),
                Map.of("status", saved.getStatus().name(),
                        "refundAmountVnd", saved.getRefundAmountVnd(),
                        "compensationEcoPoints", saved.getCompensationEcoPoints()),
                ipAddress);

        DisputeDtos.TripDisputeDto dto = toDto(saved, resolveTripCode(saved.getTripId()));
        pushAdminNotification("DISPUTE_RESOLVED", dto);
        pushUserNotification(saved.getReporterId(), dto);
        sendDisputeResolvedNotification(saved, dto.tripCode());
        return dto;
    }

    @Transactional(readOnly = true)
    public DisputeDtos.DisputeSummaryStatsDto getSummaryStats() {
        return new DisputeDtos.DisputeSummaryStatsDto(
                disputeRepository.count(),
                disputeRepository.countByStatus(DisputeStatus.OPEN),
                disputeRepository.countByStatus(DisputeStatus.INVESTIGATING),
                disputeRepository.countByStatus(DisputeStatus.RESOLVED_REFUNDED),
                disputeRepository.countByStatus(DisputeStatus.RESOLVED_COMPENSATED),
                disputeRepository.countByStatus(DisputeStatus.REJECTED)
        );
    }

    private String resolvePriority(DisputeCategory category) {
        return switch (category) {
            case SAFETY -> "URGENT";
            case OVERCHARGE, PAYMENT_ISSUE -> "HIGH";
            case LONG_ROUTE, DRIVER_BEHAVIOR, LOST_ITEM, CARBON_MISMATCH -> "MEDIUM";
            case OTHER -> "LOW";
        };
    }

    private String generateDisputeCode() {
        String date = LocalDate.now(VN_ZONE).format(CODE_DATE_FMT);
        int rand = 1000 + RANDOM.nextInt(9000);
        return "DSP-" + date + "-" + rand;
    }

    private String resolveTripCode(UUID tripId) {
        return tripModuleApi.getTrip(tripId).map(TripSnapshotDto::tripCode).orElse(null);
    }

    private DisputeDtos.TripDisputeDto toDto(TripDispute d, String tripCode) {
        return new DisputeDtos.TripDisputeDto(
                d.getId(), d.getDisputeCode(), d.getTripId(), tripCode,
                d.getReporterId(), d.getReporterRole(), d.getCategory(),
                d.getDescription(), parseList(d.getEvidenceUrls()),
                d.getStatus(), d.getPriority(), d.getAssignedAdminId(),
                d.getResolutionAction(), d.getResolutionNote(),
                d.getRefundAmountVnd(), d.getCompensationEcoPoints() != null ? d.getCompensationEcoPoints() : 0,
                d.getRefundPaymentId(), d.getCompensationLedgerTxId(),
                d.getResolvedBy(), d.getResolvedAt(), d.getCreatedAt(), d.getUpdatedAt()
        );
    }

    private void pushAdminNotification(String eventType, DisputeDtos.TripDisputeDto dto) {
        if (messagingTemplate == null) return;
        try {
            messagingTemplate.convertAndSend("/topic/admin/disputes",
                    Map.of("eventType", eventType, "dispute", dto, "timestamp", Instant.now().toString()));
        } catch (Exception e) {
            log.debug("Failed to push admin dispute notification: {}", e.getMessage());
        }
    }

    private void pushUserNotification(UUID userId, DisputeDtos.TripDisputeDto dto) {
        if (messagingTemplate == null || userId == null) return;
        try {
            messagingTemplate.convertAndSendToUser(userId.toString(), "/queue/disputes",
                    Map.of("eventType", "DISPUTE_RESOLVED", "dispute", dto, "timestamp", Instant.now().toString()));
        } catch (Exception e) {
            log.debug("Failed to push user dispute notification: {}", e.getMessage());
        }
    }

    private void sendDisputeCreatedNotifications(TripDispute dispute, String tripCode) {
        if (notificationModuleApi == null) return;
        String categoryLabel = formatCategoryLabel(dispute.getCategory());
        String priorityLabel = formatPriorityLabel(dispute.getPriority());
        String roleLabel = "DRIVER".equalsIgnoreCase(dispute.getReporterRole()) ? "Tài xế" : "Khách hàng";
        String tripRef = (tripCode != null && !tripCode.isBlank()) ? tripCode : dispute.getTripId().toString();
        String desc = dispute.getDescription() != null ? dispute.getDescription().trim() : "";
        String snippet = desc.length() > 110 ? desc.substring(0, 107) + "..." : desc;

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("disputeId", dispute.getId().toString());
        payload.put("disputeCode", dispute.getDisputeCode());
        payload.put("tripId", dispute.getTripId().toString());
        payload.put("tripCode", tripRef);
        payload.put("category", dispute.getCategory().name());
        payload.put("priority", dispute.getPriority());

        notificationModuleApi.notifyAdmins(
                "DISPUTE_CREATED",
                "Khiếu nại mới " + dispute.getDisputeCode() + " • " + categoryLabel,
                roleLabel + " khiếu nại chuyến " + tripRef + " (Ưu tiên: " + priorityLabel + "): " + snippet,
                payload
        );

        notificationModuleApi.notifyUser(
                dispute.getReporterId(),
                "DISPUTE_SUBMITTED",
                "Đã gửi khiếu nại " + dispute.getDisputeCode(),
                "Khiếu nại (" + categoryLabel + ") cho chuyến " + tripRef + " đã được tiếp nhận và đang chờ quản trị viên kiểm tra.",
                payload
        );
    }

    private void sendDisputeAssignedNotification(TripDispute dispute, String tripCode) {
        if (notificationModuleApi == null || dispute.getReporterId() == null) return;
        String tripRef = (tripCode != null && !tripCode.isBlank()) ? tripCode : dispute.getTripId().toString();
        Map<String, Object> payload = Map.of(
                "disputeId", dispute.getId().toString(),
                "disputeCode", dispute.getDisputeCode(),
                "tripId", dispute.getTripId().toString(),
                "status", dispute.getStatus().name()
        );
        notificationModuleApi.notifyUser(
                dispute.getReporterId(),
                "DISPUTE_INVESTIGATING",
                "Khiếu nại " + dispute.getDisputeCode() + " đang được kiểm tra",
                "Đội ngũ hỗ trợ đã tiếp nhận và đang rà soát dữ liệu hành trình chuyến " + tripRef + ".",
                payload
        );
    }

    private void sendDisputeResolvedNotification(TripDispute dispute, String tripCode) {
        if (notificationModuleApi == null || dispute.getReporterId() == null) return;
        String code = dispute.getDisputeCode();
        String note = dispute.getResolutionNote() != null ? dispute.getResolutionNote().trim() : "";
        String notifType = dispute.getStatus() == DisputeStatus.REJECTED ? "DISPUTE_REJECTED" : "DISPUTE_RESOLVED";

        String title;
        String body;
        switch (dispute.getStatus()) {
            case RESOLVED_REFUNDED -> {
                long vnd = dispute.getRefundAmountVnd() != null ? dispute.getRefundAmountVnd().longValue() : 0L;
                String formattedVnd = String.format(Locale.US, "%,d", vnd).replace(',', '.');
                title = "Khiếu nại " + code + " đã hoàn tiền";
                body = "Đã hoàn " + formattedVnd + "đ về Ví Xanh của bạn. " + note;
            }
            case RESOLVED_COMPENSATED -> {
                int pts = dispute.getCompensationEcoPoints() != null ? dispute.getCompensationEcoPoints() : 0;
                title = "Khiếu nại " + code + " đã đền bù EcoPoints";
                body = "Bạn được cộng +" + pts + " EcoPoints thiện chí. " + note;
            }
            case REJECTED -> {
                title = "Khiếu nại " + code + " không được chấp nhận";
                body = "Kết quả rà soát: " + note;
            }
            default -> {
                title = "Khiếu nại " + code + " đã được giải quyết";
                body = "Ghi chú xử lý: " + note;
            }
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("disputeId", dispute.getId().toString());
        payload.put("disputeCode", code);
        payload.put("tripId", dispute.getTripId().toString());
        if (tripCode != null) payload.put("tripCode", tripCode);
        payload.put("status", dispute.getStatus().name());
        if (dispute.getRefundAmountVnd() != null) payload.put("refundAmountVnd", dispute.getRefundAmountVnd());
        if (dispute.getCompensationEcoPoints() != null) payload.put("compensationEcoPoints", dispute.getCompensationEcoPoints());

        notificationModuleApi.notifyUser(dispute.getReporterId(), notifType, title, body, payload);
    }

    private String formatCategoryLabel(DisputeCategory category) {
        if (category == null) return "Khác";
        return switch (category) {
            case OVERCHARGE -> "Thu sai cước phí";
            case LONG_ROUTE -> "Đi vòng / Lộ trình dài";
            case DRIVER_BEHAVIOR -> "Thái độ tài xế";
            case LOST_ITEM -> "Thất lạc hành lý";
            case PAYMENT_ISSUE -> "Lỗi thanh toán";
            case SAFETY -> "An toàn chuyến đi";
            case CARBON_MISMATCH -> "Sai lệch điểm Carbon";
            case OTHER -> "Vấn đề khác";
        };
    }

    private String formatPriorityLabel(String priority) {
        if (priority == null) return "Trung bình";
        return switch (priority.toUpperCase(Locale.ROOT)) {
            case "URGENT" -> "Khẩn cấp";
            case "HIGH" -> "Cao";
            case "MEDIUM" -> "Trung bình";
            case "LOW" -> "Thấp";
            default -> priority;
        };
    }

    private String serializeList(List<String> list) {
        try {
            return objectMapper.writeValueAsString(list != null ? list : List.of());
        } catch (Exception e) {
            return "[]";
        }
    }

    private List<String> parseList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    private void recordAudit(UUID adminId, String adminEmail, String action, String targetId,
                             Object before, Object after, String ipAddress) {
        if (auditLogService != null) {
            auditLogService.record(adminId, adminEmail, action, "TripDispute", targetId, before, after, ipAddress);
        }
    }
}
