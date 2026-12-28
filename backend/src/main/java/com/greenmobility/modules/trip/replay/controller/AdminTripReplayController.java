package com.greenmobility.modules.trip.replay.controller;

import com.greenmobility.common.response.ApiResponse;
import com.greenmobility.modules.trip.replay.dto.TripReplayDto;
import com.greenmobility.modules.trip.replay.service.TripReplayService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@Tag(name = "1b. Admin Trip Replay", description = "Tua lại hành trình GPS (Kalman vs Raw) kèm cảnh báo gian lận")
@RestController
@RequestMapping("/admin/trips")
@PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_OPERATOR', 'ROLE_FINANCE')")
public class AdminTripReplayController {

    private final TripReplayService tripReplayService;

    public AdminTripReplayController(TripReplayService tripReplayService) {
        this.tripReplayService = tripReplayService;
    }

    @Operation(summary = "Lấy dữ liệu tua lại hành trình GPS từ MongoDB & cảnh báo gian lận")
    @GetMapping("/{tripId}/replay")
    public ResponseEntity<ApiResponse<TripReplayDto.TripReplayResponse>> getReplay(@PathVariable UUID tripId) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Lấy dữ liệu tua lại hành trình thành công",
                tripReplayService.getTripReplay(tripId)
        ));
    }
}
