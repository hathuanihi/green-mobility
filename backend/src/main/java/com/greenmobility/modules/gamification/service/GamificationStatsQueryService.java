package com.greenmobility.modules.gamification.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

@Service
public class GamificationStatsQueryService {

    private final JdbcTemplate jdbcTemplate;

    public GamificationStatsQueryService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public record UserGreenMetrics(
            long totalTrips,
            BigDecimal totalCo2SavedGrams,
            BigDecimal totalDistanceKm,
            long treeRedemptions,
            List<LocalDate> activeDates
    ) {}

    public record LeaderboardAggregateRow(
            UUID userId,
            String role,
            BigDecimal co2SavedGrams,
            long totalTrips
    ) {}

    public UserGreenMetrics getUserMetrics(UUID userId, String role) {
        boolean isDriver = role != null && role.toUpperCase().contains("DRIVER");

        String tripSql = isDriver
                ? """
                  SELECT COUNT(t.id) AS cnt,
                         COALESCE(SUM(COALESCE(r.co2_saved_grams, t.co2_saved_grams, 0)), 0) AS co2_g,
                         COALESCE(SUM(COALESCE(t.actual_distance_m, t.estimated_distance_m, 0)), 0) / 1000.0 AS dist_km
                  FROM trips t
                  JOIN driver_profiles dp ON dp.id = t.driver_id
                  LEFT JOIN trip_impact_receipts r ON r.trip_id = t.id
                  WHERE dp.user_id = ?
                    AND t.status = 'COMPLETED'
                  """
                : """
                  SELECT COUNT(t.id) AS cnt,
                         COALESCE(SUM(COALESCE(r.co2_saved_grams, t.co2_saved_grams, 0)), 0) AS co2_g,
                         COALESCE(SUM(COALESCE(t.actual_distance_m, t.estimated_distance_m, 0)), 0) / 1000.0 AS dist_km
                  FROM trips t
                  LEFT JOIN trip_impact_receipts r ON r.trip_id = t.id
                  WHERE t.customer_id = ?
                    AND t.status = 'COMPLETED'
                  """;

        Map<String, Object> row = jdbcTemplate.queryForMap(tripSql, userId);
        long totalTrips = ((Number) row.get("cnt")).longValue();
        BigDecimal totalCo2 = toBigDecimal(row.get("co2_g"));
        BigDecimal totalDistKm = toBigDecimal(row.get("dist_km"));

        String treeSql = """
                SELECT COUNT(rr.id)
                FROM reward_redemptions rr
                JOIN rewards rw ON rw.id = rr.reward_id
                WHERE rr.user_id = ?
                  AND rw.category = 'TREE_PLANTING'
                  AND rr.status NOT IN ('CANCELLED')
                """;
        Long treeCountObj = jdbcTemplate.queryForObject(treeSql, Long.class, userId);
        long treeRedemptions = treeCountObj != null ? treeCountObj : 0L;

        String datesSql = isDriver
                ? """
                  SELECT DISTINCT (COALESCE(t.completed_at, t.requested_at) AT TIME ZONE 'Asia/Ho_Chi_Minh')::date AS trip_date
                  FROM trips t
                  JOIN driver_profiles dp ON dp.id = t.driver_id
                  WHERE dp.user_id = ?
                    AND t.status = 'COMPLETED'
                  ORDER BY trip_date ASC
                  """
                : """
                  SELECT DISTINCT (COALESCE(t.completed_at, t.requested_at) AT TIME ZONE 'Asia/Ho_Chi_Minh')::date AS trip_date
                  FROM trips t
                  WHERE t.customer_id = ?
                    AND t.status = 'COMPLETED'
                  ORDER BY trip_date ASC
                  """;

        List<LocalDate> activeDates = jdbcTemplate.query(datesSql, (rs, i) -> {
            Date d = rs.getDate("trip_date");
            return d != null ? d.toLocalDate() : null;
        }, userId).stream().filter(Objects::nonNull).toList();

        return new UserGreenMetrics(totalTrips, totalCo2, totalDistKm, treeRedemptions, activeDates);
    }

