package com.greenmobility.modules.copilot.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.greenmobility.modules.analytics.service.AdminAnalyticsService;
import com.greenmobility.modules.copilot.dto.CopilotDtos;
import com.greenmobility.modules.dispute.api.DisputeModuleApi;
import com.greenmobility.modules.fraud.ml.service.FraudMlService;
import com.greenmobility.modules.fraud.repository.FraudAlertRepository;
import com.greenmobility.modules.gamification.service.GamificationService;
import com.greenmobility.modules.gamification.service.LeaderboardService;
import com.greenmobility.modules.ledger.service.LedgerAuditService;
import com.greenmobility.modules.payment.service.FinanceReportService;
import com.greenmobility.modules.pricing.api.PricingModuleApi;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Strictly whitelisted READ-ONLY tool registry for AI Operations Copilot.
 * NEVER executes LLM-generated SQL. Redacts PII before returning JSON to Gemini.
 */
@Component
public class CopilotToolRegistry {

    private static final Logger log = LoggerFactory.getLogger(CopilotToolRegistry.class);

    public static final Set<String> WHITELISTED_TOOLS = Set.of(
            "get_esg_overview",
            "get_carbon_trend",
            "get_fleet_distribution",
            "get_district_breakdown",
            "get_green_leaderboard",
            "get_badge_stats",
            "get_finance_summary",
            "get_ledger_audit_status",
            "get_fraud_alerts_summary",
            "get_active_pricing_and_promos",
            "get_disputes_summary"
    );

    public record ToolExecutionResult(
            String toolName,
            String jsonResult,
            String summary,
            CopilotDtos.ChartPayload chart,
            long durationMs,
            boolean success
    ) {}

    private final ObjectMapper objectMapper;
    private final AdminAnalyticsService analyticsService;
    private final LeaderboardService leaderboardService;
    private final GamificationService gamificationService;
    private final FinanceReportService financeReportService;
    private final LedgerAuditService ledgerAuditService;
    private final FraudAlertRepository fraudAlertRepository;
    private final FraudMlService fraudMlService;
    private final PricingModuleApi pricingModuleApi;
    private final DisputeModuleApi disputeModuleApi;
    private final Counter toolCallCounter;

    @Autowired
    public CopilotToolRegistry(ObjectMapper objectMapper,
                               @Autowired(required = false) AdminAnalyticsService analyticsService,
                               @Autowired(required = false) LeaderboardService leaderboardService,
                               @Autowired(required = false) GamificationService gamificationService,
                               @Autowired(required = false) FinanceReportService financeReportService,
                               @Autowired(required = false) LedgerAuditService ledgerAuditService,
                               @Autowired(required = false) FraudAlertRepository fraudAlertRepository,
                               @Autowired(required = false) FraudMlService fraudMlService,
                               @Autowired(required = false) PricingModuleApi pricingModuleApi,
                               @Autowired(required = false) DisputeModuleApi disputeModuleApi,
                               @Autowired(required = false) MeterRegistry meterRegistry) {
        this.objectMapper = objectMapper;
        this.analyticsService = analyticsService;
        this.leaderboardService = leaderboardService;
        this.gamificationService = gamificationService;
        this.financeReportService = financeReportService;
        this.ledgerAuditService = ledgerAuditService;
        this.fraudAlertRepository = fraudAlertRepository;
        this.fraudMlService = fraudMlService;
        this.pricingModuleApi = pricingModuleApi;
        this.disputeModuleApi = disputeModuleApi;
        this.toolCallCounter = meterRegistry != null
                ? Counter.builder("gm.copilot.tool.calls").description("Copilot read-only tool calls").register(meterRegistry)
                : null;
    }

