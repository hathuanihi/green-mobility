package com.greenmobility.modules.trip.share.controller;

import com.greenmobility.common.response.ApiResponse;
import com.greenmobility.common.security.UserPrincipal;
import com.greenmobility.modules.trip.share.dto.TripShareDtos;
import com.greenmobility.modules.trip.share.service.TripShareService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@Tag(name = "3b. Live Trip Sharing", description = "Khách hàng tạo hoặc thu hồi liên kết chia sẻ hành trình cho người thân")
@RestController
@RequestMapping("/trips")
public class TripShareController {

    private final TripShareService tripShareService;

    public TripShareController(TripShareService tripShareService) {
        this.tripShareService = tripShareService;
    }

    @Operation(summary = "Tạo hoặc lấy liên kết chia sẻ hành trình (token 256-bit, tự hết hạn 60p sau khi kết thúc)")
    @PostMapping("/{tripId}/share")
    public ResponseEntity<ApiResponse<TripShareDtos.ShareLinkResponse>> createShareLink(
            @AuthenticationPrincipal UserPrincipal user,
            @PathVariable UUID tripId) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Đã tạo liên kết chia sẻ hành trình",
                tripShareService.createOrGetShareLink(tripId, user.getId())
        ));
    }

    @Operation(summary = "Thu hồi liên kết chia sẻ hành trình")
    @DeleteMapping("/{tripId}/share")
    public ResponseEntity<ApiResponse<Void>> revokeShareLink(
            @AuthenticationPrincipal UserPrincipal user,
            @PathVariable UUID tripId) {
        tripShareService.revokeShareLink(tripId, user.getId());
        return ResponseEntity.ok(ApiResponse.ok("Đã thu hồi liên kết chia sẻ", null));
    }
}
