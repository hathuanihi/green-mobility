package com.greenmobility.modules.fraud.ml.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ml_fraud_models")
public class MlFraudModelRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "model_version", nullable = false, unique = true, length = 40)
    private String modelVersion;

    @Column(name = "algorithm", nullable = false, length = 40)
    private String algorithm = "ISOLATION_FOREST_JAVA";

    @Column(name = "num_trees", nullable = false)
    private Integer numTrees = 100;

    @Column(name = "subsample_size", nullable = false)
    private Integer subsampleSize = 256;

    @Column(name = "training_sample_count", nullable = false)
    private Integer trainingSampleCount;

    @Column(name = "contamination_threshold", nullable = false, precision = 5, scale = 4)
    private BigDecimal contaminationThreshold = new BigDecimal("0.6500");

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "feature_names", nullable = false, columnDefinition = "jsonb")
    private String featureNames;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metrics_json", nullable = false, columnDefinition = "jsonb")
    private String metricsJson;

    @Column(name = "is_active", nullable = false)
    private Boolean isActive = false;

    @Column(name = "trained_by")
    private UUID trainedBy;

    @Column(name = "trained_at", nullable = false)
    private Instant trainedAt = Instant.now();

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }

    public String getModelVersion() { return modelVersion; }
    public void setModelVersion(String modelVersion) { this.modelVersion = modelVersion; }

    public String getAlgorithm() { return algorithm; }
    public void setAlgorithm(String algorithm) { this.algorithm = algorithm; }

    public Integer getNumTrees() { return numTrees; }
    public void setNumTrees(Integer numTrees) { this.numTrees = numTrees; }

    public Integer getSubsampleSize() { return subsampleSize; }
    public void setSubsampleSize(Integer subsampleSize) { this.subsampleSize = subsampleSize; }

    public Integer getTrainingSampleCount() { return trainingSampleCount; }
    public void setTrainingSampleCount(Integer trainingSampleCount) { this.trainingSampleCount = trainingSampleCount; }

    public BigDecimal getContaminationThreshold() { return contaminationThreshold; }
    public void setContaminationThreshold(BigDecimal contaminationThreshold) { this.contaminationThreshold = contaminationThreshold; }

    public String getFeatureNames() { return featureNames; }
    public void setFeatureNames(String featureNames) { this.featureNames = featureNames; }

    public String getMetricsJson() { return metricsJson; }
    public void setMetricsJson(String metricsJson) { this.metricsJson = metricsJson; }

    public Boolean getIsActive() { return isActive; }
    public void setIsActive(Boolean isActive) { this.isActive = isActive; }

    public UUID getTrainedBy() { return trainedBy; }
    public void setTrainedBy(UUID trainedBy) { this.trainedBy = trainedBy; }

    public Instant getTrainedAt() { return trainedAt; }
    public void setTrainedAt(Instant trainedAt) { this.trainedAt = trainedAt; }
}
