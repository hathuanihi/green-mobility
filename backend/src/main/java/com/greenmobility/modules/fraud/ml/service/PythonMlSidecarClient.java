package com.greenmobility.modules.fraud.ml.service;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.Map;
import java.util.Optional;

/**
 * Optional Python FastAPI / scikit-learn Isolation Forest sidecar client.
 * Protected by Resilience4j CircuitBreaker; returns Optional.empty() when unconfigured or degraded
 * so FraudMlService seamlessly falls back to the built-in Pure-Java IsolationForestModel.
 */
@Service
public class PythonMlSidecarClient {

    private static final Logger log = LoggerFactory.getLogger(PythonMlSidecarClient.class);

    private final String sidecarUrl;
    private final RestClient restClient;

    public record SidecarPrediction(double anomalyScore, String modelVersion, Map<String, Double> featureContributions) {}

    public PythonMlSidecarClient(@Value("${green-mobility.ai.fraud-ml-url:}") String sidecarUrl) {
        this.sidecarUrl = sidecarUrl != null ? sidecarUrl.trim() : "";
        this.restClient = RestClient.builder().build();
    }

    public boolean isConfigured() {
        return !sidecarUrl.isEmpty();
    }

    @CircuitBreaker(name = "fraudMlSidecar", fallbackMethod = "predictFallback")
    @SuppressWarnings("unchecked")
    public Optional<SidecarPrediction> predict(double[] features) {
        if (!isConfigured()) {
            return Optional.empty();
        }
        Map<String, Object> response = restClient.post()
                .uri(sidecarUrl + "/predict")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("features", features))
                .retrieve()
                .body(Map.class);
        if (response == null || !response.containsKey("anomaly_score")) {
            return Optional.empty();
        }
        double score = ((Number) response.get("anomaly_score")).doubleValue();
        String version = String.valueOf(response.getOrDefault("model_version", "python-iforest"));
        Map<String, Double> contribs = response.get("feature_contributions") instanceof Map<?, ?> m
                ? convertContributions(m)
                : Map.of();
        return Optional.of(new SidecarPrediction(score, version, contribs));
    }

    private Optional<SidecarPrediction> predictFallback(double[] features, Throwable t) {
        log.debug("Python ML sidecar unavailable ({}), falling back to Pure-Java IsolationForestModel", t.getMessage());
        return Optional.empty();
    }

    private Map<String, Double> convertContributions(Map<?, ?> raw) {
        java.util.LinkedHashMap<String, Double> result = new java.util.LinkedHashMap<>();
        raw.forEach((k, v) -> {
            if (v instanceof Number n) {
                result.put(String.valueOf(k), n.doubleValue());
            }
        });
        return result;
    }
}
