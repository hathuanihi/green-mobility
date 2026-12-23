package com.greenmobility.modules.analytics.controller;

import com.greenmobility.common.response.ApiResponse;
import com.greenmobility.common.security.UserPrincipal;
import com.greenmobility.modules.analytics.dto.AnalyticsDtos;
import com.greenmobility.modules.analytics.service.PersonalReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@Tag(name = "7. Personal Green Reports", description = "Báo cáo tác động môi trường ESG cá nhân theo Tuần / Tháng / Năm cho Khách hàng và Tài xế")
@RestController
@RequestMapping("/reports")
public class PersonalReportController {

    private final PersonalReportService personalReportService;

    public PersonalReportController(PersonalReportService personalReportService) {
        this.personalReportService = personalReportService;
    }

    @Operation(summary = "Xem báo cáo tác động xanh cá nhân (Tuần / Tháng / Năm)")
    @GetMapping("/personal")
    public ResponseEntity<ApiResponse<AnalyticsDtos.PersonalReportDto>> getPersonalReport(
            @AuthenticationPrincipal UserPrincipal currentUser,
            @RequestParam(defaultValue = "WEEKLY") String period) {
        String role = currentUser.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .findFirst()
                .orElse("ROLE_CUSTOMER");
        return ResponseEntity.ok(ApiResponse.ok("Lấy báo cáo xanh cá nhân thành công",
                personalReportService.getPersonalReport(currentUser.getId(), role, period)));
    }
}
