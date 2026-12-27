package com.greenmobility.modules.pricing.controller;

import com.greenmobility.common.response.ApiResponse;
import com.greenmobility.modules.pricing.dto.PricingDtos;
import com.greenmobility.modules.pricing.service.PromoCampaignService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "8b. Public Promotions", description = "Danh sách mã khuyến mãi nền tảng đang hoạt động")
@RestController
@RequestMapping("/pricing/promos")
public class PublicPromoController {

    private final PromoCampaignService promoCampaignService;

    public PublicPromoController(PromoCampaignService promoCampaignService) {
        this.promoCampaignService = promoCampaignService;
    }

    @Operation(summary = "Lấy danh sách mã khuyến mãi nền tảng còn lượt sử dụng")
    @GetMapping("/active")
    public ResponseEntity<ApiResponse<List<PricingDtos.PublicPromoDto>>> getActivePromos(
            @RequestParam(required = false) String vehicleType) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Lấy danh sách khuyến mãi đang hoạt động thành công",
                promoCampaignService.listPublicActivePromos(vehicleType)
        ));
    }
}
