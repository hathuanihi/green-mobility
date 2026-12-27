package com.greenmobility.modules.copilot.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.greenmobility.common.exception.PaymentBusinessException;
import com.greenmobility.modules.copilot.dto.CopilotDtos;
import com.greenmobility.modules.copilot.entity.CopilotMessage;
import com.greenmobility.modules.copilot.entity.CopilotSession;
import com.greenmobility.modules.copilot.repository.CopilotMessageRepository;
import com.greenmobility.modules.copilot.repository.CopilotSessionRepository;
import com.greenmobility.modules.copilot.tool.CopilotToolRegistry;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

@Service
public class CopilotOrchestratorService {

    private static final Logger log = LoggerFactory.getLogger(CopilotOrchestratorService.class);

    private final CopilotSessionRepository sessionRepository;
    private final CopilotMessageRepository messageRepository;
    private final CopilotToolRegistry toolRegistry;
    private final GeminiCopilotClient geminiClient;
    private final LocalCopilotFallbackService fallbackService;
    private final ObjectMapper objectMapper;
    private final int maxToolRounds;
    private final Timer latencyTimer;

    @Autowired
    public CopilotOrchestratorService(CopilotSessionRepository sessionRepository,
                                      CopilotMessageRepository messageRepository,
                                      CopilotToolRegistry toolRegistry,
                                      GeminiCopilotClient geminiClient,
                                      LocalCopilotFallbackService fallbackService,
                                      ObjectMapper objectMapper,
                                      @Value("${green-mobility.ai.gemini.max-tool-rounds:4}") int maxToolRounds,
                                      @Autowired(required = false) MeterRegistry meterRegistry) {
        this.sessionRepository = sessionRepository;
        this.messageRepository = messageRepository;
        this.toolRegistry = toolRegistry;
        this.geminiClient = geminiClient;
        this.fallbackService = fallbackService;
        this.objectMapper = objectMapper;
        this.maxToolRounds = Math.max(1, Math.min(6, maxToolRounds));
        this.latencyTimer = meterRegistry != null
                ? Timer.builder("gm.copilot.latency").description("AI Copilot end-to-end latency").register(meterRegistry)
                : null;
    }

    @Transactional
    public CopilotDtos.ChatResponse chatSync(UUID adminId, CopilotDtos.ChatRequest request) {
        return runOrchestration(adminId, request, event -> { /* no-op */ });
    }

    public void chatStream(UUID adminId, CopilotDtos.ChatRequest request, SseEmitter emitter) {
        try {
            runOrchestration(adminId, request, event -> sendSse(emitter, event));
            emitter.complete();
        } catch (Exception e) {
            log.warn("Copilot SSE stream error: {}", e.getMessage());
            sendSse(emitter, new CopilotDtos.ErrorEvent(e.getMessage()));
            emitter.completeWithError(e);
        }
    }