    public List<LeaderboardAggregateRow> aggregateLeaderboardRows(String roleFilter, Instant fromInclusive, Instant toExclusive) {
        String normalizedRole = roleFilter == null ? "CUSTOMER" : roleFilter.trim().toUpperCase();
        List<LeaderboardAggregateRow> results = new ArrayList<>();

        if ("CUSTOMER".equals(normalizedRole) || "ALL".equals(normalizedRole)) {
            String customerSql = """
                    SELECT t.customer_id AS uid,
                           COALESCE(SUM(COALESCE(r.co2_saved_grams, t.co2_saved_grams, 0)), 0) AS co2_g,
                           COUNT(t.id) AS trip_cnt
                    FROM trips t
                    LEFT JOIN trip_impact_receipts r ON r.trip_id = t.id
                    WHERE t.status = 'COMPLETED'
                      AND COALESCE(r.co2_saved_grams, t.co2_saved_grams, 0) > 0
                      AND (?::timestamptz IS NULL OR COALESCE(t.completed_at, t.requested_at) >= ?::timestamptz)
                      AND (?::timestamptz IS NULL OR COALESCE(t.completed_at, t.requested_at) < ?::timestamptz)
                    GROUP BY t.customer_id
                    ORDER BY co2_g DESC
                    """;
            Timestamp fromTs = fromInclusive != null ? Timestamp.from(fromInclusive) : null;
            Timestamp toTs = toExclusive != null ? Timestamp.from(toExclusive) : null;
            results.addAll(jdbcTemplate.query(customerSql, (rs, idx) -> new LeaderboardAggregateRow(
                    UUID.fromString(rs.getString("uid")),
                    "ROLE_CUSTOMER",
                    toBigDecimal(rs.getObject("co2_g")),
                    rs.getLong("trip_cnt")
            ), fromTs, fromTs, toTs, toTs));
        }

        if ("DRIVER".equals(normalizedRole) || "ALL".equals(normalizedRole)) {
            String driverSql = """
                    SELECT dp.user_id AS uid,
                           COALESCE(SUM(COALESCE(r.co2_saved_grams, t.co2_saved_grams, 0)), 0) AS co2_g,
                           COUNT(t.id) AS trip_cnt
                    FROM trips t
                    JOIN driver_profiles dp ON dp.id = t.driver_id
                    LEFT JOIN trip_impact_receipts r ON r.trip_id = t.id
                    WHERE t.status = 'COMPLETED'
                      AND COALESCE(r.co2_saved_grams, t.co2_saved_grams, 0) > 0
                      AND (?::timestamptz IS NULL OR COALESCE(t.completed_at, t.requested_at) >= ?::timestamptz)
                      AND (?::timestamptz IS NULL OR COALESCE(t.completed_at, t.requested_at) < ?::timestamptz)
                    GROUP BY dp.user_id
                    ORDER BY co2_g DESC
                    """;
            Timestamp fromTs = fromInclusive != null ? Timestamp.from(fromInclusive) : null;
            Timestamp toTs = toExclusive != null ? Timestamp.from(toExclusive) : null;
            results.addAll(jdbcTemplate.query(driverSql, (rs, idx) -> new LeaderboardAggregateRow(
                    UUID.fromString(rs.getString("uid")),
                    "ROLE_DRIVER",
                    toBigDecimal(rs.getObject("co2_g")),
                    rs.getLong("trip_cnt")
            ), fromTs, fromTs, toTs, toTs));
        }

        if ("ALL".equals(normalizedRole)) {
            Map<UUID, LeaderboardAggregateRow> merged = new HashMap<>();
            for (LeaderboardAggregateRow r : results) {
                merged.merge(r.userId(), r, (a, b) -> new LeaderboardAggregateRow(
                        a.userId(),
                        a.role(),
                        a.co2SavedGrams().add(b.co2SavedGrams()),
                        a.totalTrips() + b.totalTrips()
                ));
            }
            return merged.values().stream()
                    .sorted(Comparator.comparing(LeaderboardAggregateRow::co2SavedGrams).reversed())
                    .toList();
        }

        return results;
    }

    public Map<UUID, Long> getTripCountsByUserIds(Collection<UUID> userIds, String roleFilter, Instant fromInclusive, Instant toExclusive) {
        if (userIds == null || userIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<LeaderboardAggregateRow> rows = aggregateLeaderboardRows(roleFilter, fromInclusive, toExclusive);
        Set<UUID> targetSet = new HashSet<>(userIds);
        Map<UUID, Long> map = new HashMap<>();
        for (LeaderboardAggregateRow row : rows) {
            if (targetSet.contains(row.userId())) {
                map.put(row.userId(), row.totalTrips());
            }
        }
        return map;
    }

    private BigDecimal toBigDecimal(Object val) {
        if (val == null) return BigDecimal.ZERO;
        if (val instanceof BigDecimal bd) return bd;
        if (val instanceof Number n) return BigDecimal.valueOf(n.doubleValue());
        return new BigDecimal(val.toString());
    }
}
