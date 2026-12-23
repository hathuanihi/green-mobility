package com.greenmobility.gamification;

import com.greenmobility.modules.analytics.dto.AnalyticsDtos;
import com.greenmobility.modules.analytics.service.AdminAnalyticsService;
import com.greenmobility.modules.analytics.service.PersonalReportService;
import com.greenmobility.modules.carbon.api.CarbonModuleApi;
import com.greenmobility.modules.gamification.consumer.GamificationEventConsumer;
import com.greenmobility.modules.gamification.dto.GamificationDtos;
import com.greenmobility.modules.gamification.entity.EcoBadge;
import com.greenmobility.modules.gamification.entity.UserBadge;
import com.greenmobility.modules.gamification.entity.UserGreenStreak;
import com.greenmobility.modules.gamification.repository.EcoBadgeRepository;
import com.greenmobility.modules.gamification.repository.UserBadgeRepository;
import com.greenmobility.modules.gamification.repository.UserGreenStreakRepository;
import com.greenmobility.modules.gamification.service.GamificationService;
import com.greenmobility.modules.gamification.service.GamificationStatsQueryService;
import com.greenmobility.modules.gamification.service.LeaderboardService;
import com.greenmobility.modules.identity.dto.UserPublicDto;
import com.greenmobility.modules.identity.service.UserPublicService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.DefaultTypedTuple;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class Sprint7GamificationAndReportTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ZSetOperations<String, String> zSetOperations;

    @Mock
    private GamificationStatsQueryService statsQueryService;

    @Mock
    private UserPublicService userPublicService;

    @Mock
    private EcoBadgeRepository badgeRepository;

    @Mock
    private UserBadgeRepository userBadgeRepository;

    @Mock
    private UserGreenStreakRepository streakRepository;

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    @Mock
    private JdbcTemplate jdbcTemplate;

    @Mock
    private CarbonModuleApi carbonModuleApi;

    private LeaderboardService leaderboardService;
    private GamificationService gamificationService;

    @BeforeEach
    void setUp() {
        leaderboardService = new LeaderboardService(redisTemplate, statsQueryService, userPublicService);
        gamificationService = new GamificationService(
                badgeRepository, userBadgeRepository, streakRepository,
                statsQueryService, leaderboardService, messagingTemplate
        );
    }

    @Test
    @DisplayName("S7-01: LeaderboardService increments weekly/monthly/alltime Redis ZSETs for role and ALL")
    void recordCo2Contribution_updatesRedisSortedSets() {
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);
        UUID userId = UUID.randomUUID();

        leaderboardService.recordCo2Contribution(userId, "ROLE_CUSTOMER", new BigDecimal("749.10"), Instant.now());

        // 3 periods (WEEKLY, MONTHLY, ALL_TIME) x 2 buckets (CUSTOMER, ALL) = 6 ZINCRBY calls
        verify(zSetOperations, times(6)).incrementScore(anyString(), eq(userId.toString()), eq(749.10));
        // WEEKLY + MONTHLY have TTL expiry (2 periods x 2 buckets = 4 calls)
        verify(redisTemplate, times(4)).expire(anyString(), any());
    }

    @Test
    @DisplayName("S7-02: LeaderboardService reads Redis ZSET ranking, computes currentUserEntry and nextRankGapGrams")
    void getLeaderboard_fromRedis_returnsRankedEntriesAndGap() {
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);
        UUID u1 = UUID.randomUUID();
        UUID u2 = UUID.randomUUID();

        when(zSetOperations.zCard(anyString())).thenReturn(2L);

        Set<ZSetOperations.TypedTuple<String>> tuples = new LinkedHashSet<>();
        tuples.add(new DefaultTypedTuple<>(u1.toString(), 25000.0));
        tuples.add(new DefaultTypedTuple<>(u2.toString(), 12500.5));
        when(zSetOperations.reverseRangeWithScores(anyString(), eq(0L), eq(9L))).thenReturn(tuples);

        when(zSetOperations.reverseRank(anyString(), eq(u2.toString()))).thenReturn(1L);
        when(zSetOperations.score(anyString(), eq(u2.toString()))).thenReturn(12500.5);
        Set<ZSetOperations.TypedTuple<String>> above = Set.of(new DefaultTypedTuple<>(u1.toString(), 25000.0));
        when(zSetOperations.reverseRangeWithScores(anyString(), eq(0L), eq(0L))).thenReturn(above);

        when(statsQueryService.getTripCountsByUserIds(anyCollection(), eq("CUSTOMER"), any(), any()))
                .thenReturn(Map.of(u1, 18L, u2, 9L));
        when(userPublicService.findUsersByIds(anyCollection())).thenReturn(Map.of(
                u1, new UserPublicDto(u1, "0901111111", "Nguyễn Văn Xanh", "u1@gm.vn", "ROLE_CUSTOMER", "ACTIVE"),
                u2, new UserPublicDto(u2, "0902222222", "Phạm Hà Anh Thư", "u2@gm.vn", "ROLE_CUSTOMER", "ACTIVE")
        ));

        GamificationDtos.LeaderboardResponseDto resp = leaderboardService.getLeaderboard("WEEKLY", "CUSTOMER", 10, u2);

        assertEquals("WEEKLY", resp.period());
        assertEquals(2, resp.totalParticipants());
        assertEquals(2, resp.entries().size());
        assertEquals("GOLD_ECO_WARRIOR", resp.entries().get(0).greenTier());
        assertEquals("SILVER_ECO", resp.entries().get(1).greenTier());
        assertTrue(resp.entries().get(1).isCurrentUser());
        assertNotNull(resp.currentUserEntry());
        assertEquals(2, resp.currentUserEntry().rank());
        assertEquals(new BigDecimal("12499.50"), resp.nextRankGapGrams());
    }

    @Test
    @DisplayName("S7-03: LeaderboardService gracefully falls back to PostgreSQL when Redis is absent")
    void getLeaderboard_dbFallbackWhenRedisNull() {
        LeaderboardService noRedisService = new LeaderboardService(null, statsQueryService, userPublicService);
        UUID u1 = UUID.randomUUID();
        UUID u2 = UUID.randomUUID();

        when(statsQueryService.aggregateLeaderboardRows(eq("DRIVER"), any(), any())).thenReturn(List.of(
                new GamificationStatsQueryService.LeaderboardAggregateRow(u1, "ROLE_DRIVER", new BigDecimal("55000.00"), 40),
                new GamificationStatsQueryService.LeaderboardAggregateRow(u2, "ROLE_DRIVER", new BigDecimal("50000.00"), 35)
        ));
        when(userPublicService.findUsersByIds(anyCollection())).thenReturn(Map.of(
                u1, new UserPublicDto(u1, "0911111111", "Tài xế A", "a@gm.vn", "ROLE_DRIVER", "ACTIVE"),
                u2, new UserPublicDto(u2, "0922222222", "Tài xế B", "b@gm.vn", "ROLE_DRIVER", "ACTIVE")
        ));

        GamificationDtos.LeaderboardResponseDto resp = noRedisService.getLeaderboard("ALL_TIME", "DRIVER", 10, u2);
        assertEquals("PLATINUM_NET_ZERO", resp.entries().get(0).greenTier());
        assertEquals(2, resp.currentUserEntry().rank());
        assertEquals(new BigDecimal("5000.00"), resp.nextRankGapGrams());
    }

    @Test
    @DisplayName("S7-04: Green Streak updates properly across same day, consecutive day, and broken streak")
    void updateStreakForDate_tracksCurrentAndLongestStreak() {
        UUID userId = UUID.randomUUID();
        UserGreenStreak state = new UserGreenStreak(userId);
        when(streakRepository.findById(userId)).thenAnswer(inv -> Optional.of(state));
        when(streakRepository.save(any(UserGreenStreak.class))).thenAnswer(inv -> inv.getArgument(0));

        LocalDate d1 = LocalDate.of(2026, 12, 10);
        gamificationService.updateStreakForDate(userId, d1);
        assertEquals(1, state.getCurrentStreakDays());
        assertEquals(1, state.getLongestStreakDays());

        // Same day should not increment
        gamificationService.updateStreakForDate(userId, d1);
        assertEquals(1, state.getCurrentStreakDays());

        // Consecutive day increments
        gamificationService.updateStreakForDate(userId, d1.plusDays(1));
        assertEquals(2, state.getCurrentStreakDays());
        assertEquals(2, state.getLongestStreakDays());

        // 3rd consecutive day
        gamificationService.updateStreakForDate(userId, d1.plusDays(2));
        assertEquals(3, state.getCurrentStreakDays());
        assertEquals(3, state.getLongestStreakDays());

        // Gap of 3 days resets current to 1, keeps longest at 3
        gamificationService.updateStreakForDate(userId, d1.plusDays(5));
        assertEquals(1, state.getCurrentStreakDays());
        assertEquals(3, state.getLongestStreakDays());
        assertEquals(4, state.getTotalActiveDays());
    }

    @Test
    @DisplayName("S7-05: Badge evaluation unlocks eligible badges, enforces role filter, and is idempotent")
    void evaluateAndUnlockBadges_unlocksEligibleAndRespectsRole() {
        UUID userId = UUID.randomUUID();

        EcoBadge seedling = createBadge("ECO_SEEDLING", "ALL", "TOTAL_TRIPS", "1.00");
        EcoBadge crusher = createBadge("CARBON_CRUSHER_10KG", "ALL", "TOTAL_CO2_GRAMS", "10000.00");
        EcoBadge driverHero = createBadge("EV_DRIVER_HERO", "DRIVER", "TOTAL_TRIPS", "20.00");
        EcoBadge treeGuardian = createBadge("TREE_GUARDIAN", "CUSTOMER", "TREE_REDEMPTIONS", "1.00");

        when(badgeRepository.findByActiveTrueOrderByDisplayOrderAsc())
                .thenReturn(List.of(seedling, crusher, driverHero, treeGuardian));
        // Already owns ECO_SEEDLING
        UserBadge existingSeedling = new UserBadge();
        existingSeedling.setUserId(userId);
        existingSeedling.setBadgeId(seedling.getId());
        when(userBadgeRepository.findByUserIdOrderByUnlockedAtDesc(userId))
                .thenReturn(List.of(existingSeedling));

        when(statsQueryService.getUserMetrics(userId, "ROLE_CUSTOMER")).thenReturn(
                new GamificationStatsQueryService.UserGreenMetrics(
                        25L, new BigDecimal("12500.00"), new BigDecimal("120.50"), 2L, List.of()
                )
        );
        when(streakRepository.findById(userId)).thenReturn(Optional.empty());
        when(userBadgeRepository.insertIfNotExists(eq(userId), any(UUID.class), any(BigDecimal.class))).thenReturn(1);

        List<EcoBadge> unlocked = gamificationService.evaluateAndUnlockBadges(userId, "ROLE_CUSTOMER");

        // Should unlock CARBON_CRUSHER_10KG + TREE_GUARDIAN, skip ECO_SEEDLING (owned) and EV_DRIVER_HERO (DRIVER only)
        assertEquals(2, unlocked.size());
        Set<String> codes = new HashSet<>();
        unlocked.forEach(b -> codes.add(b.getCode()));
        assertTrue(codes.contains("CARBON_CRUSHER_10KG"));
        assertTrue(codes.contains("TREE_GUARDIAN"));
        assertFalse(codes.contains("EV_DRIVER_HERO"));
        assertFalse(codes.contains("ECO_SEEDLING"));
    }

    @Test
    @DisplayName("S7-06: GamificationEventConsumer routes incentive.event.credited and redeemed payloads")
    void eventConsumer_routesCreditedAndRedeemedEvents() {
        GamificationService mockSvc = mock(GamificationService.class);
        GamificationEventConsumer consumer = new GamificationEventConsumer(mockSvc);

        UUID tripId = UUID.randomUUID();
        UUID custId = UUID.randomUUID();
        UUID drvId = UUID.randomUUID();

        consumer.handleIncentiveEvent(Map.of(
                "tripId", tripId.toString(),
                "customerId", custId.toString(),
                "driverUserId", drvId.toString(),
                "co2SavedGrams", "850.50",
                "creditedAt", Instant.now().toString()
        ));

        verify(mockSvc).onIncentiveCredited(eq(tripId), eq(custId), eq(drvId), eq(new BigDecimal("850.50")), any(Instant.class));

        consumer.handleIncentiveEvent(Map.of(
                "redemptionId", UUID.randomUUID().toString(),
                "userId", custId.toString()
        ));
        verify(mockSvc).onIncentiveRedeemed(custId);
    }

    @Test
    @DisplayName("S7-07: PersonalReportService computes equivalencies, growth %, and time-series buckets")
    void personalReportService_computesWeeklyReport() {
        PersonalReportService reportService = new PersonalReportService(jdbcTemplate, carbonModuleApi);
        UUID userId = UUID.randomUUID();

        when(carbonModuleApi.getActiveFactor(eq("ELECTRIC_MOTORBIKE"), any(LocalDate.class)))
                .thenReturn(new CarbonModuleApi.EmissionFactorSnapshot(
                        "ELECTRIC_MOTORBIKE",
                        new BigDecimal("68.50"), new BigDecimal("0.0320"),
                        new BigDecimal("618.70"), new BigDecimal("19.80"), new BigDecimal("48.70")
                ));

        Map<String, Object> currentRow = new HashMap<>();
        currentRow.put("trips_cnt", 5L);
        currentRow.put("dist_km", new BigDecimal("40.00"));
        currentRow.put("co2_g", new BigDecimal("2400.00"));
        currentRow.put("base_g", new BigDecimal("3400.00"));
        currentRow.put("ev_g", new BigDecimal("1000.00"));
        currentRow.put("pcc", new BigDecimal("1.6800"));
        currentRow.put("pts", 24L);
        currentRow.put("fare_vnd", new BigDecimal("180000"));

        Map<String, Object> prevRow = new HashMap<>();
        prevRow.put("trips_cnt", 4L);
        prevRow.put("dist_km", new BigDecimal("30.00"));
        prevRow.put("co2_g", new BigDecimal("1600.00"));
        prevRow.put("base_g", new BigDecimal("2200.00"));
        prevRow.put("ev_g", new BigDecimal("600.00"));
        prevRow.put("pcc", new BigDecimal("1.1200"));
        prevRow.put("pts", 16L);
        prevRow.put("fare_vnd", new BigDecimal("140000"));

        when(jdbcTemplate.queryForMap(anyString(), eq(userId), any(), any()))
                .thenReturn(currentRow)
                .thenReturn(prevRow);
        doNothing().when(jdbcTemplate).query(anyString(), any(RowCallbackHandler.class), eq(userId), any(), any());
        when(jdbcTemplate.query(anyString(), ArgumentMatchers.<RowMapper<AnalyticsDtos.VehicleBreakdownDto>>any(), eq(userId), any(), any()))
                .thenReturn(List.of());

        AnalyticsDtos.PersonalReportDto report = reportService.getPersonalReport(userId, "ROLE_CUSTOMER", "WEEKLY");

        assertEquals("WEEKLY", report.period());
        assertEquals(5L, report.totalTrips());
        assertEquals(new BigDecimal("2400.00"), report.totalCo2SavedGrams());
        assertEquals(new BigDecimal("2.400"), report.totalCo2SavedKg());
        // 2400g / 60g per tree-day = 40.00 tree days
        assertEquals(new BigDecimal("40.00"), report.treeAbsorptionDaysEquiv());
        // Growth: (2400 - 1600) / 1600 = +50.0%
        assertEquals(50.0, report.co2GrowthPercent());
        assertEquals(25.0, report.tripsGrowthPercent());
        assertEquals(7, report.timeSeries().size());
    }

    @Test
    @DisplayName("S7-08: AdminAnalyticsService generates UTF-8 BOM ESG Scope 3 CSV with CV 11232 reference")
    void adminAnalyticsService_exportsEsgCsv() {
        AdminAnalyticsService analyticsService = new AdminAnalyticsService(jdbcTemplate, carbonModuleApi, null);

        when(carbonModuleApi.getActiveFactor(anyString(), any(LocalDate.class)))
                .thenReturn(new CarbonModuleApi.EmissionFactorSnapshot(
                        "ELECTRIC_MOTORBIKE",
                        new BigDecimal("68.50"), new BigDecimal("0.0320"),
                        new BigDecimal("618.70"), new BigDecimal("19.80"), new BigDecimal("48.70")
                ));

        Map<String, Object> tripAgg = new HashMap<>();
        tripAgg.put("total_requested", 100L);
        tripAgg.put("completed_trips", 95L);
        tripAgg.put("matched_trips", 97L);
        tripAgg.put("avg_match_sec", 14.5);
        tripAgg.put("co2_g", new BigDecimal("125000.00"));
        tripAgg.put("gmv_vnd", new BigDecimal("8500000"));
        tripAgg.put("pcc_total", new BigDecimal("125.0000"));
        tripAgg.put("pts_total", 1250L);

        Map<String, Object> shiftAgg = Map.of("mb", 12L, "c4", 5L, "c7", 2L);

        when(jdbcTemplate.queryForMap(contains("total_requested"), any(), any(), any(), any())).thenReturn(tripAgg);
        when(jdbcTemplate.queryForMap(contains("is_active_shift"))).thenReturn(shiftAgg);
        when(jdbcTemplate.queryForObject(contains("COALESCE(SUM"), eq(BigDecimal.class), any(), any()))
                .thenReturn(new BigDecimal("100000.00"));
        when(jdbcTemplate.queryForObject(contains("FROM vehicles"), eq(Long.class))).thenReturn(30L);
        when(jdbcTemplate.queryForObject(contains("APPROVED"), eq(Long.class))).thenReturn(28L);
        when(jdbcTemplate.queryForObject(contains("PENDING"), eq(Long.class))).thenReturn(3L);
        doNothing().when(jdbcTemplate).query(anyString(), any(RowCallbackHandler.class));
        doNothing().when(jdbcTemplate).query(anyString(), any(RowCallbackHandler.class), any(), any(), any(), any());

        String csv = analyticsService.generateEsgCsvExport("MONTHLY");

        assertTrue(csv.startsWith("\uFEFF"));
        assertTrue(csv.contains("BAO CAO KIEM KE PHAT THAI ESG (SCOPE 3)"));
        assertTrue(csv.contains("618.70"));
        assertTrue(csv.contains("11232/BNNMT-BĐKH"));
        assertTrue(csv.contains("125.00"));
        assertTrue(csv.contains("PHAN BO THEO LOAI PHUONG TIEN"));
        assertTrue(csv.contains("PHAN BO THEO KHU VUC TP.HCM"));
    }

    @Test
    @DisplayName("S7-09: Growth percent edge cases handled safely without division by zero")
    void computeGrowthPercent_edgeCases() {
        assertEquals(0.0, PersonalReportService.computeGrowthPercent(BigDecimal.ZERO, BigDecimal.ZERO));
        assertEquals(100.0, PersonalReportService.computeGrowthPercent(new BigDecimal("500"), BigDecimal.ZERO));
        assertEquals(-50.0, PersonalReportService.computeGrowthPercent(new BigDecimal("500"), new BigDecimal("1000")));
    }

    private EcoBadge createBadge(String code, String targetRole, String metricType, String threshold) {
        EcoBadge b = new EcoBadge();
        b.setId(UUID.randomUUID());
        b.setCode(code);
        b.setName(code);
        b.setDescription(code);
        b.setIconKey("eco");
        b.setCategory("CO2");
        b.setTargetRole(targetRole);
        b.setMetricType(metricType);
        b.setThresholdValue(new BigDecimal(threshold));
        b.setTier("GOLD");
        b.setActive(true);
        return b;
    }
}
