package com.greenmobility.modules.analytics.service;

import com.greenmobility.modules.analytics.dto.AnalyticsDtos;
import com.greenmobility.modules.carbon.api.CarbonModuleApi;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class AdminAnalyticsService {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final BigDecimal GRAMS_PER_TREE_DAY = new BigDecimal("60.0");
    private static final BigDecimal LED_KW_PER_HOUR = new BigDecimal("0.01");

    private static final DateTimeFormatter DAY_KEY_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DAY_LABEL_FMT = DateTimeFormatter.ofPattern("dd/MM");
    private static final DateTimeFormatter MONTH_KEY_FMT = DateTimeFormatter.ofPattern("yyyy-MM");

    private static final String GEO_PREFIX = "drivers:geo:available:";

    private final JdbcTemplate jdbcTemplate;
    private final CarbonModuleApi carbonModuleApi;
    private final StringRedisTemplate redisTemplate;

    private record DistrictRef(String name, List<String> keywords, double lat, double lng) {}

    private static final List<DistrictRef> HCMC_DISTRICTS = List.of(
            new DistrictRef("Quận 1", List.of("quận 1", "quan 1", "q.1", "q1", "bến thành", "ben thanh", "nhà hát", "nguyễn huệ"), 10.7756, 106.7004),
            new DistrictRef("TP. Thủ Đức", List.of("thủ đức", "thu duc", "quận 2", "quận 9", "đại học công nghệ thông tin", "uit", "khu công nghệ cao", "thảo điền", "linh trung"), 10.8494, 106.7717),
            new DistrictRef("Quận 7", List.of("quận 7", "quan 7", "q.7", "phú mỹ hưng", "crescent", "tân phong"), 10.7340, 106.7218),
            new DistrictRef("Bình Thạnh", List.of("bình thạnh", "binh thanh", "landmark 81", "vinhomes", "hàng xanh"), 10.8106, 106.7091),
            new DistrictRef("Quận 3", List.of("quận 3", "quan 3", "q.3", "hồ con rùa", "ho con rua", "võ thị sáu"), 10.7844, 106.6844),
            new DistrictRef("Tân Bình", List.of("tân bình", "tan binh", "tân sơn nhất", "tan son nhat", "cộng hòa"), 10.8015, 106.6526),
            new DistrictRef("Phú Nhuận", List.of("phú nhuận", "phu nhuan", "phan xích long"), 10.7992, 106.6803),
            new DistrictRef("Quận 10", List.of("quận 10", "quan 10", "q.10", "sư vạn hạnh", "bách khoa"), 10.7746, 106.6679),
            new DistrictRef("Quận 5", List.of("quận 5", "quan 5", "q.5", "chợ lớn", "an dương vương"), 10.7540, 106.6634),
            new DistrictRef("Gò Vấp", List.of("gò vấp", "go vap", "quang trung"), 10.8387, 106.6653)
    );

    @Autowired
    public AdminAnalyticsService(JdbcTemplate jdbcTemplate,
                                 CarbonModuleApi carbonModuleApi,
                                 @Autowired(required = false) StringRedisTemplate redisTemplate) {
        this.jdbcTemplate = jdbcTemplate;
        this.carbonModuleApi = carbonModuleApi;
        this.redisTemplate = redisTemplate;
    }

    private record DateWindow(String normalizedPeriod, String label, Instant fromInst, Instant toInst,
                              Instant prevFromInst, Instant prevToInst, LocalDate fromDate, LocalDate toDateInclusive,
                              boolean groupByMonth) {}

    private DateWindow resolveWindow(String period) {
        String p = (period == null || period.isBlank()) ? "ALL_TIME" : period.trim().toUpperCase();
        LocalDate today = LocalDate.now(VN_ZONE);

        return switch (p) {
            case "WEEKLY" -> {
                LocalDate from = today.minusDays(6);
                LocalDate toExcl = today.plusDays(1);
                yield new DateWindow("WEEKLY", "7 ngày gần nhất",
                        from.atStartOfDay(VN_ZONE).toInstant(), toExcl.atStartOfDay(VN_ZONE).toInstant(),
                        from.minusDays(7).atStartOfDay(VN_ZONE).toInstant(), from.atStartOfDay(VN_ZONE).toInstant(),
                        from, today, false);
            }
            case "MONTHLY" -> {
                LocalDate from = today.withDayOfMonth(1);
                LocalDate toExcl = from.plusMonths(1);
                LocalDate prevFrom = from.minusMonths(1);
                yield new DateWindow("MONTHLY", String.format("Tháng %02d/%04d", today.getMonthValue(), today.getYear()),
                        from.atStartOfDay(VN_ZONE).toInstant(), toExcl.atStartOfDay(VN_ZONE).toInstant(),
                        prevFrom.atStartOfDay(VN_ZONE).toInstant(), from.atStartOfDay(VN_ZONE).toInstant(),
                        from, today, false);
            }
            case "YEARLY" -> {
                LocalDate from = today.withDayOfYear(1);
                LocalDate toExcl = from.plusYears(1);
                LocalDate prevFrom = from.minusYears(1);
                yield new DateWindow("YEARLY", "Năm " + today.getYear(),
                        from.atStartOfDay(VN_ZONE).toInstant(), toExcl.atStartOfDay(VN_ZONE).toInstant(),
                        prevFrom.atStartOfDay(VN_ZONE).toInstant(), from.atStartOfDay(VN_ZONE).toInstant(),
                        from, today, true);
            }
            default -> {
                LocalDate from = today.minusDays(29);
                yield new DateWindow("ALL_TIME", "Toàn thời gian",
                        null, null,
                        today.minusDays(59).atStartOfDay(VN_ZONE).toInstant(), today.minusDays(29).atStartOfDay(VN_ZONE).toInstant(),
                        from, today, false);
            }
        };
    }

    @Transactional(readOnly = true)
    public AnalyticsDtos.AdminExecutiveOverviewDto getExecutiveOverview(String period) {
        DateWindow w = resolveWindow(period);

        String tripAggSql = """
                SELECT
                    COUNT(t.id) AS total_requested,
                    COUNT(CASE WHEN t.status = 'COMPLETED' THEN 1 END) AS completed_trips,
                    COUNT(CASE WHEN t.matched_at IS NOT NULL THEN 1 END) AS matched_trips,
                    COALESCE(AVG(CASE WHEN t.matched_at IS NOT NULL AND t.requested_at IS NOT NULL
                                      THEN EXTRACT(EPOCH FROM (t.matched_at - t.requested_at)) END), 0) AS avg_match_sec,
                    COALESCE(SUM(CASE WHEN t.status = 'COMPLETED' THEN COALESCE(r.co2_saved_grams, t.co2_saved_grams, 0) ELSE 0 END), 0) AS co2_g,
                    COALESCE(SUM(CASE WHEN t.status = 'COMPLETED' THEN COALESCE(t.fare_amount, 0) ELSE 0 END), 0) AS gmv_vnd,
                    COALESCE(SUM(CASE WHEN t.status = 'COMPLETED' THEN COALESCE(t.carbon_credits_earned, 0) ELSE 0 END), 0) AS pcc_total,
                    COALESCE(SUM(CASE WHEN t.status = 'COMPLETED' THEN COALESCE(t.loyalty_points_earned, 0) ELSE 0 END), 0) AS pts_total
                FROM trips t
                LEFT JOIN trip_impact_receipts r ON r.trip_id = t.id
                WHERE (?::timestamptz IS NULL OR COALESCE(t.completed_at, t.requested_at) >= ?::timestamptz)
                  AND (?::timestamptz IS NULL OR COALESCE(t.completed_at, t.requested_at) < ?::timestamptz)
                """;

        Timestamp fromTs = w.fromInst() != null ? Timestamp.from(w.fromInst()) : null;
        Timestamp toTs = w.toInst() != null ? Timestamp.from(w.toInst()) : null;
        Map<String, Object> m = jdbcTemplate.queryForMap(tripAggSql, fromTs, fromTs, toTs, toTs);

        long totalRequested = ((Number) m.get("total_requested")).longValue();
        long completedTrips = ((Number) m.get("completed_trips")).longValue();
        long matchedTrips = ((Number) m.get("matched_trips")).longValue();
        double avgMatchSec = Math.max(0.0, Math.round(((Number) m.get("avg_match_sec")).doubleValue() * 10.0) / 10.0);
        double matchRate = totalRequested > 0 ? Math.round((matchedTrips * 1000.0) / totalRequested) / 10.0 : 0.0;

        BigDecimal co2Grams = toBd(m.get("co2_g"));
        BigDecimal co2Kg = co2Grams.divide(BigDecimal.valueOf(1000), 2, RoundingMode.HALF_UP);
        BigDecimal co2Tons = co2Grams.divide(BigDecimal.valueOf(1_000_000), 4, RoundingMode.HALF_UP);
        BigDecimal gmvVnd = toBd(m.get("gmv_vnd")).setScale(0, RoundingMode.HALF_UP);
        BigDecimal pccTotal = toBd(m.get("pcc_total")).setScale(4, RoundingMode.HALF_UP);
        long ptsTotal = ((Number) m.get("pts_total")).longValue();

        // Previous period comparison
        if (w.prevFromInst() != null && w.prevToInst() != null) {
            BigDecimal currentCompareGrams = co2Grams;
            if ("ALL_TIME".equals(w.normalizedPeriod())) {
                // Compare last 30 days vs preceding 30 days
                Instant last30From = LocalDate.now(VN_ZONE).minusDays(29).atStartOfDay(VN_ZONE).toInstant();
                currentCompareGrams = queryCo2GramsInRange(last30From, Instant.now());
            }
            BigDecimal prevCo2Grams = queryCo2GramsInRange(w.prevFromInst(), w.prevToInst());
            double co2Growth = PersonalReportService.computeGrowthPercent(currentCompareGrams, prevCo2Grams);
            return buildOverviewDto(w, co2Grams, co2Kg, co2Tons, co2Growth, completedTrips, totalRequested, matchRate, avgMatchSec, gmvVnd, pccTotal, ptsTotal);
        }

        return buildOverviewDto(w, co2Grams, co2Kg, co2Tons, 0.0, completedTrips, totalRequested, matchRate, avgMatchSec, gmvVnd, pccTotal, ptsTotal);
    }

    private AnalyticsDtos.AdminExecutiveOverviewDto buildOverviewDto(
            DateWindow w, BigDecimal co2Grams, BigDecimal co2Kg, BigDecimal co2Tons, double co2Growth,
            long completedTrips, long totalRequested, double matchRate, double avgMatchSec,
            BigDecimal gmvVnd, BigDecimal pccTotal, long ptsTotal) {

        BigDecimal gridFactor = resolveActiveGridFactor();
        BigDecimal ledHourlyGrams = gridFactor.multiply(LED_KW_PER_HOUR);
        BigDecimal treeDays = co2Grams.divide(GRAMS_PER_TREE_DAY, 2, RoundingMode.HALF_UP);
        BigDecimal ledHours = ledHourlyGrams.compareTo(BigDecimal.ZERO) > 0
                ? co2Grams.divide(ledHourlyGrams, 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;

        long onlineMotorbikes = countRedisGeo("ELECTRIC_MOTORBIKE");
        long onlineCars4 = countRedisGeo("ELECTRIC_CAR_4SEAT");
        long onlineCars7 = countRedisGeo("ELECTRIC_CAR_7SEAT");
        long onlineTotal = onlineMotorbikes + onlineCars4 + onlineCars7;

        // Also check DB active shifts as fallback when Redis geo is empty
        if (onlineTotal == 0) {
            Map<String, Object> shiftMap = jdbcTemplate.queryForMap("""
                    SELECT
                        COUNT(CASE WHEN v.vehicle_type = 'ELECTRIC_MOTORBIKE' THEN 1 END) AS mb,
                        COUNT(CASE WHEN v.vehicle_type = 'ELECTRIC_CAR_4SEAT' THEN 1 END) AS c4,
                        COUNT(CASE WHEN v.vehicle_type = 'ELECTRIC_CAR_7SEAT' THEN 1 END) AS c7
                    FROM driver_profiles dp
                    LEFT JOIN vehicles v ON v.driver_id = dp.id
                    WHERE dp.is_active_shift = TRUE
                    """);
            onlineMotorbikes = ((Number) shiftMap.get("mb")).longValue();
            onlineCars4 = ((Number) shiftMap.get("c4")).longValue();
            onlineCars7 = ((Number) shiftMap.get("c7")).longValue();
            onlineTotal = onlineMotorbikes + onlineCars4 + onlineCars7;
        }

        Long regVehicles = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM vehicles", Long.class);
        Long approvedDrivers = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM driver_profiles WHERE kyc_status = 'APPROVED'", Long.class);
        Long pendingDrivers = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM driver_profiles WHERE kyc_status = 'PENDING'", Long.class);

        return new AnalyticsDtos.AdminExecutiveOverviewDto(
                w.normalizedPeriod(),
                w.label(),
                co2Kg,
                co2Tons,
                co2Growth,
                treeDays,
                ledHours,
                completedTrips,
                totalRequested,
                matchRate,
                avgMatchSec,
                onlineTotal,
                onlineMotorbikes,
                onlineCars4,
                onlineCars7,
                regVehicles != null ? regVehicles : 0L,
                approvedDrivers != null ? approvedDrivers : 0L,
                pendingDrivers != null ? pendingDrivers : 0L,
                gmvVnd,
                pccTotal,
                ptsTotal,
                gridFactor,
                "Công văn 11232/BNNMT-BĐKH (Hệ số lưới điện VN 2024)"
        );
    }

    @Transactional(readOnly = true)
    public List<AnalyticsDtos.AdminCarbonTrendPointDto> getCarbonTrend(String period) {
        String p = (period == null || period.isBlank() || "ALL_TIME".equalsIgnoreCase(period)) ? "MONTHLY" : period.trim().toUpperCase();
        DateWindow w = resolveWindow(p);

        Map<String, AnalyticsDtos.AdminCarbonTrendPointDto> buckets = new LinkedHashMap<>();
        if (w.groupByMonth()) {
            LocalDate yearStart = LocalDate.now(VN_ZONE).withDayOfYear(1);
            for (int m = 1; m <= 12; m++) {
                String key = yearStart.withMonth(m).format(MONTH_KEY_FMT);
                buckets.put(key, new AnalyticsDtos.AdminCarbonTrendPointDto("T" + m, key, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0L, BigDecimal.ZERO));
            }
            String sql = """
                    SELECT TO_CHAR(COALESCE(t.completed_at, t.requested_at) AT TIME ZONE 'Asia/Ho_Chi_Minh', 'YYYY-MM') AS k,
                           COALESCE(SUM(COALESCE(r.baseline_gasoline_co2_grams, 0)), 0) / 1000.0 AS base_kg,
                           COALESCE(SUM(COALESCE(r.ev_emitted_co2_grams, 0)), 0) / 1000.0 AS ev_kg,
                           COALESCE(SUM(COALESCE(r.co2_saved_grams, t.co2_saved_grams, 0)), 0) / 1000.0 AS saved_kg,
                           COUNT(t.id) AS trips_cnt,
                           COALESCE(SUM(COALESCE(t.fare_amount, 0)), 0) AS rev_vnd
                    FROM trips t
                    LEFT JOIN trip_impact_receipts r ON r.trip_id = t.id
                    WHERE t.status = 'COMPLETED'
                      AND COALESCE(t.completed_at, t.requested_at) >= ?
                      AND COALESCE(t.completed_at, t.requested_at) < ?
                    GROUP BY k
                    ORDER BY k ASC
                    """;
            jdbcTemplate.query(sql, rs -> {
                String key = rs.getString("k");
                if (buckets.containsKey(key)) {
                    AnalyticsDtos.AdminCarbonTrendPointDto old = buckets.get(key);
                    buckets.put(key, new AnalyticsDtos.AdminCarbonTrendPointDto(
                            old.label(), key,
                            toBd(rs.getObject("base_kg")).setScale(3, RoundingMode.HALF_UP),
                            toBd(rs.getObject("ev_kg")).setScale(3, RoundingMode.HALF_UP),
                            toBd(rs.getObject("saved_kg")).setScale(3, RoundingMode.HALF_UP),
                            rs.getLong("trips_cnt"),
                            toBd(rs.getObject("rev_vnd")).setScale(0, RoundingMode.HALF_UP)
                    ));
                }
            }, Timestamp.from(w.fromInst()), Timestamp.from(w.toInst()));
        } else {
            LocalDate cur = w.fromDate();
            while (!cur.isAfter(w.toDateInclusive())) {
                String key = cur.format(DAY_KEY_FMT);
                buckets.put(key, new AnalyticsDtos.AdminCarbonTrendPointDto(cur.format(DAY_LABEL_FMT), key, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0L, BigDecimal.ZERO));
                cur = cur.plusDays(1);
            }
            String sql = """
                    SELECT TO_CHAR(COALESCE(t.completed_at, t.requested_at) AT TIME ZONE 'Asia/Ho_Chi_Minh', 'YYYY-MM-DD') AS k,
                           COALESCE(SUM(COALESCE(r.baseline_gasoline_co2_grams, 0)), 0) / 1000.0 AS base_kg,
                           COALESCE(SUM(COALESCE(r.ev_emitted_co2_grams, 0)), 0) / 1000.0 AS ev_kg,
                           COALESCE(SUM(COALESCE(r.co2_saved_grams, t.co2_saved_grams, 0)), 0) / 1000.0 AS saved_kg,
                           COUNT(t.id) AS trips_cnt,
                           COALESCE(SUM(COALESCE(t.fare_amount, 0)), 0) AS rev_vnd
                    FROM trips t
                    LEFT JOIN trip_impact_receipts r ON r.trip_id = t.id
                    WHERE t.status = 'COMPLETED'
                      AND COALESCE(t.completed_at, t.requested_at) >= ?
                      AND COALESCE(t.completed_at, t.requested_at) < ?
                    GROUP BY k
                    ORDER BY k ASC
                    """;
            jdbcTemplate.query(sql, rs -> {
                String key = rs.getString("k");
                if (buckets.containsKey(key)) {
                    AnalyticsDtos.AdminCarbonTrendPointDto old = buckets.get(key);
                    buckets.put(key, new AnalyticsDtos.AdminCarbonTrendPointDto(
                            old.label(), key,
                            toBd(rs.getObject("base_kg")).setScale(3, RoundingMode.HALF_UP),
                            toBd(rs.getObject("ev_kg")).setScale(3, RoundingMode.HALF_UP),
                            toBd(rs.getObject("saved_kg")).setScale(3, RoundingMode.HALF_UP),
                            rs.getLong("trips_cnt"),
                            toBd(rs.getObject("rev_vnd")).setScale(0, RoundingMode.HALF_UP)
                    ));
                }
            }, Timestamp.from(w.fromInst()), Timestamp.from(w.toInst()));
        }

        return new ArrayList<>(buckets.values());
    }

    @Transactional(readOnly = true)
    public List<AnalyticsDtos.FleetDistributionItemDto> getFleetDistribution(String period) {
        DateWindow w = resolveWindow(period);
        Timestamp fromTs = w.fromInst() != null ? Timestamp.from(w.fromInst()) : null;
        Timestamp toTs = w.toInst() != null ? Timestamp.from(w.toInst()) : null;

        Map<String, Long> regCountMap = new HashMap<>();
        jdbcTemplate.query("SELECT vehicle_type, COUNT(*) AS cnt FROM vehicles GROUP BY vehicle_type", rs -> {
            regCountMap.put(rs.getString("vehicle_type"), rs.getLong("cnt"));
        });

        Map<String, Long> tripCountMap = new HashMap<>();
        Map<String, BigDecimal> distMap = new HashMap<>();
        Map<String, BigDecimal> co2KgMap = new HashMap<>();

        String tripSql = """
                SELECT t.vehicle_type,
                       COUNT(t.id) AS trips_cnt,
                       COALESCE(SUM(COALESCE(t.actual_distance_m, t.estimated_distance_m, 0)), 0) / 1000.0 AS dist_km,
                       COALESCE(SUM(COALESCE(r.co2_saved_grams, t.co2_saved_grams, 0)), 0) / 1000.0 AS co2_kg
                FROM trips t
                LEFT JOIN trip_impact_receipts r ON r.trip_id = t.id
                WHERE t.status = 'COMPLETED'
                  AND (?::timestamptz IS NULL OR COALESCE(t.completed_at, t.requested_at) >= ?::timestamptz)
                  AND (?::timestamptz IS NULL OR COALESCE(t.completed_at, t.requested_at) < ?::timestamptz)
                GROUP BY t.vehicle_type
                """;
        jdbcTemplate.query(tripSql, rs -> {
            String vt = rs.getString("vehicle_type");
            tripCountMap.put(vt, rs.getLong("trips_cnt"));
            distMap.put(vt, toBd(rs.getObject("dist_km")));
            co2KgMap.put(vt, toBd(rs.getObject("co2_kg")));
        }, fromTs, fromTs, toTs, toTs);

        long totalCompleted = tripCountMap.values().stream().mapToLong(Long::longValue).sum();
        List<String> categories = List.of("ELECTRIC_MOTORBIKE", "ELECTRIC_CAR_4SEAT", "ELECTRIC_CAR_7SEAT");
        List<AnalyticsDtos.FleetDistributionItemDto> items = new ArrayList<>();

        for (String vt : categories) {
            long completed = tripCountMap.getOrDefault(vt, 0L);
            double share = totalCompleted > 0 ? Math.round((completed * 1000.0) / totalCompleted) / 10.0 : 0.0;
            BigDecimal netSavingPerKm = resolveNetSavingPerKm(vt);
            items.add(new AnalyticsDtos.FleetDistributionItemDto(
                    vt,
                    PersonalReportService.vehicleLabel(vt),
                    regCountMap.getOrDefault(vt, 0L),
                    countRedisGeo(vt),
                    completed,
                    distMap.getOrDefault(vt, BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP),
                    co2KgMap.getOrDefault(vt, BigDecimal.ZERO).setScale(3, RoundingMode.HALF_UP),
                    netSavingPerKm,
                    share
            ));
        }

        return items;
    }

    @Transactional(readOnly = true)
    public List<AnalyticsDtos.DistrictCarbonStatDto> getDistrictBreakdown(String period) {
        DateWindow w = resolveWindow(period);
        Timestamp fromTs = w.fromInst() != null ? Timestamp.from(w.fromInst()) : null;
        Timestamp toTs = w.toInst() != null ? Timestamp.from(w.toInst()) : null;

        String sql = """
                SELECT t.pickup_address,
                       COALESCE(t.actual_distance_m, t.estimated_distance_m, 0) / 1000.0 AS dist_km,
                       COALESCE(r.co2_saved_grams, t.co2_saved_grams, 0) / 1000.0 AS co2_kg
                FROM trips t
                LEFT JOIN trip_impact_receipts r ON r.trip_id = t.id
                WHERE t.status = 'COMPLETED'
                  AND (?::timestamptz IS NULL OR COALESCE(t.completed_at, t.requested_at) >= ?::timestamptz)
                  AND (?::timestamptz IS NULL OR COALESCE(t.completed_at, t.requested_at) < ?::timestamptz)
                """;

        Map<String, DistrictAccumulator> accMap = new LinkedHashMap<>();
        long[] totalTripsHolder = {0L};

        jdbcTemplate.query(sql, rs -> {
            String addr = rs.getString("pickup_address");
            BigDecimal distKm = toBd(rs.getObject("dist_km"));
            BigDecimal co2Kg = toBd(rs.getObject("co2_kg"));
            DistrictRef ref = matchDistrict(addr);
            accMap.computeIfAbsent(ref.name(), k -> new DistrictAccumulator(ref.name(), ref.lat(), ref.lng()))
                    .add(distKm, co2Kg);
            totalTripsHolder[0]++;
        }, fromTs, fromTs, toTs, toTs);

        long totalTrips = totalTripsHolder[0];
        return accMap.values().stream()
                .sorted(Comparator.comparing(DistrictAccumulator::co2Kg).reversed())
                .map(a -> new AnalyticsDtos.DistrictCarbonStatDto(
                        a.name,
                        a.lat,
                        a.lng,
                        a.trips,
                        a.distanceKm.setScale(2, RoundingMode.HALF_UP),
                        a.co2Kg.setScale(3, RoundingMode.HALF_UP),
                        totalTrips > 0 ? Math.round((a.trips * 1000.0) / totalTrips) / 10.0 : 0.0
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public String generateEsgCsvExport(String period) {
        AnalyticsDtos.AdminExecutiveOverviewDto overview = getExecutiveOverview(period);
        List<AnalyticsDtos.FleetDistributionItemDto> fleet = getFleetDistribution(period);
        List<AnalyticsDtos.DistrictCarbonStatDto> districts = getDistrictBreakdown(period);

        StringBuilder sb = new StringBuilder();
        sb.append('\uFEFF'); // UTF-8 BOM for Excel Vietnamese compatibility
        sb.append("GREEN MOBILITY - BAO CAO KIEM KE PHAT THAI ESG (SCOPE 3)\n");
        sb.append("Ky bao cao,").append(csvEscape(overview.periodLabel())).append('\n');
        sb.append("He so luoi dien VN (gCO2/kWh),").append(overview.activeGridEmissionFactorGco2Kwh()).append('\n');
        sb.append("Can cu phap ly,").append(csvEscape(overview.emissionFactorReference())).append('\n');
        sb.append("Tong CO2 cat giam (kg),").append(overview.totalCo2SavedKg()).append('\n');
        sb.append("Tong CO2 cat giam (tan),").append(overview.totalCo2SavedTons()).append('\n');
        sb.append("Tuong duong ngay cay xanh,").append(overview.treeAbsorptionDaysEquiv()).append('\n');
        sb.append("Tuong duong gio den LED 10W,").append(overview.ledBulbHoursEquiv()).append('\n');
        sb.append("Tong chuyen xe xanh hoan thanh,").append(overview.totalCompletedTrips()).append('\n');
        sb.append("Ty le ghep cuoc (%),").append(overview.matchRatePercent()).append('\n');
        sb.append("Tong doanh thu GMV (VND),").append(overview.totalGmvVnd()).append('\n');
        sb.append("Tong tin chi Carbon PCC phat hanh,").append(overview.totalPccIssued()).append("\n\n");

        sb.append("PHAN BO THEO LOAI PHUONG TIEN\n");
        sb.append("Loai xe,So xe dang ky,Chuyen hoan thanh,Quang duong (km),CO2 giam (kg),He so giam (g/km),Ty trong (%)\n");
        for (AnalyticsDtos.FleetDistributionItemDto f : fleet) {
            sb.append(csvEscape(f.label())).append(',')
                    .append(f.registeredVehicles()).append(',')
                    .append(f.completedTrips()).append(',')
                    .append(f.totalDistanceKm()).append(',')
                    .append(f.co2SavedKg()).append(',')
                    .append(f.netCo2SavingPerKm()).append(',')
                    .append(f.tripSharePercent()).append('\n');
        }

        sb.append("\nPHAN BO THEO KHU VUC TP.HCM\n");
        sb.append("Khu vuc,So chuyen,Quang duong (km),CO2 giam (kg),Ty trong (%)\n");
        for (AnalyticsDtos.DistrictCarbonStatDto d : districts) {
            sb.append(csvEscape(d.district())).append(',')
                    .append(d.tripsCount()).append(',')
                    .append(d.totalDistanceKm()).append(',')
                    .append(d.co2SavedKg()).append(',')
                    .append(d.sharePercent()).append('\n');
        }
        return sb.toString();
    }

    private BigDecimal queryCo2GramsInRange(Instant fromInst, Instant toInst) {
        String sql = """
                SELECT COALESCE(SUM(COALESCE(r.co2_saved_grams, t.co2_saved_grams, 0)), 0)
                FROM trips t
                LEFT JOIN trip_impact_receipts r ON r.trip_id = t.id
                WHERE t.status = 'COMPLETED'
                  AND COALESCE(t.completed_at, t.requested_at) >= ?
                  AND COALESCE(t.completed_at, t.requested_at) < ?
                """;
        BigDecimal res = jdbcTemplate.queryForObject(sql, BigDecimal.class, Timestamp.from(fromInst), Timestamp.from(toInst));
        return res != null ? res : BigDecimal.ZERO;
    }

    private long countRedisGeo(String vehicleType) {
        if (redisTemplate == null) return 0L;
        try {
            Long cnt = redisTemplate.opsForZSet().zCard(GEO_PREFIX + vehicleType);
            return cnt != null ? cnt : 0L;
        } catch (Exception ignored) {
            return 0L;
        }
    }

    private BigDecimal resolveActiveGridFactor() {
        try {
            CarbonModuleApi.EmissionFactorSnapshot snap =
                    carbonModuleApi.getActiveFactor("ELECTRIC_MOTORBIKE", LocalDate.now(VN_ZONE));
            if (snap != null && snap.gridEmissionFactorGco2Kwh() != null) {
                return snap.gridEmissionFactorGco2Kwh();
            }
        } catch (Exception ignored) {}
        return new BigDecimal("618.70");
    }

    private BigDecimal resolveNetSavingPerKm(String vehicleType) {
        try {
            CarbonModuleApi.EmissionFactorSnapshot snap =
                    carbonModuleApi.getActiveFactor(vehicleType, LocalDate.now(VN_ZONE));
            if (snap != null && snap.netCo2SavingPerKm() != null) {
                return snap.netCo2SavingPerKm();
            }
        } catch (Exception ignored) {}
        return switch (vehicleType) {
            case "ELECTRIC_CAR_7SEAT" -> new BigDecimal("98.63");
            case "ELECTRIC_CAR_4SEAT" -> new BigDecimal("68.48");
            default -> new BigDecimal("48.70");
        };
    }

    private DistrictRef matchDistrict(String address) {
        if (address != null && !address.isBlank()) {
            String lower = address.toLowerCase(Locale.ROOT);
            for (DistrictRef ref : HCMC_DISTRICTS) {
                for (String kw : ref.keywords()) {
                    if (lower.contains(kw)) {
                        return ref;
                    }
                }
            }
        }
        return new DistrictRef("Khu vực khác (TP.HCM)", List.of(), 10.7769, 106.7009);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getCarbonHeatmapGeoJson(String period) {
        DateWindow w = resolveWindow(period);
        StringBuilder sql = new StringBuilder("""
                SELECT
                    ST_Y(ST_SnapToGrid(pickup_geom, 0.005)) AS lat,
                    ST_X(ST_SnapToGrid(pickup_geom, 0.005)) AS lng,
                    COUNT(*) AS trip_count,
                    COALESCE(SUM(co2_saved_grams), 0) AS co2_grams
                FROM trips
                WHERE status = 'COMPLETED'
                  AND pickup_geom IS NOT NULL
                """);
        List<Object> params = new ArrayList<>();
        if (w.fromInst() != null) {
            sql.append(" AND completed_at >= ?");
            params.add(Timestamp.from(w.fromInst()));
        }
        if (w.toInst() != null) {
            sql.append(" AND completed_at < ?");
            params.add(Timestamp.from(w.toInst()));
        }
        sql.append(" GROUP BY ST_SnapToGrid(pickup_geom, 0.005) ORDER BY co2_grams DESC LIMIT 500");

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), params.toArray());
        double maxCo2 = rows.stream()
                .mapToDouble(r -> toBd(r.get("co2_grams")).doubleValue())
                .max().orElse(1.0);
        if (maxCo2 <= 0) maxCo2 = 1.0;

        List<Map<String, Object>> features = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            double lat = toBd(row.get("lat")).doubleValue();
            double lng = toBd(row.get("lng")).doubleValue();
            long count = row.get("trip_count") instanceof Number n ? n.longValue() : 0L;
            double co2 = toBd(row.get("co2_grams")).doubleValue();
            double weight = Math.max(0.1, Math.min(1.0, co2 / maxCo2));

            Map<String, Object> props = new LinkedHashMap<>();
            props.put("tripCount", count);
            props.put("co2Grams", BigDecimal.valueOf(co2).setScale(2, RoundingMode.HALF_UP));
            props.put("weight", BigDecimal.valueOf(weight).setScale(4, RoundingMode.HALF_UP));

            features.add(Map.of(
                    "type", "Feature",
                    "geometry", Map.of("type", "Point", "coordinates", List.of(lng, lat)),
                    "properties", props
            ));
        }

        Map<String, Object> geoJson = new LinkedHashMap<>();
        geoJson.put("type", "FeatureCollection");
        geoJson.put("period", w.normalizedPeriod());
        geoJson.put("features", features);
        return geoJson;
    }

    private String csvEscape(String value) {
        if (value == null) return "";
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    private BigDecimal toBd(Object val) {
        if (val == null) return BigDecimal.ZERO;
        if (val instanceof BigDecimal bd) return bd;
        if (val instanceof Number n) return BigDecimal.valueOf(n.doubleValue());
        return new BigDecimal(val.toString());
    }

    private static final class DistrictAccumulator {
        final String name;
        final double lat;
        final double lng;
        long trips = 0L;
        BigDecimal distanceKm = BigDecimal.ZERO;
        BigDecimal co2Kg = BigDecimal.ZERO;

        DistrictAccumulator(String name, double lat, double lng) {
            this.name = name;
            this.lat = lat;
            this.lng = lng;
        }

        void add(BigDecimal distKm, BigDecimal co2) {
            this.trips++;
            this.distanceKm = this.distanceKm.add(distKm);
            this.co2Kg = this.co2Kg.add(co2);
        }

        BigDecimal co2Kg() {
            return co2Kg;
        }
    }
}
