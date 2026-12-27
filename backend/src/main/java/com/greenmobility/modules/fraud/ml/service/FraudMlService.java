package com.greenmobility.modules.fraud.ml.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.greenmobility.common.exception.ResourceNotFoundException;
import com.greenmobility.modules.fraud.entity.FraudAlert;
import com.greenmobility.modules.fraud.ml.dto.FraudMlDtos;
import com.greenmobility.modules.fraud.ml.entity.MlFraudModelRecord;
import com.greenmobility.modules.fraud.ml.model.IsolationForestModel;
import com.greenmobility.modules.fraud.ml.model.TripFeatureVector;
import com.greenmobility.modules.fraud.ml.repository.MlFraudModelRepository;
import com.greenmobility.modules.fraud.repository.FraudAlertRepository;
import com.greenmobility.modules.trip.api.TripModuleApi;
import com.greenmobility.modules.trip.api.TripSnapshotDto;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

@Service
public class FraudMlService {

    private static final Logger log = LoggerFactory.getLogger(FraudMlService.class);
    private static final double DEFAULT_THRESHOLD = 0.65;
    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final MlFraudModelRepository modelRepository;
    private final FraudAlertRepository fraudAlertRepository;
    private final TripFeatureExtractor featureExtractor;
    private final PythonMlSidecarClient sidecarClient;
    private final TripModuleApi tripModuleApi;
    private final ObjectMapper objectMapper;
    private final SimpMessagingTemplate messagingTemplate;
    private final Timer scoringTimer;
    private final Counter alertsCounter;

    private final AtomicReference<IsolationForestModel> activeModelRef = new AtomicReference<>();
    private final AtomicReference<String> activeVersionRef = new AtomicReference<>("uninitialized");