    @Transactional
    protected CopilotDtos.ChatResponse runOrchestration(UUID adminId,
                                                        CopilotDtos.ChatRequest request,
                                                        Consumer<CopilotDtos.CopilotSseEvent> emit) {
        long startNs = System.nanoTime();
        CopilotSession session = resolveOrCreateSession(adminId, request);
        emit.accept(new CopilotDtos.SessionEvent(session.getId(), session.getTitle()));

        // Persist user turn
        CopilotMessage userMsg = new CopilotMessage();
        userMsg.setSessionId(session.getId());
        userMsg.setRole("USER");
        userMsg.setContent(request.message().trim());
        userMsg.setGroundedLiveData(false);
        messageRepository.save(userMsg);

        List<CopilotDtos.ToolCallTrace> toolCalls = new ArrayList<>();
        List<CopilotDtos.ChartPayload> charts = new ArrayList<>();
        String reply = null;
        String modelUsed = "local-live-analytics";
        boolean grounded = true;

        if (geminiClient.isConfigured()) {
            List<Map<String, Object>> contents = buildGeminiContents(session.getId());
            List<Map<String, Object>> declarations = toolRegistry.getGeminiToolDeclarations();

            for (int round = 0; round < maxToolRounds; round++) {
                var turn = geminiClient.generate(contents, declarations);
                if (!turn.ok()) {
                    log.warn("Gemini turn failed in round {}: {}", round, turn.errorMessage());
                    break;
                }
                modelUsed = turn.modelUsed();

                if (turn.functionCalls().isEmpty()) {
                    if (turn.text() != null && !turn.text().isBlank()) {
                        reply = turn.text();
                    }
                    break;
                }

                // Append model's functionCall turn
                if (turn.rawModelContent() != null) {
                    contents.add(turn.rawModelContent());
                }

                List<Map<String, Object>> responseParts = new ArrayList<>();
                for (var fc : turn.functionCalls()) {
                    emit.accept(new CopilotDtos.ToolStartEvent(fc.name(), fc.args()));
                    var exec = toolRegistry.execute(fc.name(), fc.args());
                    toolCalls.add(new CopilotDtos.ToolCallTrace(fc.name(), fc.args(), exec.summary(), exec.durationMs()));
                    emit.accept(new CopilotDtos.ToolResultEvent(fc.name(), exec.summary(), exec.durationMs()));
                    if (exec.chart() != null) {
                        charts.add(exec.chart());
                        emit.accept(new CopilotDtos.ChartDataEvent(exec.chart()));
                    }
                    responseParts.add(Map.of(
                            "functionResponse", Map.of(
                                    "name", fc.name(),
                                    "response", Map.of("result", parseMapSafe(exec.jsonResult()))
                            )
                    ));
                }
                contents.add(Map.of("role", "user", "parts", responseParts));
            }
        }

        if (reply == null || reply.isBlank()) {
            var fb = fallbackService.answer(request.message());
            reply = fb.markdownReply();
            modelUsed = "local-live-analytics";
            grounded = fb.groundedLiveData();
            for (var tr : fb.toolCalls()) {
                toolCalls.add(tr);
                emit.accept(new CopilotDtos.ToolResultEvent(tr.toolName(), tr.summary(), tr.durationMs()));
            }
            for (var ch : fb.charts()) {
                charts.add(ch);
                emit.accept(new CopilotDtos.ChartDataEvent(ch));
            }
        }

        // Stream reply chunks smoothly for SSE clients
        emitChunks(reply, emit);

        long latencyMs = (System.nanoTime() - startNs) / 1_000_000L;
        if (latencyTimer != null) {
            latencyTimer.record(latencyMs, TimeUnit.MILLISECONDS);
        }

        CopilotMessage aiMsg = new CopilotMessage();
        aiMsg.setSessionId(session.getId());
        aiMsg.setRole("ASSISTANT");
        aiMsg.setContent(reply);
        aiMsg.setModelUsed(modelUsed);
        aiMsg.setToolCallsJson(toJson(toolCalls));
        aiMsg.setChartPayloadJson(toJson(charts));
        aiMsg.setGroundedLiveData(grounded);
        aiMsg.setLatencyMs((int) latencyMs);
        CopilotMessage savedAi = messageRepository.save(aiMsg);

        session.setLastMessageAt(Instant.now());
        sessionRepository.save(session);

        emit.accept(new CopilotDtos.DoneEvent(session.getId(), savedAi.getId(), modelUsed, latencyMs, grounded));

        return new CopilotDtos.ChatResponse(
                session.getId(), savedAi.getId(), reply, modelUsed, grounded, latencyMs, toolCalls, charts
        );
    }

