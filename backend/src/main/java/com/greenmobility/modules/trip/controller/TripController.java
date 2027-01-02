package com.greenmobility.modules.trip.controller;

import com.greenmobility.common.response.ApiResponse;
import com.greenmobility.common.security.UserPrincipal;
import com.greenmobility.modules.trip.dto.*;
import com.greenmobility.modules.trip.service.TripService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@Tag(name = "3. Trip Operations", description = "Các API Đặt xe, Dự toán cước phí & CO2, và Quản lý vòng đời chuyến đi")
@RestController
@RequestMapping("/trips")
public class TripController {

    private final TripService tripService;

    public TripController(TripService tripService) {
        this.tripService = tripService;
    }

    @Operation(summary = "Dự toán cước phí & lượng CO2 giảm", description = "Tính toán khoảng cách, thời gian, cước phí và lượng phát thải giảm trước khi đặt xe")
    @PostMapping("/estimate")
    public ResponseEntity<ApiResponse<TripEstimateResponse>> estimateTrip(
            @AuthenticationPrincipal UserPrincipal currentUser,
            @Valid @RequestBody TripEstimateRequest request) {
        UUID customerId = currentUser != null ? currentUser.getId() : null;
        TripEstimateResponse response = tripService.estimateTrip(request, customerId);
        return ResponseEntity.ok(ApiResponse.ok("Dự toán lộ trình thành công", response));
    }

