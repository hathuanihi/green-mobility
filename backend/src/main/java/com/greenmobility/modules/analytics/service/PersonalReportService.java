package com.greenmobility.modules.analytics.service;

import com.greenmobility.modules.analytics.dto.AnalyticsDtos;
import com.greenmobility.modules.carbon.api.CarbonModuleApi;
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
public class PersonalReportService {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final BigDecimal GRAMS_PER_TREE_DAY = new BigDecimal("60.0");
    private static final BigDecimal GRAMS_PER_PHONE_CHARGE = new BigDecimal("8.22");
    private static final BigDecimal LED_KW_PER_HOUR = new BigDecimal("0.01");

    private static final DateTimeFormatter DAY_KEY_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DAY_LABEL_FMT = DateTimeFormatter.ofPattern("dd/MM");
    private static final DateTimeFormatter MONTH_KEY_FMT = DateTimeFormatter.ofPattern("yyyy-MM");

    private final JdbcTemplate jdbcTemplate;
    private final CarbonModuleApi carbonModuleApi;

    public PersonalReportService(JdbcTemplate jdbcTemplate, CarbonModuleApi carbonModuleApi) {
        this.jdbcTemplate = jdbcTemplate;
        this.carbonModuleApi = carbonModuleApi;
    }

    @Transactional(readOnly = true)
    public AnalyticsDtos.PersonalReportDto getPersonalReport(UUID userId, String role, String period) {
        String normalizedPeriod = normalizePeriod(period);
        boolean isDriver = role != null && role.toUpperCase().contains("DRIVER");
        LocalDate today = LocalDate.now(VN_ZONE);

        LocalDate fromDate;
        LocalDate toDateExclusive;
        LocalDate prevFromDate;
        LocalDate prevToDateExclusive;
        String periodLabel;
        boolean groupByMonth = false;

        switch (normalizedPeriod) {
            case "YEARLY" -> {
                fromDate = today.withDayOfYear(1);
                toDateExclusive = fromDate.plusYears(1);
                prevFromDate = fromDate.minusYears(1);
                prevToDateExclusive = fromDate;
                periodLabel = "Năm " + today.getYear();
                groupByMonth = true;
            }
            case "MONTHLY" -> {
                fromDate = today.withDayOfMonth(1);
                toDateExclusive = fromDate.plusMonths(1);
                prevFromDate = fromDate.minusMonths(1);
                prevToDateExclusive = fromDate;
                periodLabel = String.format("Tháng %02d/%04d", today.getMonthValue(), today.getYear());
            }
            default -> {
                fromDate = today.minusDays(6);
                toDateExclusive = today.plusDays(1);
                prevFromDate = fromDate.minusDays(7);
                prevToDateExclusive = fromDate;
                periodLabel = "7 ngày gần nhất";
            }
        }

        Instant fromInst = fromDate.atStartOfDay(VN_ZONE).toInstant();
        Instant toInst = toDateExclusive.atStartOfDay(VN_ZONE).toInstant();
        Instant prevFromInst = prevFromDate.atStartOfDay(VN_ZONE).toInstant();
        Instant prevToInst = prevToDateExclusive.atStartOfDay(VN_ZONE).toInstant();

        PeriodSummary current = queryPeriodSummary(userId, isDriver, fromInst, toInst);
        PeriodSummary previous = queryPeriodSummary(userId, isDriver, prevFromInst, prevToInst);

        List<AnalyticsDtos.TimeSeriesPointDto> timeSeries = groupByMonth
                ? queryMonthlyTimeSeries(userId, isDriver, fromDate, fromInst, toInst)
                : queryDailyTimeSeries(userId, isDriver, fromDate, today.isBefore(toDateExclusive.minusDays(1)) ? today : toDateExclusive.minusDays(1), fromInst, toInst);

        List<AnalyticsDtos.VehicleBreakdownDto> breakdown = queryVehicleBreakdown(userId, isDriver, fromInst, toInst, current.totalTrips());

        BigDecimal gridFactor = resolveActiveGridFactor();
        BigDecimal ledHourlyGrams = gridFactor.multiply(LED_KW_PER_HOUR);
        BigDecimal co2Grams = current.co2SavedGrams().setScale(2, RoundingMode.HALF_UP);
        BigDecimal co2Kg = co2Grams.divide(BigDecimal.valueOf(1000), 3, RoundingMode.HALF_UP);
        BigDecimal treeDays = co2Grams.divide(GRAMS_PER_TREE_DAY, 2, RoundingMode.HALF_UP);
        BigDecimal ledHours = ledHourlyGrams.compareTo(BigDecimal.ZERO) > 0
                ? co2Grams.divide(ledHourlyGrams, 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;
        BigDecimal phoneCharges = co2Grams.divide(GRAMS_PER_PHONE_CHARGE, 1, RoundingMode.HALF_UP);

        double co2Growth = computeGrowthPercent(current.co2SavedGrams(), previous.co2SavedGrams());
        double tripsGrowth = computeGrowthPercent(BigDecimal.valueOf(current.totalTrips()), BigDecimal.valueOf(previous.totalTrips()));

        return new AnalyticsDtos.PersonalReportDto(
                normalizedPeriod,
                periodLabel,
                isDriver ? "ROLE_DRIVER" : "ROLE_CUSTOMER",
                fromDate,
                toDateExclusive.minusDays(1),
                current.totalTrips(),
                current.distanceKm().setScale(2, RoundingMode.HALF_UP),
                co2Grams,
                co2Kg,
                current.baselineGrams().setScale(2, RoundingMode.HALF_UP),
                current.evGrams().setScale(2, RoundingMode.HALF_UP),
                treeDays,
                ledHours,
                phoneCharges,
                current.pccEarned().setScale(4, RoundingMode.HALF_UP),
                current.ecoPointsEarned(),
                current.fareVnd().setScale(0, RoundingMode.HALF_UP),
                previous.co2SavedGrams().setScale(2, RoundingMode.HALF_UP),
                co2Growth,
                tripsGrowth,
                timeSeries,
                breakdown
        );
    }

    private PeriodSummary queryPeriodSummary(UUID userId, boolean isDriver, Instant fromInst, Instant toInst) {
        String sql = isDriver
                ? """
                  SELECT COUNT(t.id) AS trips_cnt,
                         COALESCE(SUM(COALESCE(t.actual_distance_m, t.estimated_distance_m, 0)), 0) / 1000.0 AS dist_km,
                         COALESCE(SUM(COALESCE(r.co2_saved_grams, t.co2_saved_grams, 0)), 0) AS co2_g,
                         COALESCE(SUM(COALESCE(r.baseline_gasoline_co2_grams, 0)), 0) AS base_g,
                         COALESCE(SUM(COALESCE(r.ev_emitted_co2_grams, 0)), 0) AS ev_g,
                         COALESCE(SUM(COALESCE(a.driver_pcc, t.carbon_credits_earned * 0.3, 0)), 0) AS pcc,
                         COALESCE(SUM(COALESCE(a.driver_points, 0)), 0) AS pts,
                         COALESCE(SUM(COALESCE(t.fare_amount, 0)), 0) AS fare_vnd
                  FROM trips t
                  JOIN driver_profiles dp ON dp.id = t.driver_id
                  LEFT JOIN trip_impact_receipts r ON r.trip_id = t.id
                  LEFT JOIN trip_incentive_awards a ON a.trip_id = t.id AND a.status = 'CREDITED'
                  WHERE dp.user_id = ?
                    AND t.status = 'COMPLETED'
                    AND COALESCE(t.completed_at, t.requested_at) >= ?
                    AND COALESCE(t.completed_at, t.requested_at) < ?
                  """
                : """
                  SELECT COUNT(t.id) AS trips_cnt,
                         COALESCE(SUM(COALESCE(t.actual_distance_m, t.estimated_distance_m, 0)), 0) / 1000.0 AS dist_km,
                         COALESCE(SUM(COALESCE(r.co2_saved_grams, t.co2_saved_grams, 0)), 0) AS co2_g,
                         COALESCE(SUM(COALESCE(r.baseline_gasoline_co2_grams, 0)), 0) AS base_g,
                         COALESCE(SUM(COALESCE(r.ev_emitted_co2_grams, 0)), 0) AS ev_g,
                         COALESCE(SUM(COALESCE(a.customer_pcc, t.carbon_credits_earned, 0)), 0) AS pcc,
                         COALESCE(SUM(COALESCE(a.customer_points, t.loyalty_points_earned, 0)), 0) AS pts,
                         COALESCE(SUM(COALESCE(t.final_amount, t.fare_amount, 0)), 0) AS fare_vnd
                  FROM trips t
                  LEFT JOIN trip_impact_receipts r ON r.trip_id = t.id
                  LEFT JOIN trip_incentive_awards a ON a.trip_id = t.id AND a.status = 'CREDITED'
                  WHERE t.customer_id = ?
                    AND t.status = 'COMPLETED'
                    AND COALESCE(t.completed_at, t.requested_at) >= ?
                    AND COALESCE(t.completed_at, t.requested_at) < ?
                  """;

        Map<String, Object> m = jdbcTemplate.queryForMap(sql, userId, Timestamp.from(fromInst), Timestamp.from(toInst));
        return new PeriodSummary(
                ((Number) m.get("trips_cnt")).longValue(),
                toBd(m.get("dist_km")),
                toBd(m.get("co2_g")),
                toBd(m.get("base_g")),
                toBd(m.get("ev_g")),
                toBd(m.get("pcc")),
                ((Number) m.get("pts")).longValue(),
                toBd(m.get("fare_vnd"))
        );
    }

    private List<AnalyticsDtos.TimeSeriesPointDto> queryDailyTimeSeries(UUID userId, boolean isDriver,
                                                                        LocalDate startDate, LocalDate endDateInclusive,
                                                                        Instant fromInst, Instant toInst) {
        Map<String, AnalyticsDtos.TimeSeriesPointDto> buckets = new LinkedHashMap<>();
        LocalDate cur = startDate;
        while (!cur.isAfter(endDateInclusive)) {
            String key = cur.format(DAY_KEY_FMT);
            buckets.put(key, new AnalyticsDtos.TimeSeriesPointDto(
                    cur.format(DAY_LABEL_FMT), key, 0L, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));
            cur = cur.plusDays(1);
        }

        String sql = isDriver
                ? """
                  SELECT TO_CHAR(COALESCE(t.completed_at, t.requested_at) AT TIME ZONE 'Asia/Ho_Chi_Minh', 'YYYY-MM-DD') AS day_key,
                         COUNT(t.id) AS trips_cnt,
                         COALESCE(SUM(COALESCE(t.actual_distance_m, t.estimated_distance_m, 0)), 0) / 1000.0 AS dist_km,
                         COALESCE(SUM(COALESCE(r.co2_saved_grams, t.co2_saved_grams, 0)), 0) AS co2_g,
                         COALESCE(SUM(COALESCE(r.baseline_gasoline_co2_grams, 0)), 0) AS base_g,
                         COALESCE(SUM(COALESCE(r.ev_emitted_co2_grams, 0)), 0) AS ev_g
                  FROM trips t
                  JOIN driver_profiles dp ON dp.id = t.driver_id
                  LEFT JOIN trip_impact_receipts r ON r.trip_id = t.id
                  WHERE dp.user_id = ?
                    AND t.status = 'COMPLETED'
                    AND COALESCE(t.completed_at, t.requested_at) >= ?
                    AND COALESCE(t.completed_at, t.requested_at) < ?
                  GROUP BY day_key
                  ORDER BY day_key ASC
                  """
                : """
                  SELECT TO_CHAR(COALESCE(t.completed_at, t.requested_at) AT TIME ZONE 'Asia/Ho_Chi_Minh', 'YYYY-MM-DD') AS day_key,
                         COUNT(t.id) AS trips_cnt,
                         COALESCE(SUM(COALESCE(t.actual_distance_m, t.estimated_distance_m, 0)), 0) / 1000.0 AS dist_km,
                         COALESCE(SUM(COALESCE(r.co2_saved_grams, t.co2_saved_grams, 0)), 0) AS co2_g,
                         COALESCE(SUM(COALESCE(r.baseline_gasoline_co2_grams, 0)), 0) AS base_g,
                         COALESCE(SUM(COALESCE(r.ev_emitted_co2_grams, 0)), 0) AS ev_g
                  FROM trips t
                  LEFT JOIN trip_impact_receipts r ON r.trip_id = t.id
                  WHERE t.customer_id = ?
                    AND t.status = 'COMPLETED'
                    AND COALESCE(t.completed_at, t.requested_at) >= ?
                    AND COALESCE(t.completed_at, t.requested_at) < ?
                  GROUP BY day_key
                  ORDER BY day_key ASC
                  """;

        jdbcTemplate.query(sql, rs -> {
            String key = rs.getString("day_key");
            if (buckets.containsKey(key)) {
                AnalyticsDtos.TimeSeriesPointDto existing = buckets.get(key);
                buckets.put(key, new AnalyticsDtos.TimeSeriesPointDto(
                        existing.label(),
                        key,
                        rs.getLong("trips_cnt"),
                        toBd(rs.getObject("dist_km")).setScale(2, RoundingMode.HALF_UP),
                        toBd(rs.getObject("co2_g")).setScale(2, RoundingMode.HALF_UP),
                        toBd(rs.getObject("base_g")).setScale(2, RoundingMode.HALF_UP),
                        toBd(rs.getObject("ev_g")).setScale(2, RoundingMode.HALF_UP)
                ));
            }
        }, userId, Timestamp.from(fromInst), Timestamp.from(toInst));

        return new ArrayList<>(buckets.values());
    }

    private List<AnalyticsDtos.TimeSeriesPointDto> queryMonthlyTimeSeries(UUID userId, boolean isDriver,
                                                                          LocalDate yearStart,
                                                                          Instant fromInst, Instant toInst) {
        Map<String, AnalyticsDtos.TimeSeriesPointDto> buckets = new LinkedHashMap<>();
        for (int m = 1; m <= 12; m++) {
            LocalDate d = yearStart.withMonth(m);
            String key = d.format(MONTH_KEY_FMT);
            buckets.put(key, new AnalyticsDtos.TimeSeriesPointDto(
                    "T" + m, key, 0L, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));
        }

        String sql = isDriver
                ? """
                  SELECT TO_CHAR(COALESCE(t.completed_at, t.requested_at) AT TIME ZONE 'Asia/Ho_Chi_Minh', 'YYYY-MM') AS m_key,
                         COUNT(t.id) AS trips_cnt,
                         COALESCE(SUM(COALESCE(t.actual_distance_m, t.estimated_distance_m, 0)), 0) / 1000.0 AS dist_km,
                         COALESCE(SUM(COALESCE(r.co2_saved_grams, t.co2_saved_grams, 0)), 0) AS co2_g,
                         COALESCE(SUM(COALESCE(r.baseline_gasoline_co2_grams, 0)), 0) AS base_g,
                         COALESCE(SUM(COALESCE(r.ev_emitted_co2_grams, 0)), 0) AS ev_g
                  FROM trips t
                  JOIN driver_profiles dp ON dp.id = t.driver_id
                  LEFT JOIN trip_impact_receipts r ON r.trip_id = t.id
                  WHERE dp.user_id = ?
                    AND t.status = 'COMPLETED'
                    AND COALESCE(t.completed_at, t.requested_at) >= ?
                    AND COALESCE(t.completed_at, t.requested_at) < ?
                  GROUP BY m_key
                  ORDER BY m_key ASC
                  """
                : """
                  SELECT TO_CHAR(COALESCE(t.completed_at, t.requested_at) AT TIME ZONE 'Asia/Ho_Chi_Minh', 'YYYY-MM') AS m_key,
                         COUNT(t.id) AS trips_cnt,
                         COALESCE(SUM(COALESCE(t.actual_distance_m, t.estimated_distance_m, 0)), 0) / 1000.0 AS dist_km,
                         COALESCE(SUM(COALESCE(r.co2_saved_grams, t.co2_saved_grams, 0)), 0) AS co2_g,
                         COALESCE(SUM(COALESCE(r.baseline_gasoline_co2_grams, 0)), 0) AS base_g,
                         COALESCE(SUM(COALESCE(r.ev_emitted_co2_grams, 0)), 0) AS ev_g
                  FROM trips t
                  LEFT JOIN trip_impact_receipts r ON r.trip_id = t.id
                  WHERE t.customer_id = ?
                    AND t.status = 'COMPLETED'
                    AND COALESCE(t.completed_at, t.requested_at) >= ?
                    AND COALESCE(t.completed_at, t.requested_at) < ?
                  GROUP BY m_key
                  ORDER BY m_key ASC
                  """;

        jdbcTemplate.query(sql, rs -> {
            String key = rs.getString("m_key");
            if (buckets.containsKey(key)) {
                AnalyticsDtos.TimeSeriesPointDto existing = buckets.get(key);
                buckets.put(key, new AnalyticsDtos.TimeSeriesPointDto(
                        existing.label(),
                        key,
                        rs.getLong("trips_cnt"),
                        toBd(rs.getObject("dist_km")).setScale(2, RoundingMode.HALF_UP),
                        toBd(rs.getObject("co2_g")).setScale(2, RoundingMode.HALF_UP),
                        toBd(rs.getObject("base_g")).setScale(2, RoundingMode.HALF_UP),
                        toBd(rs.getObject("ev_g")).setScale(2, RoundingMode.HALF_UP)
                ));
            }
        }, userId, Timestamp.from(fromInst), Timestamp.from(toInst));

        return new ArrayList<>(buckets.values());
    }

    private List<AnalyticsDtos.VehicleBreakdownDto> queryVehicleBreakdown(UUID userId, boolean isDriver,
                                                                          Instant fromInst, Instant toInst, long totalTrips) {
        String sql = isDriver
                ? """
                  SELECT t.vehicle_type,
                         COUNT(t.id) AS trips_cnt,
                         COALESCE(SUM(COALESCE(t.actual_distance_m, t.estimated_distance_m, 0)), 0) / 1000.0 AS dist_km,
                         COALESCE(SUM(COALESCE(r.co2_saved_grams, t.co2_saved_grams, 0)), 0) AS co2_g
                  FROM trips t
                  JOIN driver_profiles dp ON dp.id = t.driver_id
                  LEFT JOIN trip_impact_receipts r ON r.trip_id = t.id
                  WHERE dp.user_id = ?
                    AND t.status = 'COMPLETED'
                    AND COALESCE(t.completed_at, t.requested_at) >= ?
                    AND COALESCE(t.completed_at, t.requested_at) < ?
                  GROUP BY t.vehicle_type
                  ORDER BY co2_g DESC
                  """
                : """
                  SELECT t.vehicle_type,
                         COUNT(t.id) AS trips_cnt,
                         COALESCE(SUM(COALESCE(t.actual_distance_m, t.estimated_distance_m, 0)), 0) / 1000.0 AS dist_km,
                         COALESCE(SUM(COALESCE(r.co2_saved_grams, t.co2_saved_grams, 0)), 0) AS co2_g
                  FROM trips t
                  LEFT JOIN trip_impact_receipts r ON r.trip_id = t.id
                  WHERE t.customer_id = ?
                    AND t.status = 'COMPLETED'
                    AND COALESCE(t.completed_at, t.requested_at) >= ?
                    AND COALESCE(t.completed_at, t.requested_at) < ?
                  GROUP BY t.vehicle_type
                  ORDER BY co2_g DESC
                  """;

        return jdbcTemplate.query(sql, (rs, i) -> {
            String vt = rs.getString("vehicle_type");
            long cnt = rs.getLong("trips_cnt");
            double share = totalTrips > 0 ? Math.round((cnt * 1000.0) / totalTrips) / 10.0 : 0.0;
            return new AnalyticsDtos.VehicleBreakdownDto(
                    vt,
                    vehicleLabel(vt),
                    cnt,
                    toBd(rs.getObject("dist_km")).setScale(2, RoundingMode.HALF_UP),
                    toBd(rs.getObject("co2_g")).setScale(2, RoundingMode.HALF_UP),
                    share
            );
        }, userId, Timestamp.from(fromInst), Timestamp.from(toInst));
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

    public static double computeGrowthPercent(BigDecimal current, BigDecimal previous) {
        if (previous == null || previous.compareTo(BigDecimal.ZERO) <= 0) {
            return (current != null && current.compareTo(BigDecimal.ZERO) > 0) ? 100.0 : 0.0;
        }
        if (current == null) return -100.0;
        BigDecimal pct = current.subtract(previous)
                .multiply(BigDecimal.valueOf(100))
                .divide(previous, 1, RoundingMode.HALF_UP);
        return pct.doubleValue();
    }

    public static String vehicleLabel(String vehicleType) {
        if (vehicleType == null) return "Xe điện";
        return switch (vehicleType.toUpperCase()) {
            case "ELECTRIC_MOTORBIKE", "MOTORBIKE" -> "Xe máy điện";
            case "ELECTRIC_CAR_4SEAT", "CAR_4SEATS" -> "Ô tô điện 4 chỗ";
            case "ELECTRIC_CAR_7SEAT", "CAR_7SEATS" -> "Ô tô điện 7 chỗ";
            default -> vehicleType;
        };
    }

    private String normalizePeriod(String period) {
        if (period == null || period.isBlank()) return "WEEKLY";
        String p = period.trim().toUpperCase();
        if ("MONTHLY".equals(p) || "YEARLY".equals(p)) return p;
        return "WEEKLY";
    }

    private BigDecimal toBd(Object val) {
        if (val == null) return BigDecimal.ZERO;
        if (val instanceof BigDecimal bd) return bd;
        if (val instanceof Number n) return BigDecimal.valueOf(n.doubleValue());
        return new BigDecimal(val.toString());
    }

    private record PeriodSummary(
            long totalTrips,
            BigDecimal distanceKm,
            BigDecimal co2SavedGrams,
            BigDecimal baselineGrams,
            BigDecimal evGrams,
            BigDecimal pccEarned,
            long ecoPointsEarned,
            BigDecimal fareVnd
    ) {}
}