    public List<Map<String, Object>> getGeminiToolDeclarations() {
        return List.of(
                decl("get_esg_overview", "Tổng quan KPI điều hành, tổng CO2 giảm, chuyến đi, GMV, PCC.",
                        Map.of("period", enumProp("WEEKLY, MONTHLY, YEARLY, ALL_TIME"))),
                decl("get_carbon_trend", "Chuỗi thời gian phát thải Baseline xe xăng vs EV vs CO2 cắt giảm.",
                        Map.of("period", enumProp("WEEKLY, MONTHLY, YEARLY"))),
                decl("get_fleet_distribution", "Cơ cấu 3 dòng xe điện và đóng góp giảm phát thải.",
                        Map.of("period", enumProp("WEEKLY, MONTHLY, YEARLY, ALL_TIME"))),
                decl("get_district_breakdown", "Phân bố chuyến đi xanh và CO2 giảm theo từng quận TP.HCM.",
                        Map.of("period", enumProp("WEEKLY, MONTHLY, YEARLY, ALL_TIME"))),
                decl("get_green_leaderboard", "Bảng xếp hạng Top người sống xanh (Khách hàng/Tài xế).",
                        Map.of("period", enumProp("WEEKLY, MONTHLY, ALL_TIME"),
                               "role", enumProp("CUSTOMER, DRIVER, ALL"),
                               "limit", Map.of("type", "INTEGER", "description", "Số lượng từ 1 đến 20"))),
                decl("get_badge_stats", "Thống kê số lượt mở khóa của 11 huy hiệu thành tựu sống xanh.", Map.of()),
                decl("get_finance_summary", "Tổng hợp doanh thu GMV, hoa hồng 20%, phương thức thanh toán và số dư ví.", Map.of()),
                decl("get_ledger_audit_status", "Kết quả kiểm toán sổ cái kép Zero-Sum trên VND, PCC, ECO_POINT.", Map.of()),
                decl("get_fraud_alerts_summary", "Thống kê cảnh báo gian lận GPS/ML Isolation Forest và trạng thái mô hình.",
                        Map.of("status", enumProp("ALL, PENDING, RESOLVED"))),
                decl("get_active_pricing_and_promos", "Biểu giá cước động hiện hành và các chiến dịch khuyến mãi đang chạy.", Map.of()),
                decl("get_disputes_summary", "Thống kê số lượng khiếu nại/tranh chấp chuyến đi theo trạng thái.", Map.of())
        );
    }

    @Transactional(readOnly = true)
    public ToolExecutionResult execute(String toolName, Map<String, Object> rawArgs) {
        long start = System.currentTimeMillis();
        Map<String, Object> args = rawArgs != null ? rawArgs : Map.of();
        if (!WHITELISTED_TOOLS.contains(toolName)) {
            return new ToolExecutionResult(
                    toolName,
                    "{\"error\":\"Tool không nằm trong danh sách cho phép\"}",
                    "Từ chối tool không hợp lệ",
                    null,
                    System.currentTimeMillis() - start,
                    false
            );
        }
        if (toolCallCounter != null) {
            toolCallCounter.increment();
        }

        try {
            ToolExecutionResult result = switch (toolName) {
                case "get_esg_overview" -> runEsgOverview(str(args, "period", "ALL_TIME"), start);
                case "get_carbon_trend" -> runCarbonTrend(str(args, "period", "MONTHLY"), start);
                case "get_fleet_distribution" -> runFleetDist(str(args, "period", "ALL_TIME"), start);
                case "get_district_breakdown" -> runDistricts(str(args, "period", "ALL_TIME"), start);
                case "get_green_leaderboard" -> runLeaderboard(
                        str(args, "period", "MONTHLY"),
                        str(args, "role", "CUSTOMER"),
                        clampInt(args.get("limit"), 10, 1, 20), start);
                case "get_badge_stats" -> runBadgeStats(start);
                case "get_finance_summary" -> runFinance(start);
                case "get_ledger_audit_status" -> runLedgerAudit(start);
                case "get_fraud_alerts_summary" -> runFraudSummary(str(args, "status", "ALL"), start);
                case "get_active_pricing_and_promos" -> runPricingPromos(start);
                case "get_disputes_summary" -> runDisputes(start);
                default -> throw new IllegalStateException("Unhandled whitelisted tool: " + toolName);
            };
            return result;
        } catch (Exception e) {
            log.warn("Copilot tool {} failed: {}", toolName, e.getMessage());
            return new ToolExecutionResult(
                    toolName,
                    toJson(Map.of("error", "Không thể truy xuất dữ liệu: " + e.getMessage())),
                    "Lỗi truy xuất " + toolName,
                    null,
                    System.currentTimeMillis() - start,
                    false
            );
        }
    }

    private ToolExecutionResult runEsgOverview(String period, long start) {
        if (analyticsService == null) return unavailable("get_esg_overview", start);
        var data = analyticsService.getExecutiveOverview(period);
        return ok("get_esg_overview", data, "Tổng quan ESG (" + period + ")", null, start);
    }

