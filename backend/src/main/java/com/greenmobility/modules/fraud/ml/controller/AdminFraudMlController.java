package com.greenmobility.modules.fraud.ml.controller;

import com.greenmobility.common.response.ApiResponse;
import com.greenmobility.common.security.UserPrincipal;
import com.greenmobility.modules.fraud.ml.dto.FraudMlDtos;
import com.greenmobility.modules.fraud.ml.service.FraudMlService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@Tag(name = "4b. Admin ML Fraud Detection (Isolation Forest)", description = "Giám sát mô hình Isolation Forest, huấn luyện lại và chấm điểm XAI theo chuyến đi")
@RestController
@RequestMapping("/admin/fraud/ml")
@PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_FINANCE', 'ROLE_OPERATOR')")
public class AdminFraudMlController {

    private final FraudMlService fraudMlService;

    public AdminFraudMlController(FraudMlService fraudMlService) {
        this.fraudMlService = fraudMlService;
    }

    @Operation(summary = "Trạng thái mô hình Isolation Forest đang hoạt động và lịch sử huấn luyện")
    @GetMapping("/status")
    public ResponseEntity<ApiResponse<FraudMlDtos.MlModelStatusDto>> getStatus() {
        return ResponseEntity.ok(ApiResponse.ok("Lấy trạng thái mô hình ML thành công", fraudMlService.getStatus()));
    }

    @Operation(summary = "Kích hoạt huấn luyện lại mô hình Isolation Forest thủ công")
    @PostMapping("/retrain")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_FINANCE')")
    public ResponseEntity<ApiResponse<FraudMlDtos.MlModelStatusDto>> retrain(
            @AuthenticationPrincipal UserPrincipal admin) {
        FraudMlDtos.MlModelStatusDto status = fraudMlService.retrainModel(admin != null ? admin.getId() : null);
        return ResponseEntity.ok(ApiResponse.ok("Huấn luyện lại mô hình Isolation Forest thành công", status));
    }

    @Operation(summary = "Chấm điểm bất thường ML tức thì cho 1 chuyến đi")
    @PostMapping("/evaluate-trip/{tripId}")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_FINANCE')")
    public ResponseEntity<ApiResponse<FraudMlDtos.MlEvaluationResultDto>> evaluateTrip(@PathVariable UUID tripId) {
        return ResponseEntity.ok(ApiResponse.ok("Chấm điểm ML chuyến đi thành công",
                fraudMlService.evaluateTripById(tripId)));
    }
}