    @Autowired
    public FraudMlService(MlFraudModelRepository modelRepository,
                          FraudAlertRepository fraudAlertRepository,
                          TripFeatureExtractor featureExtractor,
                          PythonMlSidecarClient sidecarClient,
                          TripModuleApi tripModuleApi,
                          ObjectMapper objectMapper,
                          @Autowired(required = false) SimpMessagingTemplate messagingTemplate,
                          @Autowired(required = false) MeterRegistry meterRegistry) {
        this.modelRepository = modelRepository;
        this.fraudAlertRepository = fraudAlertRepository;
        this.featureExtractor = featureExtractor;
        this.sidecarClient = sidecarClient;
        this.tripModuleApi = tripModuleApi;
        this.objectMapper = objectMapper;
        this.messagingTemplate = messagingTemplate;
        if (meterRegistry != null) {
            this.scoringTimer = Timer.builder("gm.fraud.iforest.duration")
                    .description("Isolation Forest scoring latency")
                    .register(meterRegistry);
            this.alertsCounter = Counter.builder("gm.fraud.alerts.total")
                    .description("Total ML/hybrid fraud alerts created")
                    .register(meterRegistry);
        } else {
            this.scoringTimer = null;
            this.alertsCounter = null;
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void bootstrapIfNeeded() {
        try {
            if (activeModelRef.get() == null) {
                retrainModel(null);
            }
        } catch (Exception e) {
            log.warn("ML Fraud bootstrap deferred (DB may not be ready in test context): {}", e.getMessage());
            // Keep an in-memory default model ready
            IsolationForestModel model = new IsolationForestModel(TripFeatureVector.FEATURE_NAMES);
            model.fit(generateSyntheticBaselineSamples(200, 42L), 42L);
            activeModelRef.set(model);
            activeVersionRef.set("iforest-bootstrap-mem");
        }
    }

    @Transactional
    public FraudMlDtos.MlModelStatusDto retrainModel(UUID adminId) {
        long startNs = System.nanoTime();
        List<double[]> trainingData = generateSyntheticBaselineSamples(240, System.currentTimeMillis());

        IsolationForestModel newModel = new IsolationForestModel(
                TripFeatureVector.FEATURE_NAMES,
                IsolationForestModel.DEFAULT_NUM_TREES,
                IsolationForestModel.DEFAULT_SUBSAMPLE_SIZE
        );
        newModel.fit(trainingData, System.currentTimeMillis());

        // Quick validation metrics on normal vs synthetic outlier samples
        List<Double> normalScores = trainingData.stream().limit(50).map(newModel::score).sorted().toList();
        double p50 = normalScores.get(normalScores.size() / 2);
        double p95 = normalScores.get((int) Math.floor(normalScores.size() * 0.95));
        double outlierSampleScore = newModel.score(new double[]{165.0, 22.0, 0.95, 1.0, 3.8, 0.25, 0.02, 8.0});
        long durationMs = (System.nanoTime() - startNs) / 1_000_000L;

        String version = "iforest-" + LocalDate.now(VN_ZONE).format(DateTimeFormatter.BASIC_ISO_DATE)
                + "-" + String.format("%04d", Math.abs((int) (System.currentTimeMillis() % 10000)));

        // Deactivate old active record
        modelRepository.findByIsActiveTrue().ifPresent(prev -> {
            prev.setIsActive(false);
            modelRepository.save(prev);
        });

        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("p50NormalScore", round4(p50));
        metrics.put("p95NormalScore", round4(p95));
        metrics.put("syntheticOutlierScore", round4(outlierSampleScore));
        metrics.put("trainingDurationMs", durationMs);

        MlFraudModelRecord record = new MlFraudModelRecord();
        record.setModelVersion(version);
        record.setAlgorithm("ISOLATION_FOREST_JAVA");
        record.setNumTrees(newModel.getNumTrees());
        record.setSubsampleSize(newModel.getSubsampleSize());
        record.setTrainingSampleCount(trainingData.size());
        record.setContaminationThreshold(BigDecimal.valueOf(DEFAULT_THRESHOLD).setScale(4, RoundingMode.HALF_UP));
        record.setFeatureNames(toJson(TripFeatureVector.FEATURE_NAMES));
        record.setMetricsJson(toJson(metrics));
        record.setIsActive(true);
        record.setTrainedBy(adminId);
        record.setTrainedAt(Instant.now());
        modelRepository.save(record);

        activeModelRef.set(newModel);
        activeVersionRef.set(version);
        log.info("Trained & activated Isolation Forest model {} (samples={}, duration={}ms, outlierScore={})",
                version, trainingData.size(), durationMs, round4(outlierSampleScore));
        return getStatus();
    }

    @Transactional(readOnly = true)
    public FraudMlDtos.MlModelStatusDto getStatus() {
        List<MlFraudModelRecord> historyRecords = modelRepository.findTop10ByOrderByTrainedAtDesc();
        MlFraudModelRecord active = modelRepository.findByIsActiveTrue()
                .orElse(historyRecords.isEmpty() ? null : historyRecords.get(0));

        List<FraudMlDtos.MlModelHistoryItemDto> history = historyRecords.stream()
                .map(r -> new FraudMlDtos.MlModelHistoryItemDto(
                        r.getId(), r.getModelVersion(), r.getAlgorithm(),
                        r.getNumTrees(), r.getSubsampleSize(), r.getTrainingSampleCount(),
                        r.getContaminationThreshold(), parseMap(r.getMetricsJson()),
                        Boolean.TRUE.equals(r.getIsActive()), r.getTrainedAt()
                ))
                .toList();

        if (active == null) {
            return new FraudMlDtos.MlModelStatusDto(
                    activeVersionRef.get(), "ISOLATION_FOREST_JAVA",
                    IsolationForestModel.DEFAULT_NUM_TREES, IsolationForestModel.DEFAULT_SUBSAMPLE_SIZE,
                    0, DEFAULT_THRESHOLD, TripFeatureVector.FEATURE_NAMES, Map.of(),
                    sidecarClient.isConfigured(), null, history
            );
        }
        return new FraudMlDtos.MlModelStatusDto(
                active.getModelVersion(), active.getAlgorithm(),
                active.getNumTrees(), active.getSubsampleSize(), active.getTrainingSampleCount(),
                active.getContaminationThreshold().doubleValue(),
                TripFeatureVector.FEATURE_NAMES,
                parseMap(active.getMetricsJson()),
                sidecarClient.isConfigured(),
                active.getTrainedAt(),
                history
        );
    }

    @Transactional
    public FraudMlDtos.MlEvaluationResultDto evaluateTripById(UUID tripId) {
        TripSnapshotDto trip = tripModuleApi.getTrip(tripId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chuyến đi: " + tripId));
        return evaluateCompletedTrip(trip, null, null);
    }

    @Transactional
    public FraudMlDtos.MlEvaluationResultDto evaluateCompletedTrip(TripSnapshotDto trip,
                                                                   Integer actualDurationS,
                                                                   Integer estimatedDurationS) {
        long startNs = System.nanoTime();
        IsolationForestModel model = ensureModelLoaded();
        TripFeatureVector vector = featureExtractor.extract(trip, actualDurationS, estimatedDurationS);
        double[] raw = vector.toArray();

        double anomalyScore;
        String modelVersion = activeVersionRef.get();
        Map<String, Double> contributions;

        var sidecarOpt = sidecarClient.isConfigured() ? sidecarClient.predict(raw) : Optional.<PythonMlSidecarClient.SidecarPrediction>empty();
        if (sidecarOpt.isPresent()) {
            anomalyScore = sidecarOpt.get().anomalyScore();
            modelVersion = sidecarOpt.get().modelVersion();
            contributions = sidecarOpt.get().featureContributions().isEmpty()
                    ? model.explain(raw)
                    : sidecarOpt.get().featureContributions();
        } else {
            anomalyScore = model.score(raw);
            contributions = model.explain(raw);
        }

        if (scoringTimer != null) {
            scoringTimer.record(System.nanoTime() - startNs, java.util.concurrent.TimeUnit.NANOSECONDS);
        }

        double actualDistKm = (trip.actualDistanceM() != null ? trip.actualDistanceM()
                : (trip.estimatedDistanceM() != null ? trip.estimatedDistanceM() : 0)) / 1000.0;
        boolean isCarbonFarming = vector.pairRepeatFrequency24h() >= 3.0 && actualDistKm < 5.0;
        boolean isMlAnomaly = anomalyScore >= DEFAULT_THRESHOLD;

        double riskScore = Math.min(99.5, Math.round(anomalyScore * 100.0 * 10.0) / 10.0);
        List<String> triggered = new ArrayList<>();
        String detectionSource = "ISOLATION_FOREST";

        if (isCarbonFarming) {
            detectionSource = isMlAnomaly ? "HYBRID" : "HYBRID";
            double cfRisk = Math.max(85.0, riskScore);
            saveMlAlertIfAbsent(trip, "CARBON_FARMING", cfRisk, anomalyScore, detectionSource,
                    modelVersion, contributions,
                    String.format(Locale.US,
                            "Nghi vấn thông đồng cày tín chỉ Carbon: cặp khách hàng–tài xế lặp lại %.0f chuyến ngắn (< 5 km) trong 24 giờ.",
                            vector.pairRepeatFrequency24h()));
            triggered.add("CARBON_FARMING");
            riskScore = cfRisk;
        }

        if (isMlAnomaly && !isCarbonFarming) {
            saveMlAlertIfAbsent(trip, "ML_ANOMALY_DETECTED", riskScore, anomalyScore, "ISOLATION_FOREST",
                    modelVersion, contributions,
                    String.format(Locale.US,
                            "Mô hình Isolation Forest (%s) phát hiện hành trình bất thường với anomalyScore=%.4f (ngưỡng %.2f).",
                            modelVersion, anomalyScore, DEFAULT_THRESHOLD));
            triggered.add("ML_ANOMALY_DETECTED");
        }

        return new FraudMlDtos.MlEvaluationResultDto(
                trip.id(), modelVersion, detectionSource,
                round4(anomalyScore), riskScore, !triggered.isEmpty(), triggered, contributions
        );
    }

    @Transactional
    public void evaluateWalletVelocity(UUID userId, String actionType, int countIn10Min) {
        if (countIn10Min < 5 || userId == null) {
            return;
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("reason", String.format(
                "Phát hiện giao dịch ví/tín chỉ bất thường: %d lần %s trong vòng 10 phút.", countIn10Min, actionType));
        details.put("action_type", actionType);
        details.put("count_10m", countIn10Min);

        FraudAlert alert = new FraudAlert(
                null, null, userId, "WALLET_ANOMALY", new BigDecimal("82.00"), toJson(details));
        alert.setDetectionSource("HYBRID");
        alert.setModelVersion(activeVersionRef.get());
        FraudAlert saved = fraudAlertRepository.save(alert);
        if (alertsCounter != null) alertsCounter.increment();
        broadcastAlert(saved);
    }

    private void saveMlAlertIfAbsent(TripSnapshotDto trip, String alertType, double riskScore,
                                     double anomalyScore, String source, String modelVersion,
                                     Map<String, Double> contributions, String reason) {
        if (trip.id() != null && fraudAlertRepository.existsByTripIdAndAlertTypeAndDetectionSource(trip.id(), alertType, source)) {
            return;
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("reason", reason);
        details.put("model_version", modelVersion);
        details.put("ml_anomaly_score", round4(anomalyScore));

        FraudAlert alert = new FraudAlert(
                trip.id(),
                trip.driverId(),
                trip.customerId(),
                alertType,
                BigDecimal.valueOf(riskScore).setScale(2, RoundingMode.HALF_UP),
                toJson(details)
        );
        alert.setDetectionSource(source);
        alert.setMlAnomalyScore(BigDecimal.valueOf(anomalyScore).setScale(4, RoundingMode.HALF_UP));
        alert.setFeatureContributions(toJson(contributions));
        alert.setModelVersion(modelVersion);

        FraudAlert saved = fraudAlertRepository.save(alert);
        if (alertsCounter != null) alertsCounter.increment();
        log.warn("ML FRAUD ALERT CREATED: type={}, source={}, tripId={}, anomalyScore={}, risk={}",
                alertType, source, trip.id(), round4(anomalyScore), riskScore);
        broadcastAlert(saved);
    }

    private void broadcastAlert(FraudAlert alert) {
        if (messagingTemplate == null) return;
        try {
            messagingTemplate.convertAndSend("/topic/admin/fraud-alerts", Map.of(
                    "id", alert.getId().toString(),
                    "alertType", alert.getAlertType(),
                    "detectionSource", alert.getDetectionSource(),
                    "riskScore", alert.getRiskScore(),
                    "mlAnomalyScore", alert.getMlAnomalyScore() != null ? alert.getMlAnomalyScore() : BigDecimal.ZERO,
                    "tripId", alert.getTripId() != null ? alert.getTripId().toString() : "",
                    "timestamp", Instant.now().toString()
            ));
        } catch (Exception e) {
            log.debug("Failed to broadcast fraud alert STOMP event: {}", e.getMessage());
        }
    }

    private IsolationForestModel ensureModelLoaded() {
        IsolationForestModel m = activeModelRef.get();
        if (m == null) {
            synchronized (this) {
                m = activeModelRef.get();
                if (m == null) {
                    m = new IsolationForestModel(TripFeatureVector.FEATURE_NAMES);
                    m.fit(generateSyntheticBaselineSamples(240, 42L), 42L);
                    activeModelRef.set(m);
                    activeVersionRef.set("iforest-default-v1");
                }
            }
        }
        return m;
    }

    public static List<double[]> generateSyntheticBaselineSamples(int count, long seed) {
        Random rng = new Random(seed);
        List<double[]> data = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            double avgSpeed = 20.0 + rng.nextGaussian() * 8.0;          // 12–36 km/h urban HCMC
            double maxAccel = 1.8 + Math.abs(rng.nextGaussian() * 0.9); // 1.8–3.5 m/s^2
            double bearingVar = 0.25 + rng.nextDouble() * 0.35;         // normal turns
            double mockFlag = 0.0;
            double distRatio = 1.0 + rng.nextGaussian() * 0.12;         // ~0.8–1.2x OSRM
            double durRatio = 1.0 + rng.nextGaussian() * 0.15;          // ~0.8–1.3x OSRM
            double batRatio = 1.0 + rng.nextGaussian() * 0.2;           // ~0.6–1.4x expected drain
            double pairRepeat = 1.0 + (rng.nextDouble() < 0.08 ? 1.0 : 0.0);
            data.add(new double[]{
                    Math.max(5.0, avgSpeed),
                    Math.max(0.2, maxAccel),
                    bearingVar,
                    mockFlag,
                    Math.max(0.5, distRatio),
                    Math.max(0.5, durRatio),
                    Math.max(0.3, batRatio),
                    pairRepeat
            });
        }
        return data;
    }

    private double round4(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return "{}";
        }
    }

    private Map<String, Object> parseMap(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return Map.of();
        }
    }
}
