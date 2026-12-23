package com.greenmobility.modules.gamification.service;

import com.greenmobility.modules.gamification.dto.GamificationDtos;
import com.greenmobility.modules.identity.dto.UserPublicDto;
import com.greenmobility.modules.identity.service.UserPublicService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.time.temporal.IsoFields;
import java.time.temporal.TemporalAdjusters;
import java.util.*;

@Service
public class LeaderboardService {

    private static final Logger log = LoggerFactory.getLogger(LeaderboardService.class);
    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private static final String KEY_PREFIX = "leaderboard:carbon:";

    private final StringRedisTemplate redisTemplate;
    private final GamificationStatsQueryService statsQueryService;
    private final UserPublicService userPublicService;

    @Autowired
    public LeaderboardService(@Autowired(required = false) StringRedisTemplate redisTemplate,
                              GamificationStatsQueryService statsQueryService,
                              UserPublicService userPublicService) {
        this.redisTemplate = redisTemplate;
        this.statsQueryService = statsQueryService;
        this.userPublicService = userPublicService;
    }

    public record PeriodWindow(String normalizedPeriod, String label, Instant fromInclusive, Instant toExclusive, Duration ttl) {}

    public PeriodWindow resolvePeriodWindow(String period, Instant referenceTime) {
        String p = (period == null || period.isBlank()) ? "WEEKLY" : period.trim().toUpperCase();
        Instant now = referenceTime != null ? referenceTime : Instant.now();
        LocalDate date = now.atZone(VN_ZONE).toLocalDate();

        return switch (p) {
            case "MONTHLY" -> {
                LocalDate firstDay = date.withDayOfMonth(1);
                LocalDate nextMonth = firstDay.plusMonths(1);
                String label = String.format("%04d-%02d", date.getYear(), date.getMonthValue());
                yield new PeriodWindow(
                        "MONTHLY",
                        label,
                        firstDay.atStartOfDay(VN_ZONE).toInstant(),
                        nextMonth.atStartOfDay(VN_ZONE).toInstant(),
                        Duration.ofDays(45)
                );
            }
            case "ALL_TIME", "ALLTIME" -> new PeriodWindow("ALL_TIME", "ALL_TIME", null, null, Duration.ofDays(365));
            default -> {
                LocalDate monday = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                LocalDate nextMonday = monday.plusWeeks(1);
                int isoYear = date.get(IsoFields.WEEK_BASED_YEAR);
                int isoWeek = date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
                String label = String.format("%04d-W%02d", isoYear, isoWeek);
                yield new PeriodWindow(
                        "WEEKLY",
                        label,
                        monday.atStartOfDay(VN_ZONE).toInstant(),
                        nextMonday.atStartOfDay(VN_ZONE).toInstant(),
                        Duration.ofDays(14)
                );
            }
        };
    }

    public String buildRedisKey(PeriodWindow window, String roleFilter) {
        String normalizedRole = normalizeRoleFilter(roleFilter);
        return KEY_PREFIX + window.normalizedPeriod().toLowerCase() + ":" + window.label() + ":" + normalizedRole.toLowerCase();
    }

