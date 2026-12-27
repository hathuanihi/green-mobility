package com.greenmobility.modules.copilot.controller;

import com.greenmobility.common.response.ApiResponse;
import com.greenmobility.common.security.UserPrincipal;
import com.greenmobility.modules.copilot.dto.CopilotDtos;
import com.greenmobility.modules.copilot.service.CopilotOrchestratorService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.UUID;

@Tag(name = "10. AI Operations Copilot", description = "Trợ lý AI quản trị viên với Gemini Function Calling (11 read-only tools), SSE streaming và lịch sử phiên")
@RestController
@RequestMapping("/admin/copilot")
@PreAuthorize("hasAnyAuthority('ROLE_ADMIN', 'ROLE_FINANCE', 'ROLE_OPERATOR')")
public class AdminCopilotController {

    private final CopilotOrchestratorService orchestratorService;

    public AdminCopilotController(CopilotOrchestratorService orchestratorService) {
        this.orchestratorService = orchestratorService;
    }

    @Operation(summary = "Chat AI Copilot dạng SSE streaming (Function Calling + Inline Chart + Token)")
    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chatStream(
            @AuthenticationPrincipal UserPrincipal admin,
            @Valid @RequestBody CopilotDtos.ChatRequest request) {
        SseEmitter emitter = new SseEmitter(60_000L);
        orchestratorService.chatStream(admin.getId(), request, emitter);
        return emitter;
    }

    @Operation(summary = "Chat AI Copilot dạng JSON đồng bộ")
    @PostMapping("/chat")
    public ResponseEntity<ApiResponse<CopilotDtos.ChatResponse>> chatSync(
            @AuthenticationPrincipal UserPrincipal admin,
            @Valid @RequestBody CopilotDtos.ChatRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(orchestratorService.chatSync(admin.getId(), request)));
    }

    @Operation(summary = "Danh sách phiên hội thoại AI Copilot của quản trị viên hiện tại")
    @GetMapping("/sessions")
    public ResponseEntity<ApiResponse<List<CopilotDtos.SessionSummaryDto>>> listSessions(
            @AuthenticationPrincipal UserPrincipal admin) {
        return ResponseEntity.ok(ApiResponse.ok(orchestratorService.listSessions(admin.getId())));
    }

    @Operation(summary = "Lịch sử tin nhắn & biểu đồ trong một phiên hội thoại")
    @GetMapping("/sessions/{id}/messages")
    public ResponseEntity<ApiResponse<List<CopilotDtos.MessageHistoryDto>>> getMessages(
            @AuthenticationPrincipal UserPrincipal admin,
            @PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.ok(orchestratorService.getMessages(admin.getId(), id)));
    }

    @Operation(summary = "Xóa phiên hội thoại AI Copilot của chính mình")
    @DeleteMapping("/sessions/{id}")
    public ResponseEntity<ApiResponse<Void>> deleteSession(
            @AuthenticationPrincipal UserPrincipal admin,
            @PathVariable UUID id) {
        orchestratorService.deleteSession(admin.getId(), id);
        return ResponseEntity.ok(ApiResponse.ok("Đã xóa phiên hội thoại", null));
    }
}
