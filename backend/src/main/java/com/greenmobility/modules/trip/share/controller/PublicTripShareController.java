package com.greenmobility.modules.trip.share.controller;

import com.greenmobility.common.response.ApiResponse;
import com.greenmobility.modules.trip.share.dto.TripShareDtos;
import com.greenmobility.modules.trip.share.service.TripShareService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "3c. Public Trip Share Tracking", description = "Xem vị trí hành trình trực tiếp đã che PII qua liên kết chia sẻ")
@RestController
@RequestMapping("/trips/share")
public class PublicTripShareController {

    private final TripShareService tripShareService;

    public PublicTripShareController(TripShareService tripShareService) {
        this.tripShareService = tripShareService;
    }

    @Operation(summary = "Xem trực tiếp vị trí chuyến đi đã mask PII qua share token")
    @GetMapping("/{shareToken}")
    public ResponseEntity<ApiResponse<TripShareDtos.PublicTripShareViewDto>> getSharedTrip(
            @PathVariable String shareToken) {
        return ResponseEntity.ok(ApiResponse.ok(tripShareService.getPublicShareView(shareToken)));
    }
}
