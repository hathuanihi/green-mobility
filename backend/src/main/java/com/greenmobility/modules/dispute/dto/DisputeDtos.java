package com.greenmobility.modules.dispute.dto;

import com.greenmobility.modules.dispute.entity.DisputeCategory;
import com.greenmobility.modules.dispute.entity.DisputeStatus;
import com.greenmobility.modules.fraud.api.FraudModuleApi;
import com.greenmobility.modules.trip.api.TripSnapshotDto;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class DisputeDtos {

    private DisputeDtos() {}

    public record CreateDisputeRequest(
            @NotNull UUID tripId,
            @NotNull DisputeCategory category,
            @NotBlank @Size(min = 10, max = 2000, message = "Mô tả khiếu nại phải từ 10 đến 2000 ký tự")
            String description,
            List<String> evidenceUrls
    ) {}

    public record ResolveDisputeRequest(
            @NotNull DisputeStatus resolutionStatus, // RESOLVED_REFUNDED, RESOLVED_COMPENSATED, RESOLVED_NO_ACTION, REJECTED
            @NotBlank @Size(min = 10, max = 2000, message = "Ghi chú xử lý phải có ít nhất 10 ký tự")
            String resolutionNote,
            Long refundAmountVnd,
            Integer compensationEcoPoints
    ) {}

    public record TripDisputeDto(
            UUID id,
            String disputeCode,
            UUID tripId,
            String tripCode,
            UUID reporterId,
            String reporterRole,
            DisputeCategory category,
            String description,
            List<String> evidenceUrls,
            DisputeStatus status,
            String priority,
            UUID assignedAdminId,
            String resolutionAction,
            String resolutionNote,
            BigDecimal refundAmountVnd,
            int compensationEcoPoints,
            UUID refundPaymentId,
            UUID compensationLedgerTxId,
            UUID resolvedBy,
            Instant resolvedAt,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public record AdminDisputeDetailDto(
            TripDisputeDto dispute,
            TripSnapshotDto trip,
            List<FraudModuleApi.FraudAlertSummaryDto> fraudAlerts
    ) {}

    public record DisputeSummaryStatsDto(
            long total,
            long openCount,
            long investigatingCount,
            long resolvedRefundedCount,
            long resolvedCompensatedCount,
            long rejectedCount
    ) {}
}
