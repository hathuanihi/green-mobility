package com.greenmobility.modules.dispute.controller;

import com.greenmobility.common.response.ApiResponse;
import com.greenmobility.common.security.UserPrincipal;
import com.greenmobility.modules.dispute.dto.DisputeDtos;
import com.greenmobility.modules.dispute.service.DisputeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@Tag(name = "9. Trip Disputes", description = "Khách hàng và Tài xế gửi và theo dõi khiếu nại chuyến đi")
@RestController
@RequestMapping("/disputes")
public class DisputeController {

    private final DisputeService disputeService;

    public DisputeController(DisputeService disputeService) {
        this.disputeService = disputeService;
    }

    @Operation(summary = "Gửi khiếu nại chuyến đi mới")
    @PostMapping
    public ResponseEntity<ApiResponse<DisputeDtos.TripDisputeDto>> createDispute(
            @AuthenticationPrincipal UserPrincipal user,
            @Valid @RequestBody DisputeDtos.CreateDisputeRequest request) {
        String role = user.getAuthorities().stream()
                .map(a -> a.getAuthority().replace("ROLE_", ""))
                .findFirst().orElse("CUSTOMER");
        DisputeDtos.TripDisputeDto created = disputeService.createDispute(user.getId(), role, request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Đã gửi khiếu nại thành công. Bộ phận hỗ trợ sẽ phản hồi sớm.", created));
    }

    @Operation(summary = "Danh sách khiếu nại của tôi")
    @GetMapping("/my")
    public ResponseEntity<ApiResponse<List<DisputeDtos.TripDisputeDto>>> getMyDisputes(
            @AuthenticationPrincipal UserPrincipal user) {
        return ResponseEntity.ok(ApiResponse.ok(disputeService.getMyDisputes(user.getId())));
    }

    @Operation(summary = "Xem chi tiết 1 khiếu nại của tôi")
    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<DisputeDtos.TripDisputeDto>> getDisputeDetail(
            @AuthenticationPrincipal UserPrincipal user,
            @PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.ok(disputeService.getMyDisputeDetail(id, user.getId())));
    }
}