    @Operation(summary = "Tạo yêu cầu đặt xe điện", description = "Khách hàng xác nhận lộ trình và tạo chuyến xe mới, kích hoạt Matching Engine tìm tài xế")
    @PostMapping("/request")
    public ResponseEntity<ApiResponse<TripResponseDto>> requestTrip(
            @AuthenticationPrincipal UserPrincipal currentUser,
            @Valid @RequestBody TripRequestDto request) {
        TripResponseDto response = tripService.createTripRequest(currentUser.getId(), request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Yêu cầu đặt xe đã được tạo, hệ thống đang kết nối tài xế gần nhất", response));
    }

    @Operation(summary = "Xem chuyến xe đang diễn ra của khách hàng", description = "Lấy thông tin chuyến đi hiện tại chưa kết thúc để khách hàng quay lại màn hình theo dõi sau khi thoát")
    @GetMapping("/current")
    public ResponseEntity<ApiResponse<TripResponseDto>> getCurrentCustomerTrip(
            @AuthenticationPrincipal UserPrincipal currentUser) {
        TripResponseDto currentTrip = tripService.getCurrentActiveTripForCustomer(currentUser.getId()).orElse(null);
        return ResponseEntity.ok(ApiResponse.ok(currentTrip));
    }

    @Operation(summary = "Lịch sử chuyến đi của khách hàng", description = "Lấy danh sách các chuyến đi của khách hàng sắp xếp mới nhất đến cũ nhất")
    @GetMapping("/history")
    public ResponseEntity<ApiResponse<java.util.List<TripResponseDto>>> getCustomerTripHistory(
            @AuthenticationPrincipal UserPrincipal currentUser,
            @RequestParam(defaultValue = "50") int limit) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Lấy lịch sử chuyến đi thành công",
                tripService.getCustomerTripHistory(currentUser.getId(), limit)));
    }

    @Operation(summary = "Xem chi tiết chuyến xe", description = "Tra cứu thông tin trạng thái, lộ trình, cước phí và tài xế theo ID chuyến đi")
    @GetMapping("/{tripId}")
    public ResponseEntity<ApiResponse<TripResponseDto>> getTripDetails(
            @AuthenticationPrincipal UserPrincipal currentUser,
            @PathVariable UUID tripId) {
        TripResponseDto response = tripService.getTripDetails(tripId, currentUser);
        return ResponseEntity.ok(ApiResponse.ok(response));
    }

    @Operation(summary = "Hủy chuyến xe", description = "Khách hàng hoặc tài xế hủy chuyến xe kèm lý do")
    @PostMapping("/{tripId}/cancel")
    public ResponseEntity<ApiResponse<TripResponseDto>> cancelTrip(
            @AuthenticationPrincipal UserPrincipal currentUser,
            @PathVariable UUID tripId,
            @RequestBody(required = false) TripCancelRequest request) {
        String reason = request != null ? request.getCancelReason() : "Người dùng hủy chuyến";
        TripResponseDto response = tripService.cancelTrip(tripId, currentUser.getId(), reason, currentUser);
        return ResponseEntity.ok(ApiResponse.ok("Đã hủy cuốc xe thành công", response));
    }

    // ==========================================
    // SPRINT 3 PHASE 1: TRACKING & ROUTE QUERIES
    // ==========================================

    @Operation(summary = "Xem trạng thái tracking thời gian thực của chuyến đi", description = "Khách hàng tra cứu trạng thái tracking (tọa độ tài xế, ETA, phase) từ Redis cache khi reconnect hoặc WebSocket bị gián đoạn")
    @GetMapping("/{tripId}/tracking")
    public ResponseEntity<ApiResponse<TripTrackingDto>> getTripTracking(
            @AuthenticationPrincipal UserPrincipal currentUser,
            @PathVariable UUID tripId) {
        TripTrackingDto response = tripService.getTripTrackingState(tripId, currentUser);
        return ResponseEntity.ok(ApiResponse.ok("Lấy trạng thái tracking chuyến xe thành công", response));
    }

    @Operation(summary = "Lấy lộ trình định tuyến hiện tại của chuyến đi", description = "Trả về polyline và các bước dẫn đường (turn-by-turn) của giai đoạn hiện tại (đến điểm đón hoặc đến điểm trả)")
    @GetMapping("/{tripId}/route")
    public ResponseEntity<ApiResponse<TripRouteResponseDto>> getTripRoute(
            @AuthenticationPrincipal UserPrincipal currentUser,
            @PathVariable UUID tripId) {
        TripRouteResponseDto response = tripService.getTripRoute(tripId, currentUser);
        return ResponseEntity.ok(ApiResponse.ok("Lấy lộ trình chuyến xe thành công", response));
    }

    // ==========================================
    // DEMO SIMULATION CONTROLS (1 MIN = 1 SEC)
    // ==========================================

    @Operation(summary = "Xem trạng thái mô phỏng di chuyển (1 phút = 1 giây)", description = "Lấy trạng thái PAUSED / RUNNING / ARRIVED_DESTINATION cùng tọa độ tài xế và hành khách hiện tại")
    @GetMapping("/{tripId}/simulation")
    public ResponseEntity<ApiResponse<TripSimulationStatusDto>> getTripSimulation(
            @AuthenticationPrincipal UserPrincipal currentUser,
            @PathVariable UUID tripId) {
        TripSimulationStatusDto response = tripService.getTripSimulationStatus(tripId, currentUser);
        return ResponseEntity.ok(ApiResponse.ok(response));
    }

    @Operation(summary = "Chạy / Tạm dừng mô phỏng di chuyển (1 phút = 1 giây)", description = "Đảo trạng thái giữa RUNNING và PAUSED cho chặng đến điểm đón hoặc chặng chở khách đến điểm trả")
    @PostMapping("/{tripId}/simulation/toggle")
    public ResponseEntity<ApiResponse<TripSimulationStatusDto>> toggleTripSimulation(
            @AuthenticationPrincipal UserPrincipal currentUser,
            @PathVariable UUID tripId) {
        TripSimulationStatusDto response = tripService.toggleTripSimulation(tripId, currentUser);
        String msg = "RUNNING".equals(response.getStatus())
                ? "Đang chạy mô phỏng di chuyển (1 phút thực = 1 giây)"
                : ("ARRIVED_DESTINATION".equals(response.getStatus())
                    ? "Xe đã tới điểm đích"
                    : "Đã tạm dừng mô phỏng di chuyển");
        return ResponseEntity.ok(ApiResponse.ok(msg, response));
    }

    @Operation(summary = "Bắt đầu / Tiếp tục mô phỏng di chuyển", description = "Tiếp tục di chuyển xe theo tỷ lệ 1 phút = 1 giây từ vị trí đang dừng")
    @PostMapping("/{tripId}/simulation/start")
    public ResponseEntity<ApiResponse<TripSimulationStatusDto>> startTripSimulation(
            @AuthenticationPrincipal UserPrincipal currentUser,
            @PathVariable UUID tripId) {
        TripSimulationStatusDto response = tripService.startTripSimulation(tripId, currentUser);
        return ResponseEntity.ok(ApiResponse.ok("Đã bắt đầu mô phỏng di chuyển", response));
    }

    @Operation(summary = "Tạm dừng mô phỏng di chuyển", description = "Dừng xe tại tọa độ hiện tại để quan sát Live Tracking")
    @PostMapping("/{tripId}/simulation/pause")
    public ResponseEntity<ApiResponse<TripSimulationStatusDto>> pauseTripSimulation(
            @AuthenticationPrincipal UserPrincipal currentUser,
            @PathVariable UUID tripId) {
        TripSimulationStatusDto response = tripService.pauseTripSimulation(tripId, currentUser);
        return ResponseEntity.ok(ApiResponse.ok("Đã tạm dừng mô phỏng di chuyển", response));
    }

    @Operation(summary = "Cập nhật tọa độ hiện tại của khách hàng (đồng bộ Simulator & iPhone thật)", description = "Đặt tọa độ hiện tại của khách hàng trên Backend để iPhone Simulator và iPhone thật dùng chung một vị trí")
    @PostMapping("/customer/location")
    public ResponseEntity<ApiResponse<java.util.Map<String, String>>> updateCustomerLocation(
            @AuthenticationPrincipal UserPrincipal currentUser,
            @RequestBody java.util.Map<String, Double> body) {
        Double lat = body != null ? body.get("lat") : null;
        Double lng = body != null ? body.get("lng") : null;
        if (lat == null || lng == null) {
            throw new com.greenmobility.common.exception.BadRequestException("Vui lòng cung cấp đầy đủ lat và lng");
        }
        java.util.Map<String, String> saved = tripService.updateCustomerLocation(currentUser.getId(), lat, lng);
        return ResponseEntity.ok(ApiResponse.ok("Đã đồng bộ tọa độ khách hàng trên toàn hệ thống", saved));
    }

    @Operation(summary = "Lấy tọa độ hiện tại đã đồng bộ của khách hàng", description = "Trả về tọa độ khách hàng đã lưu trên Backend (dùng chung cho iPhone Simulator và iPhone thật)")
    @GetMapping("/customer/location")
    public ResponseEntity<ApiResponse<java.util.Map<String, String>>> getCustomerLocation(
            @AuthenticationPrincipal UserPrincipal currentUser) {
        java.util.Map<String, String> loc = tripService.getCustomerLocation(currentUser.getId());
        return ResponseEntity.ok(ApiResponse.ok(loc.isEmpty() ? null : loc));
    }
}
