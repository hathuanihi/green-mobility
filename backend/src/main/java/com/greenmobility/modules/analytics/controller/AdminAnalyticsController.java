package com.greenmobility.modules.analytics.controller;

import com.greenmobility.common.response.ApiResponse;
import com.greenmobility.modules.analytics.dto.AnalyticsDtos;
import com.greenmobility.modules.analytics.service.AdminAnalyticsService;
import com.greenmobility.modules.gamification.dto.GamificationDtos;
import com.greenmobility.modules.gamification.service.GamificationService;
import com.greenmobility.modules.gamification.service.LeaderboardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.List;

@Tag(name = "7. Admin Executive & ESG Analytics", description = "Dashboard tổng hợp toàn hệ thống, Xu hướng CO2, Phân bổ đội xe, Khu vực TP.HCM, Leaderboard và Xuất báo cáo ESG Scope 3")
@RestController
@RequestMapping("/admin/analytics")
@PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_FINANCE', 'ROLE_OPERATOR')")
public class AdminAnalyticsController {

    private final AdminAnalyticsService analyticsService;
    private final LeaderboardService leaderboardService;
    private final GamificationService gamificationService;

    public AdminAnalyticsController(AdminAnalyticsService analyticsService,
                                    LeaderboardService leaderboardService,
                                    GamificationService gamificationService) {
        this.analyticsService = analyticsService;
        this.leaderboardService = leaderboardService;
        this.gamificationService = gamificationService;
    }

    @Operation(summary = "Tổng quan KPI điều hành & giảm phát thải toàn hệ thống")
    @GetMapping("/overview")
    public ResponseEntity<ApiResponse<AnalyticsDtos.AdminExecutiveOverviewDto>> getOverview(
            @RequestParam(defaultValue = "ALL_TIME") String period) {
        return ResponseEntity.ok(ApiResponse.ok("Lấy tổng quan hệ thống thành công",
                analyticsService.getExecutiveOverview(period)));
    }

    @Operation(summary = "Biểu đồ xu hướng phát thải Baseline vs EV vs CO2 cắt giảm theo thời gian")
    @GetMapping("/carbon-trend")
    public ResponseEntity<ApiResponse<List<AnalyticsDtos.AdminCarbonTrendPointDto>>> getCarbonTrend(
            @RequestParam(defaultValue = "MONTHLY") String period) {
        return ResponseEntity.ok(ApiResponse.ok("Lấy biểu đồ xu hướng CO2 thành công",
                analyticsService.getCarbonTrend(period)));
    }

    @Operation(summary = "Cơ cấu phương tiện xe điện & đóng góp giảm phát thải")
    @GetMapping("/fleet-distribution")
    public ResponseEntity<ApiResponse<List<AnalyticsDtos.FleetDistributionItemDto>>> getFleetDistribution(
            @RequestParam(defaultValue = "ALL_TIME") String period) {
        return ResponseEntity.ok(ApiResponse.ok("Lấy cơ cấu đội xe thành công",
                analyticsService.getFleetDistribution(period)));
    }

    @Operation(summary = "Phân bố chuyến xe xanh & lượng CO2 giảm theo khu vực TP.HCM")
    @GetMapping("/districts")
    public ResponseEntity<ApiResponse<List<AnalyticsDtos.DistrictCarbonStatDto>>> getDistrictBreakdown(
            @RequestParam(defaultValue = "ALL_TIME") String period) {
        return ResponseEntity.ok(ApiResponse.ok("Lấy thống kê theo khu vực thành công",
                analyticsService.getDistrictBreakdown(period)));
    }

    @Operation(summary = "Bảng xếp hạng Top Khách hàng & Tài xế Sống xanh cho Admin")
    @GetMapping("/leaderboard")
    public ResponseEntity<ApiResponse<GamificationDtos.LeaderboardResponseDto>> getAdminLeaderboard(
            @RequestParam(defaultValue = "MONTHLY") String period,
            @RequestParam(defaultValue = "CUSTOMER") String role,
            @RequestParam(defaultValue = "10") int limit) {
        return ResponseEntity.ok(ApiResponse.ok("Lấy bảng xếp hạng quản trị thành công",
                leaderboardService.getLeaderboard(period, role, limit, null)));
    }

    @Operation(summary = "Thống kê tỷ lệ mở khóa Huy hiệu Sống xanh toàn hệ thống")
    @GetMapping("/badges")
    public ResponseEntity<ApiResponse<List<GamificationDtos.AdminBadgeStatDto>>> getBadgeStats() {
        return ResponseEntity.ok(ApiResponse.ok("Lấy thống kê huy hiệu thành công",
                gamificationService.getAdminBadgeStats()));
    }

    @Operation(summary = "Bản đồ nhiệt mật độ giảm phát thải CO2 TP.HCM (PostGIS GeoJSON)")
    @GetMapping("/heatmap")
    public ResponseEntity<ApiResponse<java.util.Map<String, Object>>> getCarbonHeatmap(
            @RequestParam(defaultValue = "MONTHLY") String period) {
        return ResponseEntity.ok(ApiResponse.ok("Lấy dữ liệu bản đồ nhiệt Carbon thành công",
                analyticsService.getCarbonHeatmapGeoJson(period)));
    }

    @Operation(summary = "Xuất báo cáo kiểm kê khí nhà kính ESG Scope 3 dạng CSV")
    @GetMapping(value = "/esg-export", produces = "text/csv; charset=UTF-8")
    public ResponseEntity<byte[]> exportEsgCsv(
            @RequestParam(defaultValue = "MONTHLY") String period) {
        String csv = analyticsService.generateEsgCsvExport(period);
        String filename = "green-mobility-esg-report-" + period.toLowerCase() + ".csv";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(csv.getBytes(StandardCharsets.UTF_8));
    }
}
