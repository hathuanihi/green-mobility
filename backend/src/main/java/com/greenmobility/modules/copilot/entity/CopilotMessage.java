package com.greenmobility.modules.copilot.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "copilot_messages")
public class CopilotMessage {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "session_id", nullable = false)
    private UUID sessionId;

    @Column(name = "role", nullable = false, length = 16)
    private String role; // USER, ASSISTANT

    @Column(name = "content", nullable = false, columnDefinition = "text")
    private String content;

    @Column(name = "model_used", length = 60)
    private String modelUsed;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "tool_calls_json", columnDefinition = "jsonb")
    private String toolCallsJson;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "chart_payload_json", columnDefinition = "jsonb")
    private String chartPayloadJson;

    @Column(name = "grounded_live_data", nullable = false)
    private Boolean groundedLiveData = true;

    @Column(name = "latency_ms")
    private Integer latencyMs;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }

    public UUID getSessionId() { return sessionId; }
    public void setSessionId(UUID sessionId) { this.sessionId = sessionId; }

    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }

    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }

    public String getModelUsed() { return modelUsed; }
    public void setModelUsed(String modelUsed) { this.modelUsed = modelUsed; }

    public String getToolCallsJson() { return toolCallsJson; }
    public void setToolCallsJson(String toolCallsJson) { this.toolCallsJson = toolCallsJson; }

    public String getChartPayloadJson() { return chartPayloadJson; }
    public void setChartPayloadJson(String chartPayloadJson) { this.chartPayloadJson = chartPayloadJson; }

    public Boolean getGroundedLiveData() { return groundedLiveData; }
    public void setGroundedLiveData(Boolean groundedLiveData) { this.groundedLiveData = groundedLiveData; }

    public Integer getLatencyMs() { return latencyMs; }
    public void setLatencyMs(Integer latencyMs) { this.latencyMs = latencyMs; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