    public void recordCo2Contribution(UUID userId, String role, BigDecimal co2SavedGrams, Instant eventTime) {
        if (redisTemplate == null || userId == null || co2SavedGrams == null || co2SavedGrams.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        String roleBucket = (role != null && role.toUpperCase().contains("DRIVER")) ? "DRIVER" : "CUSTOMER";
        double delta = co2SavedGrams.doubleValue();
        Instant ts = eventTime != null ? eventTime : Instant.now();

        for (String period : List.of("WEEKLY", "MONTHLY", "ALL_TIME")) {
            PeriodWindow window = resolvePeriodWindow(period, ts);
            for (String bucket : List.of(roleBucket, "ALL")) {
                String key = buildRedisKey(window, bucket);
                try {
                    redisTemplate.opsForZSet().incrementScore(key, userId.toString(), delta);
                    if (window.ttl() != null && !"ALL_TIME".equals(window.normalizedPeriod())) {
                        redisTemplate.expire(key, window.ttl());
                    }
                } catch (Exception e) {
                    log.warn("[Leaderboard] Redis ZINCRBY failed for key {}: {}", key, e.getMessage());
                }
            }
        }
    }

    public GamificationDtos.LeaderboardResponseDto getLeaderboard(String period, String roleFilter, int limit, UUID currentUserId) {
        int safeLimit = Math.min(Math.max(limit, 1), 100);
        String normalizedRole = normalizeRoleFilter(roleFilter);
        PeriodWindow window = resolvePeriodWindow(period, Instant.now());
        String redisKey = buildRedisKey(window, normalizedRole);

        List<RankedScore> topScores = new ArrayList<>();
        int totalParticipants = 0;
        RankedScore currentUserScore = null;
        BigDecimal nextRankGapGrams = BigDecimal.ZERO;
        boolean loadedFromRedis = false;

        if (redisTemplate != null) {
            try {
                Long zCard = redisTemplate.opsForZSet().zCard(redisKey);
                if (zCard == null || zCard == 0L) {
                    // Warm up Redis ZSET from PostgreSQL for non-empty history / post-restart recovery
                    warmupRedisFromDb(redisKey, window, normalizedRole);
                    zCard = redisTemplate.opsForZSet().zCard(redisKey);
                }

                if (zCard != null && zCard > 0L) {
                    totalParticipants = zCard.intValue();
                    Set<ZSetOperations.TypedTuple<String>> tuples =
                            redisTemplate.opsForZSet().reverseRangeWithScores(redisKey, 0, safeLimit - 1L);
                    if (tuples != null) {
                        int rank = 1;
                        for (ZSetOperations.TypedTuple<String> t : tuples) {
                            if (t.getValue() == null || t.getScore() == null) continue;
                            try {
                                UUID uid = UUID.fromString(t.getValue());
                                BigDecimal score = BigDecimal.valueOf(t.getScore()).setScale(2, RoundingMode.HALF_UP);
                                topScores.add(new RankedScore(rank++, uid, score));
                            } catch (IllegalArgumentException ignored) {}
                        }
                    }

                    if (currentUserId != null) {
                        Long revRank = redisTemplate.opsForZSet().reverseRank(redisKey, currentUserId.toString());
                        Double myScore = redisTemplate.opsForZSet().score(redisKey, currentUserId.toString());
                        if (revRank != null && myScore != null) {
                            int myRankInt = revRank.intValue() + 1;
                            BigDecimal myCo2 = BigDecimal.valueOf(myScore).setScale(2, RoundingMode.HALF_UP);
                            currentUserScore = new RankedScore(myRankInt, currentUserId, myCo2);
                            if (revRank > 0) {
                                Set<ZSetOperations.TypedTuple<String>> above =
                                        redisTemplate.opsForZSet().reverseRangeWithScores(redisKey, revRank - 1, revRank - 1);
                                if (above != null && !above.isEmpty()) {
                                    Double aboveScore = above.iterator().next().getScore();
                                    if (aboveScore != null && aboveScore > myScore) {
                                        nextRankGapGrams = BigDecimal.valueOf(aboveScore - myScore).setScale(2, RoundingMode.HALF_UP);
                                    }
                                }
                            }
                        }
                    }
                    loadedFromRedis = true;
                }
            } catch (Exception e) {
                log.warn("[Leaderboard] Redis unavailable, falling back to PostgreSQL aggregation: {}", e.getMessage());
            }
        }

        // Pure DB fallback when Redis is unavailable or empty
        Map<UUID, Long> tripCountMap = new HashMap<>();
        if (!loadedFromRedis) {
            List<GamificationStatsQueryService.LeaderboardAggregateRow> dbRows =
                    statsQueryService.aggregateLeaderboardRows(normalizedRole, window.fromInclusive(), window.toExclusive());
            totalParticipants = dbRows.size();
            for (int i = 0; i < dbRows.size(); i++) {
                GamificationStatsQueryService.LeaderboardAggregateRow r = dbRows.get(i);
                tripCountMap.put(r.userId(), r.totalTrips());
                int rank = i + 1;
                if (i < safeLimit) {
                    topScores.add(new RankedScore(rank, r.userId(), r.co2SavedGrams().setScale(2, RoundingMode.HALF_UP)));
                }
                if (currentUserId != null && currentUserId.equals(r.userId())) {
                    currentUserScore = new RankedScore(rank, r.userId(), r.co2SavedGrams().setScale(2, RoundingMode.HALF_UP));
                    if (i > 0) {
                        BigDecimal aboveCo2 = dbRows.get(i - 1).co2SavedGrams();
                        BigDecimal diff = aboveCo2.subtract(r.co2SavedGrams()).max(BigDecimal.ZERO);
                        nextRankGapGrams = diff.setScale(2, RoundingMode.HALF_UP);
                    }
                }
            }
        } else {
            Set<UUID> allIds = new HashSet<>();
            topScores.forEach(s -> allIds.add(s.userId()));
            if (currentUserScore != null) allIds.add(currentUserScore.userId());
            tripCountMap.putAll(statsQueryService.getTripCountsByUserIds(allIds, normalizedRole, window.fromInclusive(), window.toExclusive()));
        }

        Set<UUID> userIdsToResolve = new HashSet<>();
        topScores.forEach(s -> userIdsToResolve.add(s.userId()));
        if (currentUserScore != null) userIdsToResolve.add(currentUserScore.userId());
        Map<UUID, UserPublicDto> userMap = userPublicService.findUsersByIds(userIdsToResolve);

        List<GamificationDtos.LeaderboardEntryDto> entries = topScores.stream()
                .map(s -> toEntryDto(s, userMap.get(s.userId()), tripCountMap.getOrDefault(s.userId(), 0L), currentUserId))
                .toList();

        GamificationDtos.LeaderboardEntryDto currentUserDto = currentUserScore != null
                ? toEntryDto(currentUserScore, userMap.get(currentUserScore.userId()),
                        tripCountMap.getOrDefault(currentUserScore.userId(), 0L), currentUserId)
                : null;

        return new GamificationDtos.LeaderboardResponseDto(
                window.normalizedPeriod(),
                window.label(),
                normalizedRole,
                totalParticipants,
                entries,
                currentUserDto,
                nextRankGapGrams
        );
    }

    public UserRankSnapshot getUserRankSnapshot(UUID userId, String period, String roleFilter) {
        String normalizedRole = normalizeRoleFilter(roleFilter);
        PeriodWindow window = resolvePeriodWindow(period, Instant.now());
        String redisKey = buildRedisKey(window, normalizedRole);

        if (redisTemplate != null) {
            try {
                Long zCard = redisTemplate.opsForZSet().zCard(redisKey);
                if (zCard == null || zCard == 0L) {
                    warmupRedisFromDb(redisKey, window, normalizedRole);
                }
                Long revRank = redisTemplate.opsForZSet().reverseRank(redisKey, userId.toString());
                Double score = redisTemplate.opsForZSet().score(redisKey, userId.toString());
                if (revRank != null && score != null) {
                    return new UserRankSnapshot(revRank.intValue() + 1, BigDecimal.valueOf(score).setScale(2, RoundingMode.HALF_UP));
                }
            } catch (Exception e) {
                log.warn("[Leaderboard] Redis rank lookup failed: {}", e.getMessage());
            }
        }

        List<GamificationStatsQueryService.LeaderboardAggregateRow> rows =
                statsQueryService.aggregateLeaderboardRows(normalizedRole, window.fromInclusive(), window.toExclusive());
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).userId().equals(userId)) {
                return new UserRankSnapshot(i + 1, rows.get(i).co2SavedGrams().setScale(2, RoundingMode.HALF_UP));
            }
        }
        return new UserRankSnapshot(null, BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
    }

    private void warmupRedisFromDb(String redisKey, PeriodWindow window, String normalizedRole) {
        List<GamificationStatsQueryService.LeaderboardAggregateRow> rows =
                statsQueryService.aggregateLeaderboardRows(normalizedRole, window.fromInclusive(), window.toExclusive());
        if (rows.isEmpty()) return;
        for (GamificationStatsQueryService.LeaderboardAggregateRow row : rows) {
            redisTemplate.opsForZSet().add(redisKey, row.userId().toString(), row.co2SavedGrams().doubleValue());
        }
        if (window.ttl() != null && !"ALL_TIME".equals(window.normalizedPeriod())) {
            redisTemplate.expire(redisKey, window.ttl());
        }
    }

    private GamificationDtos.LeaderboardEntryDto toEntryDto(RankedScore score, UserPublicDto user, long trips, UUID currentUserId) {
        String fullName = user != null && user.getFullName() != null ? user.getFullName() : "Người dùng Xanh";
        String role = user != null && user.getRole() != null ? user.getRole() : "ROLE_CUSTOMER";
        BigDecimal co2Kg = score.co2SavedGrams().divide(BigDecimal.valueOf(1000), 3, RoundingMode.HALF_UP);
        return new GamificationDtos.LeaderboardEntryDto(
                score.rank(),
                score.userId(),
                fullName,
                role,
                score.co2SavedGrams(),
                co2Kg,
                trips,
                resolveGreenTier(score.co2SavedGrams()),
                currentUserId != null && currentUserId.equals(score.userId())
        );
    }

    public static String resolveGreenTier(BigDecimal co2SavedGrams) {
        if (co2SavedGrams == null) return "SEEDLING";
        double g = co2SavedGrams.doubleValue();
        if (g >= 50000.0) return "PLATINUM_NET_ZERO";
        if (g >= 20000.0) return "GOLD_ECO_WARRIOR";
        if (g >= 5000.0) return "SILVER_ECO";
        if (g >= 1000.0) return "BRONZE_ECO";
        return "SEEDLING";
    }

    public static String resolveGreenTierLabel(String tier) {
        return switch (tier) {
            case "PLATINUM_NET_ZERO" -> "Bạch kim Net Zero";
            case "GOLD_ECO_WARRIOR" -> "Chiến binh Xanh Vàng";
            case "SILVER_ECO" -> "Hành khách Xanh Bạc";
            case "BRONZE_ECO" -> "Mầm Xanh Đồng";
            default -> "Mầm Xanh Khởi đầu";
        };
    }

    public static BigDecimal resolveNextTierThresholdGrams(BigDecimal co2SavedGrams) {
        double g = co2SavedGrams != null ? co2SavedGrams.doubleValue() : 0.0;
        if (g < 1000.0) return new BigDecimal("1000.00");
        if (g < 5000.0) return new BigDecimal("5000.00");
        if (g < 20000.0) return new BigDecimal("20000.00");
        if (g < 50000.0) return new BigDecimal("50000.00");
        return new BigDecimal("50000.00");
    }

    private String normalizeRoleFilter(String roleFilter) {
        if (roleFilter == null || roleFilter.isBlank()) return "CUSTOMER";
        String upper = roleFilter.trim().toUpperCase();
        if (upper.contains("DRIVER")) return "DRIVER";
        if ("ALL".equals(upper)) return "ALL";
        return "CUSTOMER";
    }

    private record RankedScore(int rank, UUID userId, BigDecimal co2SavedGrams) {}

    public record UserRankSnapshot(Integer rank, BigDecimal co2SavedGrams) {}
}
