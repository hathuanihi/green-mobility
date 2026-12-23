package com.greenmobility.modules.gamification.controller;

import com.greenmobility.common.response.ApiResponse;
import com.greenmobility.common.security.UserPrincipal;
import com.greenmobility.modules.gamification.dto.GamificationDtos;
import com.greenmobility.modules.gamification.service.GamificationService;
import com.greenmobility.modules.gamification.service.LeaderboardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "7. Gamification & Green Leaderboard", description = "Bảng xếp hạng Sống xanh (Redis ZSET), Huy hiệu Thành tựu (Eco Badges) và Chuỗi ngày Xanh (Green Streaks)")
@RestController
@RequestMapping("/gamification")
public class GamificationController {

    private final GamificationService gamificationService;
    private final LeaderboardService leaderboardService;

    public GamificationController(GamificationService gamificationService,
                                  LeaderboardService leaderboardService) {
        this.gamificationService = gamificationService;
        this.leaderboardService = leaderboardService;
    }

    @Operation(summary = "Xem hồ sơ Gamification cá nhân (Hạng Xanh, Chuỗi ngày, Thứ hạng, Huy hiệu)")
    @GetMapping("/profile")
    public ResponseEntity<ApiResponse<GamificationDtos.GamificationProfileDto>> getProfile(
            @AuthenticationPrincipal UserPrincipal currentUser) {
        String role = extractRole(currentUser);
        return ResponseEntity.ok(ApiResponse.ok("Lấy hồ sơ sống xanh thành công",
                gamificationService.getProfile(currentUser.getId(), role)));
    }

    @Operation(summary = "Xem Bảng xếp hạng Sống xanh theo Tuần / Tháng / Toàn thời gian")
    @GetMapping("/leaderboard")
    public ResponseEntity<ApiResponse<GamificationDtos.LeaderboardResponseDto>> getLeaderboard(
            @AuthenticationPrincipal UserPrincipal currentUser,
            @RequestParam(defaultValue = "WEEKLY") String period,
            @RequestParam(required = false) String role,
            @RequestParam(defaultValue = "20") int limit) {
        String effectiveRoleFilter = (role != null && !role.isBlank())
                ? role
                : (extractRole(currentUser).contains("DRIVER") ? "DRIVER" : "CUSTOMER");
        return ResponseEntity.ok(ApiResponse.ok("Lấy bảng xếp hạng sống xanh thành công",
                leaderboardService.getLeaderboard(period, effectiveRoleFilter, limit, currentUser.getId())));
    }

    @Operation(summary = "Xem danh sách toàn bộ Huy hiệu Thành tựu & Tiến độ mở khóa")
    @GetMapping("/badges")
    public ResponseEntity<ApiResponse<List<GamificationDtos.BadgeItemDto>>> getBadges(
            @AuthenticationPrincipal UserPrincipal currentUser) {
        String role = extractRole(currentUser);
        return ResponseEntity.ok(ApiResponse.ok("Lấy danh sách huy hiệu thành công",
                gamificationService.getUserBadges(currentUser.getId(), role)));
    }

    @Operation(summary = "Đồng bộ lại chuỗi ngày xanh & kiểm tra mở khóa huy hiệu từ lịch sử chuyến đi")
    @PostMapping("/sync")
    public ResponseEntity<ApiResponse<GamificationDtos.GamificationProfileDto>> syncProfile(
            @AuthenticationPrincipal UserPrincipal currentUser) {
        String role = extractRole(currentUser);
        return ResponseEntity.ok(ApiResponse.ok("Đồng bộ thành tựu sống xanh thành công",
                gamificationService.syncAndGetProfile(currentUser.getId(), role)));
    }

    private String extractRole(UserPrincipal user) {
        return user.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .findFirst()
                .orElse("ROLE_CUSTOMER");
    }
}