    @Transactional(readOnly = true)
    public List<CopilotDtos.SessionSummaryDto> listSessions(UUID adminId) {
        return sessionRepository.findTop30ByAdminIdOrderByLastMessageAtDesc(adminId).stream()
                .map(s -> new CopilotDtos.SessionSummaryDto(s.getId(), s.getTitle(), s.getLastMessageAt(), s.getCreatedAt()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<CopilotDtos.MessageHistoryDto> getMessages(UUID adminId, UUID sessionId) {
        CopilotSession session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new PaymentBusinessException(HttpStatus.NOT_FOUND, "COPILOT_SESSION_NOT_FOUND",
                        "Không tìm thấy phiên hội thoại"));
        if (!adminId.equals(session.getAdminId())) {
            throw new PaymentBusinessException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                    "Bạn không có quyền xem phiên hội thoại của người khác");
        }
        return messageRepository.findBySessionIdOrderByCreatedAtAsc(sessionId).stream()
                .map(m -> new CopilotDtos.MessageHistoryDto(
                        m.getId(), m.getRole(), m.getContent(), m.getModelUsed(),
                        parseToolCalls(m.getToolCallsJson()),
                        parseCharts(m.getChartPayloadJson()),
                        Boolean.TRUE.equals(m.getGroundedLiveData()),
                        m.getLatencyMs(), m.getCreatedAt()
                ))
                .toList();
    }

    @Transactional
    public void deleteSession(UUID adminId, UUID sessionId) {
        CopilotSession session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new PaymentBusinessException(HttpStatus.NOT_FOUND, "COPILOT_SESSION_NOT_FOUND",
                        "Không tìm thấy phiên hội thoại"));
        if (!adminId.equals(session.getAdminId())) {
            throw new PaymentBusinessException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                    "Bạn không có quyền xóa phiên hội thoại của người khác");
        }
        sessionRepository.delete(session);
    }

    private CopilotSession resolveOrCreateSession(UUID adminId, CopilotDtos.ChatRequest request) {
        if (request.sessionId() != null) {
            CopilotSession existing = sessionRepository.findById(request.sessionId())
                    .orElseThrow(() -> new PaymentBusinessException(HttpStatus.NOT_FOUND, "COPILOT_SESSION_NOT_FOUND",
                            "Không tìm thấy phiên hội thoại"));
            if (!adminId.equals(existing.getAdminId())) {
                throw new PaymentBusinessException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                        "Bạn không có quyền truy cập phiên hội thoại này");
            }
            return existing;
        }
        CopilotSession s = new CopilotSession();
        s.setAdminId(adminId);
        String title = request.message().trim();
        s.setTitle(title.length() > 60 ? title.substring(0, 60) + "…" : title);
        s.setLastMessageAt(Instant.now());
        return sessionRepository.save(s);
    }

    private List<Map<String, Object>> buildGeminiContents(UUID sessionId) {
        List<CopilotMessage> recent = messageRepository.findBySessionIdOrderByCreatedAtAsc(sessionId);
        int start = Math.max(0, recent.size() - 10);
        List<Map<String, Object>> contents = new ArrayList<>();
        for (int i = start; i < recent.size(); i++) {
            CopilotMessage m = recent.get(i);
            String role = "USER".equalsIgnoreCase(m.getRole()) ? "user" : "model";
            contents.add(Map.of("role", role, "parts", List.of(Map.of("text", m.getContent()))));
        }
        return contents;
    }

    private void emitChunks(String text, Consumer<CopilotDtos.CopilotSseEvent> emit) {
        if (text == null || text.isEmpty()) return;
        int chunkSize = 80;
        for (int i = 0; i < text.length(); i += chunkSize) {
            emit.accept(new CopilotDtos.TokenEvent(text.substring(i, Math.min(text.length(), i + chunkSize))));
        }
    }

    private void sendSse(SseEmitter emitter, CopilotDtos.CopilotSseEvent event) {
        try {
            emitter.send(SseEmitter.event()
                    .name(event.eventName())
                    .data(toJson(event)));
        } catch (IOException e) {
            log.debug("SSE client disconnected during {}: {}", event.eventName(), e.getMessage());
        }
    }

    private String toJson(Object o) {
        try { return objectMapper.writeValueAsString(o); } catch (Exception e) { return "[]"; }
    }

    private Object parseMapSafe(String json) {
        try { return objectMapper.readValue(json, Object.class); } catch (Exception e) { return Map.of("raw", json); }
    }

    private List<CopilotDtos.ToolCallTrace> parseToolCalls(String json) {
        if (json == null || json.isBlank()) return List.of();
        try { return objectMapper.readValue(json, new TypeReference<>() {}); } catch (Exception e) { return List.of(); }
    }

    private List<CopilotDtos.ChartPayload> parseCharts(String json) {
        if (json == null || json.isBlank()) return List.of();
        try { return objectMapper.readValue(json, new TypeReference<>() {}); } catch (Exception e) { return List.of(); }
    }
}
