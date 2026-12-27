package com.greenmobility.modules.copilot.service;

import com.greenmobility.modules.copilot.dto.CopilotDtos;
import com.greenmobility.modules.copilot.tool.CopilotToolRegistry;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * Deterministic intent-aware fallback that executes the EXACT SAME whitelisted
 * live read-only tools as Gemini Function Calling, ensuring zero downtime and
 * zero fake/hardcoded metrics when GEMINI_API_KEY is unset or upstream fails.
 */
@Service
public class LocalCopilotFallbackService {

    private final CopilotToolRegistry toolRegistry;

    public LocalCopilotFallbackService(CopilotToolRegistry toolRegistry) {
        this.toolRegistry = toolRegistry;
    }

    public record FallbackResult(
            String markdownReply,
            List<CopilotDtos.ToolCallTrace> toolCalls,
            List<CopilotDtos.ChartPayload> charts,
            boolean groundedLiveData
    ) {}

    public FallbackResult answer(String prompt) {
        String q = prompt != null ? prompt.toLowerCase(Locale.ROOT) : "";
        List<CopilotDtos.ToolCallTrace> traces = new ArrayList<>();
        List<CopilotDtos.ChartPayload> charts = new ArrayList<>();
        StringBuilder md = new StringBuilder();
        md.append("> ⚡ **Chế độ Phân tích Dữ liệu Trực tiếp** *(gọi trực tiếp 11 công cụ read-only trên PostgreSQL/Redis — đảm bảo hoạt động liên tục)*\n\n");

        boolean anyOk = false;

        if (matches(q, "tài chính|doanh thu|gmv|hoa hồng|thanh toán|rút tiền|finance")) {
            var r = run("get_finance_summary", Map.of(), traces, charts);
            anyOk |= r.success();
            md.append("## 📊 Báo cáo Tài chính & Thanh toán Live\n```json\n").append(r.jsonResult()).append("\n```\n\n");
        } else if (matches(q, "sổ cái|ledger|kiểm toán|zero-sum|audit|đối soát")) {
            var r = run("get_ledger_audit_status", Map.of(), traces, charts);
            anyOk |= r.success();
            md.append("## 📒 Kết quả Kiểm toán Sổ cái Kép 3 Tiền tệ\n```json\n").append(r.jsonResult()).append("\n```\n\n");
        } else if (matches(q, "gian lận|fraud|gps|isolation|ml|bất thường|carbon farming")) {
            var r = run("get_fraud_alerts_summary", Map.of("status", "ALL"), traces, charts);
            anyOk |= r.success();
            md.append("## 🛡️ Giám sát Gian lận GPS & Mô hình Isolation Forest\n```json\n").append(r.jsonResult()).append("\n```\n\n");
        } else if (matches(q, "xếp hạng|leaderboard|top|huy hiệu|badge|gamification")) {
            var lb = run("get_green_leaderboard", Map.of("period", "MONTHLY", "role", "CUSTOMER", "limit", 10), traces, charts);
            var bg = run("get_badge_stats", Map.of(), traces, charts);
            anyOk |= lb.success() || bg.success();
            md.append("## 🏆 Bảng xếp hạng Sống xanh & Thống kê Huy hiệu\n```json\n").append(lb.jsonResult()).append("\n```\n\n");
        } else if (matches(q, "quận|khu vực|thủ đức|tp\\.hcm|district|bản đồ")) {
            var r = run("get_district_breakdown", Map.of("period", "ALL_TIME"), traces, charts);
            anyOk |= r.success();
            md.append("## 🗺️ Phân bố Giảm phát thải CO₂ theo Khu vực TP.HCM\n```json\n").append(r.jsonResult()).append("\n```\n\n");
        } else if (matches(q, "giá|cước|biểu giá|khuyến mãi|promo|pricing|surge")) {
            var r = run("get_active_pricing_and_promos", Map.of(), traces, charts);
            anyOk |= r.success();
            md.append("## 💰 Biểu giá Động & Chiến dịch Khuyến mãi Đang chạy\n```json\n").append(r.jsonResult()).append("\n```\n\n");
        } else if (matches(q, "khiếu nại|tranh chấp|dispute|hoàn tiền|đền bù")) {
            var r = run("get_disputes_summary", Map.of(), traces, charts);
            anyOk |= r.success();
            md.append("## ⚖️ Tổng hợp Khiếu nại & Tranh chấp Chuyến đi\n```json\n").append(r.jsonResult()).append("\n```\n\n");
        } else if (matches(q, "carbon|co2|esg|xu hướng|đội xe|xe điện|fleet")) {
            var ov = run("get_esg_overview", Map.of("period", "ALL_TIME"), traces, charts);
            var tr = run("get_carbon_trend", Map.of("period", "MONTHLY"), traces, charts);
            var fl = run("get_fleet_distribution", Map.of("period", "ALL_TIME"), traces, charts);
            anyOk |= ov.success() || tr.success() || fl.success();
            md.append("## 🌿 Tổng quan ESG, Xu hướng CO₂ & Cơ cấu Đội xe\n```json\n").append(ov.jsonResult()).append("\n```\n\n");
        } else {
            var ov = run("get_esg_overview", Map.of("period", "ALL_TIME"), traces, charts);
            var fr = run("get_fraud_alerts_summary", Map.of("status", "ALL"), traces, charts);
            var ds = run("get_disputes_summary", Map.of(), traces, charts);
            anyOk |= ov.success() || fr.success() || ds.success();
            md.append("## 📈 Tổng quan Điều hành Green Mobility\n```json\n").append(ov.jsonResult()).append("\n```\n\n");
        }

        md.append("**Gợi ý câu hỏi chuyên sâu:**\n")
          .append("- *\"Phân bố CO₂ cắt giảm theo quận TP.HCM\"*\n")
          .append("- *\"Tình trạng kiểm toán sổ cái 3 tiền tệ và cảnh báo gian lận ML\"*\n")
          .append("- *\"Tổng hợp biểu giá động, khuyến mãi và khiếu nại đang mở\"*");

        return new FallbackResult(md.toString(), traces, charts, anyOk);
    }

    private CopilotToolRegistry.ToolExecutionResult run(String tool, Map<String, Object> args,
                                                        List<CopilotDtos.ToolCallTrace> traces,
                                                        List<CopilotDtos.ChartPayload> charts) {
        var res = toolRegistry.execute(tool, args);
        traces.add(new CopilotDtos.ToolCallTrace(tool, args, res.summary(), res.durationMs()));
        if (res.chart() != null) {
            charts.add(res.chart());
        }
        return res;
    }

    private boolean matches(String text, String regex) {
        return text.matches(".*(" + regex + ").*");
    }
}
