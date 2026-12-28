package com.greenmobility.sprint8;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.greenmobility.modules.fraud.entity.FraudAlert;
import com.greenmobility.modules.fraud.ml.dto.FraudMlDtos;
import com.greenmobility.modules.fraud.ml.entity.MlFraudModelRecord;
import com.greenmobility.modules.fraud.ml.model.IsolationForestModel;
import com.greenmobility.modules.fraud.ml.model.TripFeatureVector;
import com.greenmobility.modules.fraud.ml.repository.MlFraudModelRepository;
import com.greenmobility.modules.fraud.ml.service.FraudMlService;
import com.greenmobility.modules.fraud.ml.service.PythonMlSidecarClient;
import com.greenmobility.modules.fraud.ml.service.TripFeatureExtractor;
import com.greenmobility.modules.fraud.repository.FraudAlertRepository;
import com.greenmobility.modules.trip.api.TripModuleApi;
import com.greenmobility.modules.trip.api.TripSnapshotDto;
import com.greenmobility.modules.trip.entity.PaymentStatus;
import com.greenmobility.modules.trip.entity.TripStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class Sprint8FraudMlTest {

    @Mock private MlFraudModelRepository modelRepository;
    @Mock private FraudAlertRepository fraudAlertRepository;
    @Mock private TripFeatureExtractor featureExtractor;
    @Mock private PythonMlSidecarClient sidecarClient;
    @Mock private TripModuleApi tripModuleApi;
    @Mock private SimpMessagingTemplate messagingTemplate;

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @Test
    @DisplayName("AC-07: Isolation Forest phát hiện outlier (>= 0.65) và điểm thấp trên mẫu bình thường (< 0.55)")
    void isolationForestScoresOutliersHigherAndExplainsFeatures() {
        IsolationForestModel model = new IsolationForestModel(TripFeatureVector.FEATURE_NAMES, 100, 256);
        model.fit(FraudMlService.generateSyntheticBaselineSamples(240, 12345L), 12345L);

        double[] normal = {24.0, 2.0, 0.4, 0.0, 1.0, 1.0, 1.0, 1.0};
        double[] outlier = {160.0, 25.0, 0.98, 1.0, 4.2, 0.2, 0.01, 10.0};

        double normalScore = model.score(normal);
        double outlierScore = model.score(outlier);

        assertThat(normalScore).isLessThan(0.55);
        assertThat(outlierScore).isGreaterThanOrEqualTo(0.65);

        Map<String, Double> contribs = model.explain(outlier);
        assertThat(contribs).hasSize(8);
        double totalPct = contribs.values().stream().mapToDouble(Double::doubleValue).sum();
        assertThat(totalPct).isBetween(99.5, 100.5);
    }

    @Test
    @DisplayName("AC-08 & AC-09: Phát hiện CARBON_FARMING (collusion) + bắn STOMP /topic/admin/fraud-alerts")
    void detectsCarbonFarmingAndBroadcastsStomp() {
        UUID tripId = UUID.randomUUID();
        TripSnapshotDto trip = new TripSnapshotDto(
                tripId, "GM-CF-001", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                BigDecimal.valueOf(20000), BigDecimal.ZERO, BigDecimal.valueOf(20000),
                "CASH", PaymentStatus.PAID, TripStatus.COMPLETED,
                "ELECTRIC_MOTORBIKE", 2500, 2400, Instant.now()
        );
        when(featureExtractor.extract(eq(trip), any(), any()))
                .thenReturn(new TripFeatureVector(28.0, 2.2, 0.35, 0.0, 1.04, 1.0, 0.9, 5.0));
        when(sidecarClient.isConfigured()).thenReturn(false);
        when(fraudAlertRepository.existsByTripIdAndAlertTypeAndDetectionSource(tripId, "CARBON_FARMING", "HYBRID"))
                .thenReturn(false);
        when(fraudAlertRepository.save(any(FraudAlert.class))).thenAnswer(inv -> {
            FraudAlert a = inv.getArgument(0);
            a.setId(UUID.randomUUID());
            return a;
        });

        FraudMlService service = new FraudMlService(
                modelRepository, fraudAlertRepository, featureExtractor,
                sidecarClient, tripModuleApi, objectMapper, messagingTemplate, null);

        FraudMlDtos.MlEvaluationResultDto res = service.evaluateCompletedTrip(trip, 320, 300);

        assertThat(res.flagged()).isTrue();
        assertThat(res.triggeredAlerts()).contains("CARBON_FARMING");
        ArgumentCaptor<FraudAlert> captor = ArgumentCaptor.forClass(FraudAlert.class);
        verify(fraudAlertRepository).save(captor.capture());
        assertThat(captor.getValue().getDetectionSource()).isEqualTo("HYBRID");
        assertThat(captor.getValue().getFeatureContributions()).isNotBlank();
        verify(messagingTemplate).convertAndSend(eq("/topic/admin/fraud-alerts"), any(Map.class));
    }

    @Test
    @DisplayName("AC-09: Phát hiện WALLET_ANOMALY khi burst giao dịch ví >= 5 lần/10 phút")
    void detectsWalletVelocityAnomaly() {
        when(fraudAlertRepository.save(any(FraudAlert.class))).thenAnswer(inv -> {
            FraudAlert a = inv.getArgument(0);
            a.setId(UUID.randomUUID());
            return a;
        });
        FraudMlService service = new FraudMlService(
                modelRepository, fraudAlertRepository, featureExtractor,
                sidecarClient, tripModuleApi, objectMapper, messagingTemplate, null);

        service.evaluateWalletVelocity(UUID.randomUUID(), "PCC_CONVERT", 3);
        verify(fraudAlertRepository, never()).save(any());

        service.evaluateWalletVelocity(UUID.randomUUID(), "PCC_CONVERT", 6);
        verify(fraudAlertRepository).save(argThat(a -> "WALLET_ANOMALY".equals(a.getAlertType())));
    }

    @Test
    @DisplayName("AC-10: Retrain mô hình tắt active cũ và lưu version mới vào ml_fraud_models")
    void retrainSwitchesActiveModelAtomically() {
        MlFraudModelRecord oldModel = new MlFraudModelRecord();
        oldModel.setId(UUID.randomUUID());
        oldModel.setModelVersion("iforest-old");
        oldModel.setIsActive(true);
        oldModel.setNumTrees(100);
        oldModel.setSubsampleSize(256);
        oldModel.setTrainingSampleCount(200);
        oldModel.setContaminationThreshold(new BigDecimal("0.6500"));
        oldModel.setMetricsJson("{}");

        when(modelRepository.findByIsActiveTrue()).thenReturn(Optional.of(oldModel));
        when(modelRepository.save(any(MlFraudModelRecord.class))).thenAnswer(i -> i.getArgument(0));
        when(modelRepository.findTop10ByOrderByTrainedAtDesc()).thenReturn(List.of(oldModel));

        FraudMlService service = new FraudMlService(
                modelRepository, fraudAlertRepository, featureExtractor,
                sidecarClient, tripModuleApi, objectMapper, messagingTemplate, null);

        FraudMlDtos.MlModelStatusDto status = service.retrainModel(UUID.randomUUID());

        assertThat(oldModel.getIsActive()).isFalse();
        assertThat(status.activeModelVersion()).startsWith("iforest-");
        verify(modelRepository, times(2)).save(any(MlFraudModelRecord.class));
    }
}
