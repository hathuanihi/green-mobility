package com.greenmobility.modules.dispute.controller;

import com.greenmobility.common.platform.service.IdempotencyService;
import com.greenmobility.common.response.ApiResponse;
import com.greenmobility.common.security.UserPrincipal;
import com.greenmobility.modules.dispute.dto.DisputeDtos;
import com.greenmobility.modules.dispute.entity.DisputeCategory;
import com.greenmobility.modules.dispute.entity.DisputeStatus;
import com.greenmobility.modules.dispute.service.DisputeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@Tag(name = "9b. Admin Dispute Resolution", description = "Quản trị và giải quyết khiếu nại, hoàn tiền hoặc đền bù EcoPoints")
@RestController
@RequestMapping("/admin/disputes")
@PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_FINANCE', 'ROLE_OPERATOR')")
public class AdminDisputeController {

    private final DisputeService disputeService;
    private final IdempotencyService idempotencyService;

    public AdminDisputeController(DisputeService disputeService,
                                  IdempotencyService idempotencyService) {
        this.disputeService = disputeService;
        this.idempotencyService = idempotencyService;
    }

    @Operation(summary = "Danh sách khiếu nại toàn hệ thống kèm bộ lọc")
    @GetMapping
    public ResponseEntity<ApiResponse<List<DisputeDtos.TripDisputeDto>>> listDisputes(
            @RequestParam(required = false) DisputeStatus status,
            @RequestParam(required = false) String priority,
            @RequestParam(required = false) DisputeCategory category) {
        return ResponseEntity.ok(ApiResponse.ok("Lấy danh sách khiếu nại thành công",
                disputeService.searchAdmin(status, priority, category)));
    }

    @Operation(summary = "Thống kê số lượng khiếu nại theo trạng thái")
    @GetMapping("/stats")
    public ResponseEntity<ApiResponse<DisputeDtos.DisputeSummaryStatsDto>> getStats() {
        return ResponseEntity.ok(ApiResponse.ok(disputeService.getSummaryStats()));
    }

    @Operation(summary = "Chi tiết khiếu nại kèm thông tin chuyến đi và cảnh báo gian lận")
    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<DisputeDtos.AdminDisputeDetailDto>> getDetail(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.ok(disputeService.getAdminDetail(id)));
    }

    @Operation(summary = "Tiếp nhận xử lý khiếu nại (OPEN -> INVESTIGATING)")
    @PostMapping("/{id}/assign")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_FINANCE')")
    public ResponseEntity<ApiResponse<DisputeDtos.TripDisputeDto>> assignDispute(
            @AuthenticationPrincipal UserPrincipal admin,
            @PathVariable UUID id,
            HttpServletRequest httpRequest) {
        DisputeDtos.TripDisputeDto updated = disputeService.assignDispute(
                id, admin.getId(), admin.getUsername(),
                httpRequest != null ? httpRequest.getRemoteAddr() : "unknown"
        );
        return ResponseEntity.ok(ApiResponse.ok("Đã tiếp nhận xử lý khiếu nại", updated));
    }

    @Operation(summary = "Giải quyết khiếu nại (Hoàn tiền / Đền bù EcoPoints / Từ chối)")
    @PostMapping("/{id}/resolve")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_FINANCE')")
    @SuppressWarnings("unchecked")
    public ResponseEntity<ApiResponse<DisputeDtos.TripDisputeDto>> resolveDispute(
            @AuthenticationPrincipal UserPrincipal admin,
            @PathVariable UUID id,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody DisputeDtos.ResolveDisputeRequest request,
            HttpServletRequest httpRequest) {
        String ip = httpRequest != null ? httpRequest.getRemoteAddr() : "unknown";
        return (ResponseEntity<ApiResponse<DisputeDtos.TripDisputeDto>>) (ResponseEntity<?>)
                idempotencyService.executeWithIdempotency(
                        idempotencyKey,
                        admin.getId(),
                        "POST /admin/disputes/" + id + "/resolve",
                        request,
                        ApiResponse.class,
                        true,
                        () -> {
                            DisputeDtos.TripDisputeDto resolved = disputeService.resolveDispute(
                                    id, admin.getId(), admin.getUsername(), request, ip);
                            return ResponseEntity.ok(ApiResponse.ok("Đã giải quyết khiếu nại thành công", resolved));
                        }
                );
    }
}
