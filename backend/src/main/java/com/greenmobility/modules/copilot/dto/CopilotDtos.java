package com.greenmobility.modules.copilot.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class CopilotDtos {

    private CopilotDtos() {}

    public record ChatRequest(
            UUID sessionId,
            @NotBlank(message = "Nội dung câu hỏi không được để trống")
            @Size(max = 2000, message = "Câu hỏi tối đa 2000 ký tự")
            String message
    ) {}

    public record ToolCallTrace(
            String toolName,
            Map<String, Object> args,
            String summary,
            long durationMs
    ) {}

    public record ChartPayload(
            String chartType,          // AREA, BAR, PIE
            String title,
            String xKey,
            List<String> seriesKeys,
            List<Map<String, Object>> data
    ) {}

    public record ChatResponse(
            UUID sessionId,
            UUID messageId,
            String reply,
            String modelUsed,
            boolean groundedLiveData,
            long latencyMs,
            List<ToolCallTrace> toolCalls,
            List<ChartPayload> charts
    ) {}

    public record SessionSummaryDto(
            UUID id,
            String title,
            Instant lastMessageAt,
            Instant createdAt
    ) {}

    public record MessageHistoryDto(
            UUID id,
            String role,
            String content,
            String modelUsed,
            List<ToolCallTrace> toolCalls,
            List<ChartPayload> charts,
            boolean groundedLiveData,
            Integer latencyMs,
            Instant createdAt
    ) {}

    public sealed interface CopilotSseEvent permits
            SessionEvent, ToolStartEvent, ToolResultEvent, ChartDataEvent, TokenEvent, DoneEvent, ErrorEvent {
        String eventName();
    }

    public record SessionEvent(UUID sessionId, String title) implements CopilotSseEvent {
        @Override public String eventName() { return "session"; }
    }

    public record ToolStartEvent(String toolName, Map<String, Object> args) implements CopilotSseEvent {
        @Override public String eventName() { return "tool_start"; }
    }

    public record ToolResultEvent(String toolName, String summary, long durationMs) implements CopilotSseEvent {
        @Override public String eventName() { return "tool_result"; }
    }

    public record ChartDataEvent(ChartPayload chart) implements CopilotSseEvent {
        @Override public String eventName() { return "chart_data"; }
    }

    public record TokenEvent(String delta) implements CopilotSseEvent {
        @Override public String eventName() { return "token"; }
    }

    public record DoneEvent(UUID sessionId, UUID messageId, String modelUsed,
                            long latencyMs, boolean groundedLiveData) implements CopilotSseEvent {
        @Override public String eventName() { return "done"; }
    }

    public record ErrorEvent(String message) implements CopilotSseEvent {
        @Override public String eventName() { return "error"; }
    }
}