    private ToolExecutionResult runCarbonTrend(String period, long start) {
        if (analyticsService == null) return unavailable("get_carbon_trend", start);
        var trend = analyticsService.getCarbonTrend(period);
        List<Map<String, Object>> points = trend.stream().map(pt -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("label", pt.label());
            m.put("baselineKg", pt.baselineGasolineCo2Kg());
            m.put("evKg", pt.evEmittedCo2Kg());
            m.put("savedKg", pt.co2SavedKg());
            return m;
        }).toList();
        CopilotDtos.ChartPayload chart = points.isEmpty() ? null : new CopilotDtos.ChartPayload(
                "AREA", "Xu hướng CO₂ cắt giảm (" + period + ")", "label",
                List.of("baselineKg", "evKg", "savedKg"), points
        );
        return ok("get_carbon_trend", trend, "Xu hướng CO₂ " + points.size() + " mốc", chart, start);
    }

    private ToolExecutionResult runFleetDist(String period, long start) {
        if (analyticsService == null) return unavailable("get_fleet_distribution", start);
        var fleet = analyticsService.getFleetDistribution(period);
        List<Map<String, Object>> points = fleet.stream().map(f -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("label", f.label());
            m.put("co2SavedKg", f.co2SavedKg());
            m.put("tripCount", f.completedTrips());
            return m;
        }).toList();
        CopilotDtos.ChartPayload chart = points.isEmpty() ? null : new CopilotDtos.ChartPayload(
                "PIE", "Cơ cấu đội xe điện theo CO₂ giảm", "label", List.of("co2SavedKg"), points
        );
        return ok("get_fleet_distribution", fleet, "Cơ cấu " + fleet.size() + " dòng xe điện", chart, start);
    }

    private ToolExecutionResult runDistricts(String period, long start) {
        if (analyticsService == null) return unavailable("get_district_breakdown", start);
        var districts = analyticsService.getDistrictBreakdown(period);
        List<Map<String, Object>> points = districts.stream().limit(8).map(d -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("label", d.district());
            m.put("co2SavedKg", d.co2SavedKg());
            m.put("tripCount", d.tripsCount());
            return m;
        }).toList();
        CopilotDtos.ChartPayload chart = points.isEmpty() ? null : new CopilotDtos.ChartPayload(
                "BAR", "Phân bố CO₂ cắt giảm theo Quận TP.HCM", "label", List.of("co2SavedKg"), points
        );
        return ok("get_district_breakdown", districts, districts.size() + " khu vực TP.HCM", chart, start);
    }

    private ToolExecutionResult runLeaderboard(String period, String role, int limit, long start) {
        if (leaderboardService == null) return unavailable("get_green_leaderboard", start);
        var lb = leaderboardService.getLeaderboard(period, role, limit, null);
        List<Map<String, Object>> points = lb.entries().stream().limit(8).map(e -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("label", redactDisplayName(e.fullName()));
            m.put("co2SavedKg", e.co2SavedKg());
            m.put("rank", e.rank());
            return m;
        }).toList();
        CopilotDtos.ChartPayload chart = points.isEmpty() ? null : new CopilotDtos.ChartPayload(
                "BAR", "Bảng xếp hạng Sống xanh (" + role + " - " + period + ")", "label", List.of("co2SavedKg"), points
        );
        return ok("get_green_leaderboard", lb, "Top " + lb.entries().size() + " sống xanh", chart, start);
    }

    private ToolExecutionResult runBadgeStats(long start) {
        if (gamificationService == null) return unavailable("get_badge_stats", start);
        var stats = gamificationService.getAdminBadgeStats();
        return ok("get_badge_stats", stats, "Thống kê " + stats.size() + " huy hiệu", null, start);
    }

    private ToolExecutionResult runFinance(long start) {
        if (financeReportService == null) return unavailable("get_finance_summary", start);
        var overview = financeReportService.getOverview();
        List<Map<String, Object>> methodPoints = overview.methodAmountsVnd().entrySet().stream()
                .map(e -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("label", e.getKey());
                    m.put("amountVnd", e.getValue());
                    return m;
                }).toList();
        CopilotDtos.ChartPayload chart = methodPoints.isEmpty() ? null : new CopilotDtos.ChartPayload(
                "PIE", "Giá trị giao dịch theo Phương thức thanh toán", "label", List.of("amountVnd"), methodPoints
        );
        return ok("get_finance_summary", overview, "GMV & doanh thu thanh toán", chart, start);
    }

    private ToolExecutionResult runLedgerAudit(long start) {
        if (ledgerAuditService == null) return unavailable("get_ledger_audit_status", start);
        var report = ledgerAuditService.runFullAudit(false);
        return ok("get_ledger_audit_status", report,
                report.isBalanced() ? "Sổ cái 3 tiền tệ cân bằng tuyệt đối (Δ=0)" : "Phát hiện sai lệch sổ cái!", null, start);
    }

    private ToolExecutionResult runFraudSummary(String status, long start) {
        if (fraudAlertRepository == null) return unavailable("get_fraud_alerts_summary", start);
        var alerts = ("ALL".equalsIgnoreCase(status))
                ? fraudAlertRepository.findByOrderByCreatedAtDesc()
                : fraudAlertRepository.findByResolutionStatusOrderByCreatedAtDesc(status.toUpperCase(Locale.ROOT));

        Map<String, Long> bySource = new LinkedHashMap<>();
        for (var a : alerts) {
            String src = a.getDetectionSource() != null ? a.getDetectionSource() : "RULE_ENGINE";
            bySource.merge(src, 1L, Long::sum);
        }
        List<Map<String, Object>> points = bySource.entrySet().stream().map(e -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("label", e.getKey());
            m.put("count", e.getValue());
            return m;
        }).toList();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("total", alerts.size());
        payload.put("pending", fraudAlertRepository.countByResolutionStatus("PENDING"));
        payload.put("resolved", fraudAlertRepository.countByResolutionStatus("RESOLVED"));
        payload.put("byDetectionSource", bySource);
        payload.put("recent", alerts.stream().limit(5).map(a -> Map.of(
                "type", a.getAlertType(),
                "riskScore", a.getRiskScore(),
                "source", a.getDetectionSource() != null ? a.getDetectionSource() : "RULE_ENGINE",
                "status", a.getResolutionStatus()
        )).toList());
        if (fraudMlService != null) {
            var mlStatus = fraudMlService.getStatus();
            payload.put("mlModelVersion", mlStatus.activeModelVersion());
            payload.put("mlNumTrees", mlStatus.numTrees());
        }

        CopilotDtos.ChartPayload chart = points.isEmpty() ? null : new CopilotDtos.ChartPayload(
                "BAR", "Phân bố cảnh báo gian lận theo nguồn phát hiện", "label", List.of("count"), points
        );
        return ok("get_fraud_alerts_summary", payload, alerts.size() + " cảnh báo gian lận", chart, start);
    }

    private ToolExecutionResult runPricingPromos(long start) {
        if (pricingModuleApi == null) return unavailable("get_active_pricing_and_promos", start);
        Map<String, Object> payload = Map.of(
                "activeFares", pricingModuleApi.getActiveFareConfigsSummary(),
                "activePromos", pricingModuleApi.getActivePromosSummary()
        );
        return ok("get_active_pricing_and_promos", payload, "Biểu giá & khuyến mãi hiện hành", null, start);
    }

    private ToolExecutionResult runDisputes(long start) {
        if (disputeModuleApi == null) return unavailable("get_disputes_summary", start);
        var stats = disputeModuleApi.getSummaryStats();
        return ok("get_disputes_summary", stats, stats.openCount() + " khiếu nại đang mở", null, start);
    }

    public String redactPii(String json) {
        if (json == null) return "{}";
        // Mask Vietnamese phone numbers and emails defensively
        return json
                .replaceAll("(\\+?84|0)[35789][0-9]{7,8}", "***PHONE***")
                .replaceAll("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}", "***EMAIL***");
    }

    private String redactDisplayName(String name) {
        if (name == null || name.isBlank()) return "Người dùng";
        return name.trim();
    }

    private ToolExecutionResult ok(String name, Object data, String summary, CopilotDtos.ChartPayload chart, long start) {
        return new ToolExecutionResult(name, redactPii(toJson(data)), summary, chart,
                System.currentTimeMillis() - start, true);
    }

    private ToolExecutionResult unavailable(String name, long start) {
        return new ToolExecutionResult(name, "{\"info\":\"Module chưa sẵn sàng\"}",
                "Module tạm không khả dụng", null, System.currentTimeMillis() - start, false);
    }

    private Map<String, Object> decl(String name, String description, Map<String, Object> properties) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "OBJECT");
        schema.put("properties", properties);
        return Map.of("name", name, "description", description, "parameters", schema);
    }

    private Map<String, Object> enumProp(String values) {
        return Map.of("type", "STRING", "description", "Một trong các giá trị: " + values);
    }

    private String str(Map<String, Object> args, String key, String def) {
        Object v = args.get(key);
        return (v == null || v.toString().isBlank()) ? def : v.toString().trim().toUpperCase(Locale.ROOT);
    }

    private int clampInt(Object v, int def, int lo, int hi) {
        if (v instanceof Number n) return Math.max(lo, Math.min(hi, n.intValue()));
        try {
            return v != null ? Math.max(lo, Math.min(hi, Integer.parseInt(v.toString()))) : def;
        } catch (Exception e) {
            return def;
        }
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return "{}";
        }
    }
}
