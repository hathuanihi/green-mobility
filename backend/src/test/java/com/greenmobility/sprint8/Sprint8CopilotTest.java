package com.greenmobility.sprint8;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.greenmobility.common.exception.PaymentBusinessException;
import com.greenmobility.modules.analytics.dto.AnalyticsDtos;
import com.greenmobility.modules.analytics.service.AdminAnalyticsService;
import com.greenmobility.modules.copilot.dto.CopilotDtos;
import com.greenmobility.modules.copilot.entity.CopilotMessage;
import com.greenmobility.modules.copilot.entity.CopilotSession;
import com.greenmobility.modules.copilot.repository.CopilotMessageRepository;
import com.greenmobility.modules.copilot.repository.CopilotSessionRepository;
import com.greenmobility.modules.copilot.service.CopilotOrchestratorService;
import com.greenmobility.modules.copilot.service.GeminiCopilotClient;
import com.greenmobility.modules.copilot.service.LocalCopilotFallbackService;
import com.greenmobility.modules.copilot.tool.CopilotToolRegistry;
import com.greenmobility.modules.dispute.api.DisputeModuleApi;
import com.greenmobility.modules.dispute.dto.DisputeDtos;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class Sprint8CopilotTest {

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @Mock private CopilotSessionRepository sessionRepository;
    @Mock private CopilotMessageRepository messageRepository;
    @Mock private AdminAnalyticsService analyticsService;
    @Mock private DisputeModuleApi disputeModuleApi;
    @Mock private GeminiCopilotClient geminiClient;

    @Test
    @DisplayName("AC-05: CopilotToolRegistry có đúng 11 tool whitelisted chỉ đọc, từ chối tool lạ và ẩn PII")
    void toolRegistryWhitelistAndPiiRedaction() {
        CopilotToolRegistry registry = new CopilotToolRegistry(
                objectMapper, analyticsService, null, null, null, null, null, null, null, disputeModuleApi, null);

        assertThat(CopilotToolRegistry.WHITELISTED_TOOLS).hasSize(11);
        assertThat(registry.getGeminiToolDeclarations()).hasSize(11);

        var rejected = registry.execute("drop_table_sql", Map.of());
        assertThat(rejected.success()).isFalse();
        assertThat(rejected.jsonResult()).contains("không nằm trong danh sách cho phép");

        String redacted = registry.redactPii("Liên hệ 0909123456 hoặc admin@greenmobility.vn");
        assertThat(redacted).doesNotContain("0909123456").doesNotContain("admin@greenmobility.vn");
    }

    @Test
    @DisplayName("AC-06: Khi tắt Gemini, LocalCopilotFallbackService gọi đúng tool thật và tạo ChartPayload")
    void localFallbackInvokesRealToolsAndBuildsChart() {
        when(analyticsService.getDistrictBreakdown("ALL_TIME")).thenReturn(List.of(
                new AnalyticsDtos.DistrictCarbonStatDto("Quận 1", 10.77, 106.70, 10, new BigDecimal("45.2"), new BigDecimal("3.12"), 35.8),
                new AnalyticsDtos.DistrictCarbonStatDto("TP. Thủ Đức", 10.85, 106.77, 15, new BigDecimal("82.0"), new BigDecimal("5.60"), 64.2)
        ));
        when(sessionRepository.save(any(CopilotSession.class))).thenAnswer(inv -> {
            CopilotSession s = inv.getArgument(0);
            if (s.getId() == null) s.setId(UUID.randomUUID());
            return s;
        });
        when(messageRepository.save(any(CopilotMessage.class))).thenAnswer(inv -> {
            CopilotMessage m = inv.getArgument(0);
            if (m.getId() == null) m.setId(UUID.randomUUID());
            return m;
        });
        when(geminiClient.isConfigured()).thenReturn(false);

        CopilotToolRegistry registry = new CopilotToolRegistry(
                objectMapper, analyticsService, null, null, null, null, null, null, null, disputeModuleApi, null);
        LocalCopilotFallbackService fallback = new LocalCopilotFallbackService(registry);
        CopilotOrchestratorService orchestrator = new CopilotOrchestratorService(
                sessionRepository, messageRepository, registry, geminiClient, fallback, objectMapper, 4, null);

        UUID adminId = UUID.randomUUID();
        CopilotDtos.ChatResponse res = orchestrator.chatSync(adminId,
                new CopilotDtos.ChatRequest(null, "Thống kê CO2 theo quận TP.HCM"));

        assertThat(res.modelUsed()).isEqualTo("local-live-analytics");
        assertThat(res.groundedLiveData()).isTrue();
        assertThat(res.toolCalls()).extracting(CopilotDtos.ToolCallTrace::toolName)
                .contains("get_district_breakdown");
        assertThat(res.charts()).hasSize(1);
        assertThat(res.charts().get(0).chartType()).isEqualTo("BAR");
    }

    @Test
    @DisplayName("AC-06: Chặn IDOR khi admin khác cố xem/xóa phiên hội thoại")
    void sessionOwnershipEnforced() {
        UUID ownerId = UUID.randomUUID();
        UUID otherAdminId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        CopilotSession s = new CopilotSession();
        s.setId(sessionId);
        s.setAdminId(ownerId);
        when(sessionRepository.findById(sessionId)).thenReturn(Optional.of(s));

        CopilotToolRegistry registry = new CopilotToolRegistry(
                objectMapper, null, null, null, null, null, null, null, null, null, null);
        CopilotOrchestratorService orchestrator = new CopilotOrchestratorService(
                sessionRepository, messageRepository, registry, geminiClient,
                new LocalCopilotFallbackService(registry), objectMapper, 4, null);

        assertThatThrownBy(() -> orchestrator.getMessages(otherAdminId, sessionId))
                .isInstanceOf(PaymentBusinessException.class)
                .extracting(e -> ((PaymentBusinessException) e).getErrorCode())
                .isEqualTo("FORBIDDEN");

        assertThatThrownBy(() -> orchestrator.deleteSession(otherAdminId, sessionId))
                .isInstanceOf(PaymentBusinessException.class)
                .extracting(e -> ((PaymentBusinessException) e).getErrorCode())
                .isEqualTo("FORBIDDEN");
    }
}
