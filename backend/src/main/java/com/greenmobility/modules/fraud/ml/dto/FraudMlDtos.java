package com.greenmobility.modules.fraud.ml.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class FraudMlDtos {

    private FraudMlDtos() {}

    public record MlModelHistoryItemDto(
            UUID id,
            String modelVersion,
            String algorithm,
            int numTrees,
            int subsampleSize,
            int trainingSampleCount,
            BigDecimal contaminationThreshold,
            Map<String, Object> metrics,
            boolean isActive,
            Instant trainedAt
    ) {}

    public record MlModelStatusDto(
            String activeModelVersion,
            String algorithm,
            int numTrees,
            int subsampleSize,
            int trainingSampleCount,
            double contaminationThreshold,
            List<String> featureNames,
            Map<String, Object> metrics,
            boolean sidecarConfigured,
            Instant trainedAt,
            List<MlModelHistoryItemDto> history
    ) {}

    public record MlEvaluationResultDto(
            UUID tripId,
            String modelVersion,
            String detectionSource,
            double anomalyScore,
            double riskScore,
            boolean flagged,
            List<String> triggeredAlerts,
            Map<String, Double> featureContributions
    ) {}
}
