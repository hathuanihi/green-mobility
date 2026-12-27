package com.greenmobility.modules.pricing.controller;

import com.greenmobility.common.response.ApiResponse;
import com.greenmobility.common.security.UserPrincipal;
import com.greenmobility.modules.drivervehicle.entity.VehicleType;
import com.greenmobility.modules.pricing.dto.PricingDtos;
import com.greenmobility.modules.pricing.service.FareConfigService;
import com.greenmobility.modules.pricing.service.PromoCampaignService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@Tag(name = "8. Admin Dynamic Pricing & Promotions", description = "Quản trị phiên bản bảng giá cước động và chiến dịch khuyến mãi nền tảng")
@RestController
@RequestMapping("/admin/pricing")
@PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_FINANCE', 'ROLE_OPERATOR')")
public class AdminPricingController {

    private final FareConfigService fareConfigService;
    private final PromoCampaignService promoCampaignService;

    public AdminPricingController(FareConfigService fareConfigService,
                                  PromoCampaignService promoCampaignService) {
        this.fareConfigService = fareConfigService;
        this.promoCampaignService = promoCampaignService;
    }

    @Operation(summary = "Danh sách biểu giá cước đang áp dụng cho 3 dòng xe điện")
    @GetMapping("/fares")
    public ResponseEntity<ApiResponse<List<PricingDtos.FareConfigDto>>> getActiveFares() {
        return ResponseEntity.ok(ApiResponse.ok("Lấy biểu giá đang áp dụng thành công", fareConfigService.listActiveConfigs()));
    }

    @Operation(summary = "Lịch sử phiên bản biểu giá cước")
    @GetMapping("/fares/history")
    public ResponseEntity<ApiResponse<List<PricingDtos.FareConfigDto>>> getFareHistory(
            @RequestParam(required = false) VehicleType vehicleType) {
        return ResponseEntity.ok(ApiResponse.ok("Lấy lịch sử biểu giá thành công", fareConfigService.listHistory(vehicleType)));
    }

    @Operation(summary = "Cập nhật biểu giá mới (đóng phiên bản cũ, lưu audit trail)")
    @PutMapping("/fares/{vehicleType}")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_FINANCE')")
    public ResponseEntity<ApiResponse<PricingDtos.FareConfigDto>> updateFareConfig(
            @AuthenticationPrincipal UserPrincipal admin,
            @PathVariable VehicleType vehicleType,
            @Valid @RequestBody PricingDtos.UpdateFareConfigRequest request,
            HttpServletRequest httpRequest) {
        PricingDtos.FareConfigDto updated = fareConfigService.updateFareConfig(
                vehicleType, request,
                admin != null ? admin.getId() : null,
                admin != null ? admin.getUsername() : "admin",
                httpRequest != null ? httpRequest.getRemoteAddr() : "unknown"
        );
        return ResponseEntity.ok(ApiResponse.ok("Cập nhật biểu giá mới thành công", updated));
    }

    @Operation(summary = "Danh sách toàn bộ chiến dịch khuyến mãi nền tảng")
    @GetMapping("/promos")
    public ResponseEntity<ApiResponse<List<PricingDtos.PromoCampaignDto>>> getPromos() {
        return ResponseEntity.ok(ApiResponse.ok("Lấy danh sách khuyến mãi thành công", promoCampaignService.listAllCampaigns()));
    }

    @Operation(summary = "Tạo chiến dịch khuyến mãi nền tảng mới")
    @PostMapping("/promos")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_FINANCE')")
    public ResponseEntity<ApiResponse<PricingDtos.PromoCampaignDto>> createPromo(
            @AuthenticationPrincipal UserPrincipal admin,
            @Valid @RequestBody PricingDtos.CreatePromoCampaignRequest request,
            HttpServletRequest httpRequest) {
        PricingDtos.PromoCampaignDto created = promoCampaignService.createCampaign(
                request,
                admin != null ? admin.getId() : null,
                admin != null ? admin.getUsername() : "admin",
                httpRequest != null ? httpRequest.getRemoteAddr() : "unknown"
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Tạo chiến dịch khuyến mãi thành công", created));
    }

    @Operation(summary = "Cập nhật thông tin chiến dịch khuyến mãi")
    @PutMapping("/promos/{id}")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_FINANCE')")
    public ResponseEntity<ApiResponse<PricingDtos.PromoCampaignDto>> updatePromo(
            @AuthenticationPrincipal UserPrincipal admin,
            @PathVariable UUID id,
            @Valid @RequestBody PricingDtos.UpdatePromoCampaignRequest request,
            HttpServletRequest httpRequest) {
        PricingDtos.PromoCampaignDto updated = promoCampaignService.updateCampaign(
                id, request,
                admin != null ? admin.getId() : null,
                admin != null ? admin.getUsername() : "admin",
                httpRequest != null ? httpRequest.getRemoteAddr() : "unknown"
        );
        return ResponseEntity.ok(ApiResponse.ok("Cập nhật chiến dịch khuyến mãi thành công", updated));
    }

    @Operation(summary = "Bật hoặc tạm dừng chiến dịch khuyến mãi")
    @PatchMapping("/promos/{id}/status")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_FINANCE')")
    public ResponseEntity<ApiResponse<PricingDtos.PromoCampaignDto>> togglePromoStatus(
            @AuthenticationPrincipal UserPrincipal admin,
            @PathVariable UUID id,
            @RequestParam boolean active,
            HttpServletRequest httpRequest) {
        PricingDtos.PromoCampaignDto updated = promoCampaignService.toggleStatus(
                id, active,
                admin != null ? admin.getId() : null,
                admin != null ? admin.getUsername() : "admin",
                httpRequest != null ? httpRequest.getRemoteAddr() : "unknown"
        );
        return ResponseEntity.ok(ApiResponse.ok(active ? "Đã kích hoạt chiến dịch" : "Đã tạm dừng chiến dịch", updated));
    }
}
