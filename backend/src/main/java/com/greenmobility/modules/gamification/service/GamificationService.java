package com.greenmobility.modules.gamification.service;

import com.greenmobility.modules.gamification.dto.GamificationDtos;
import com.greenmobility.modules.gamification.entity.EcoBadge;
import com.greenmobility.modules.gamification.entity.UserBadge;
import com.greenmobility.modules.gamification.entity.UserGreenStreak;
import com.greenmobility.modules.gamification.repository.EcoBadgeRepository;
import com.greenmobility.modules.gamification.repository.UserBadgeRepository;
import com.greenmobility.modules.gamification.repository.UserGreenStreakRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class GamificationService {

    private static final Logger log = LoggerFactory.getLogger(GamificationService.class);
    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final EcoBadgeRepository badgeRepository;
    private final UserBadgeRepository userBadgeRepository;
    private final UserGreenStreakRepository streakRepository;
    private final GamificationStatsQueryService statsQueryService;
    private final LeaderboardService leaderboardService;
    private final SimpMessagingTemplate messagingTemplate;

    @Autowired
    public GamificationService(EcoBadgeRepository badgeRepository,
                               UserBadgeRepository userBadgeRepository,
                               UserGreenStreakRepository streakRepository,
                               GamificationStatsQueryService statsQueryService,
                               LeaderboardService leaderboardService,
                               @Autowired(required = false) SimpMessagingTemplate messagingTemplate) {
        this.badgeRepository = badgeRepository;
        this.userBadgeRepository = userBadgeRepository;
        this.streakRepository = streakRepository;
        this.statsQueryService = statsQueryService;
        this.leaderboardService = leaderboardService;
        this.messagingTemplate = messagingTemplate;
    }

    @Transactional
    public void onIncentiveCredited(UUID tripId, UUID customerId, UUID driverUserId,
                                    BigDecimal co2SavedGrams, Instant creditedAt) {
        Instant eventTime = creditedAt != null ? creditedAt : Instant.now();
        LocalDate eventDate = eventTime.atZone(VN_ZONE).toLocalDate();

        if (customerId != null) {
            leaderboardService.recordCo2Contribution(customerId, "ROLE_CUSTOMER", co2SavedGrams, eventTime);
            updateStreakForDate(customerId, eventDate);
            List<EcoBadge> newlyUnlocked = evaluateAndUnlockBadges(customerId, "ROLE_CUSTOMER");
            notifyNewlyUnlockedBadges(customerId, tripId, newlyUnlocked);
        }

        if (driverUserId != null) {
            leaderboardService.recordCo2Contribution(driverUserId, "ROLE_DRIVER", co2SavedGrams, eventTime);
            updateStreakForDate(driverUserId, eventDate);
            List<EcoBadge> newlyUnlocked = evaluateAndUnlockBadges(driverUserId, "ROLE_DRIVER");
            notifyNewlyUnlockedBadges(driverUserId, tripId, newlyUnlocked);
        }
    }

    @Transactional
    public void onIncentiveRedeemed(UUID userId) {
        if (userId == null) return;
        List<EcoBadge> newlyUnlocked = evaluateAndUnlockBadges(userId, "ROLE_CUSTOMER");
        notifyNewlyUnlockedBadges(userId, null, newlyUnlocked);
    }

    @Transactional
    public UserGreenStreak updateStreakForDate(UUID userId, LocalDate tripDate) {
        streakRepository.insertIfNotExists(userId);
        UserGreenStreak streak = streakRepository.findByIdWithLock(userId)
                .or(() -> streakRepository.findById(userId))
                .orElseGet(() -> new UserGreenStreak(userId));
        LocalDate lastDate = streak.getLastGreenTripDate();

        if (lastDate == null) {
            streak.setCurrentStreakDays(1);
            streak.setLongestStreakDays(1);
            streak.setTotalActiveDays(1);
            streak.setLastGreenTripDate(tripDate);
        } else if (tripDate.isEqual(lastDate)) {
            // Same day — streak unchanged
        } else if (tripDate.isEqual(lastDate.plusDays(1))) {
            int next = streak.getCurrentStreakDays() + 1;
            streak.setCurrentStreakDays(next);
            streak.setLongestStreakDays(Math.max(streak.getLongestStreakDays(), next));
            streak.setTotalActiveDays(streak.getTotalActiveDays() + 1);
            streak.setLastGreenTripDate(tripDate);
        } else if (tripDate.isAfter(lastDate.plusDays(1))) {
            streak.setCurrentStreakDays(1);
            streak.setLongestStreakDays(Math.max(streak.getLongestStreakDays(), 1));
            streak.setTotalActiveDays(streak.getTotalActiveDays() + 1);
            streak.setLastGreenTripDate(tripDate);
        }
        streak.setUpdatedAt(Instant.now());
        return streakRepository.save(streak);
    }

    @Transactional
    public UserGreenStreak recomputeStreakFromDates(UUID userId, List<LocalDate> sortedDistinctDates) {
        streakRepository.insertIfNotExists(userId);
        UserGreenStreak streak = streakRepository.findByIdWithLock(userId)
                .or(() -> streakRepository.findById(userId))
                .orElseGet(() -> new UserGreenStreak(userId));
        if (sortedDistinctDates == null || sortedDistinctDates.isEmpty()) {
            streak.setCurrentStreakDays(0);
            streak.setLongestStreakDays(0);
            streak.setTotalActiveDays(0);
            streak.setLastGreenTripDate(null);
            streak.setUpdatedAt(Instant.now());
            return streakRepository.save(streak);
        }

        int longest = 1;
        int running = 1;
        for (int i = 1; i < sortedDistinctDates.size(); i++) {
            if (sortedDistinctDates.get(i).equals(sortedDistinctDates.get(i - 1).plusDays(1))) {
                running++;
                longest = Math.max(longest, running);
            } else {
                running = 1;
            }
        }

        LocalDate latest = sortedDistinctDates.get(sortedDistinctDates.size() - 1);
        LocalDate today = LocalDate.now(VN_ZONE);
        int current = (latest.equals(today) || latest.equals(today.minusDays(1))) ? running : 0;

        streak.setCurrentStreakDays(current);
        streak.setLongestStreakDays(Math.max(longest, streak.getLongestStreakDays()));
        streak.setTotalActiveDays(sortedDistinctDates.size());
        streak.setLastGreenTripDate(latest);
        streak.setUpdatedAt(Instant.now());
        return streakRepository.save(streak);
    }

    @Transactional
    public List<EcoBadge> evaluateAndUnlockBadges(UUID userId, String role) {
        GamificationStatsQueryService.UserGreenMetrics metrics = statsQueryService.getUserMetrics(userId, role);
        UserGreenStreak streak = streakRepository.findById(userId).orElse(null);
        int effectiveLongestStreak = streak != null
                ? Math.max(streak.getCurrentStreakDays(), streak.getLongestStreakDays())
                : 0;

        List<EcoBadge> activeBadges = badgeRepository.findByActiveTrueOrderByDisplayOrderAsc();
        Set<UUID> ownedBadgeIds = userBadgeRepository.findByUserIdOrderByUnlockedAtDesc(userId)
                .stream()
                .map(UserBadge::getBadgeId)
                .collect(Collectors.toSet());

        List<EcoBadge> newlyUnlocked = new ArrayList<>();
        for (EcoBadge badge : activeBadges) {
            if (!isBadgeApplicableToRole(badge.getTargetRole(), role)) {
                continue;
            }
            if (ownedBadgeIds.contains(badge.getId())) {
                continue;
            }
            BigDecimal currentValue = resolveMetricValue(badge.getMetricType(), metrics, effectiveLongestStreak);
            if (currentValue.compareTo(badge.getThresholdValue()) >= 0) {
                int inserted = userBadgeRepository.insertIfNotExists(userId, badge.getId(), currentValue);
                if (inserted > 0) {
                    newlyUnlocked.add(badge);
                    log.info("[Gamification] Unlocked badge {} for user {} (value={})", badge.getCode(), userId, currentValue);
                }
            }
        }
        return newlyUnlocked;
    }

    @Transactional
    public GamificationDtos.GamificationProfileDto syncAndGetProfile(UUID userId, String role) {
        GamificationStatsQueryService.UserGreenMetrics metrics = statsQueryService.getUserMetrics(userId, role);
        UserGreenStreak streak = recomputeStreakFromDates(userId, metrics.activeDates());
        evaluateAndUnlockBadges(userId, role);
        return buildProfileDto(userId, role, metrics, streak);
    }

    @Transactional
    public GamificationDtos.GamificationProfileDto getProfile(UUID userId, String role) {
        GamificationStatsQueryService.UserGreenMetrics metrics = statsQueryService.getUserMetrics(userId, role);
        UserGreenStreak streak = streakRepository.findById(userId).orElse(null);
        if (streak == null && !metrics.activeDates().isEmpty()) {
            streak = recomputeStreakFromDates(userId, metrics.activeDates());
        } else if (streak == null) {
            streak = new UserGreenStreak(userId);
        }
        if (metrics.totalTrips() > 0 && userBadgeRepository.countByUserId(userId) == 0) {
            evaluateAndUnlockBadges(userId, role);
        }
        return buildProfileDto(userId, role, metrics, streak);
    }

    @Transactional
    public List<GamificationDtos.BadgeItemDto> getUserBadges(UUID userId, String role) {
        GamificationStatsQueryService.UserGreenMetrics metrics = statsQueryService.getUserMetrics(userId, role);
        UserGreenStreak streak = streakRepository.findById(userId).orElse(null);
        if (streak == null && !metrics.activeDates().isEmpty()) {
            streak = recomputeStreakFromDates(userId, metrics.activeDates());
        }
        if (metrics.totalTrips() > 0 && userBadgeRepository.countByUserId(userId) == 0) {
            evaluateAndUnlockBadges(userId, role);
        }
        int effectiveStreak = streak != null
                ? Math.max(streak.getCurrentStreakDays(), streak.getLongestStreakDays())
                : 0;
        return buildBadgeItems(userId, role, metrics, effectiveStreak);
    }

    @Transactional(readOnly = true)
    public List<GamificationDtos.AdminBadgeStatDto> getAdminBadgeStats() {
        List<EcoBadge> allBadges = badgeRepository.findByActiveTrueOrderByDisplayOrderAsc();
        Map<UUID, Long> countMap = new HashMap<>();
        for (Object[] row : userBadgeRepository.countUnlocksGroupByBadgeId()) {
            countMap.put((UUID) row[0], ((Number) row[1]).longValue());
        }
        return allBadges.stream()
                .map(b -> new GamificationDtos.AdminBadgeStatDto(
                        b.getId(), b.getCode(), b.getName(), b.getTier(), b.getCategory(),
                        b.getTargetRole(), b.getThresholdValue(),
                        countMap.getOrDefault(b.getId(), 0L)
                ))
                .toList();
    }

    private GamificationDtos.GamificationProfileDto buildProfileDto(UUID userId, String role,
                                                                    GamificationStatsQueryService.UserGreenMetrics metrics,
                                                                    UserGreenStreak streak) {
        int effectiveStreak = Math.max(streak.getCurrentStreakDays(), streak.getLongestStreakDays());
        List<GamificationDtos.BadgeItemDto> allBadges = buildBadgeItems(userId, role, metrics, effectiveStreak);
        List<GamificationDtos.BadgeItemDto> unlockedBadges = allBadges.stream()
                .filter(GamificationDtos.BadgeItemDto::unlocked)
                .sorted(Comparator.comparing(GamificationDtos.BadgeItemDto::unlockedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();

        BigDecimal lifetimeGrams = metrics.totalCo2SavedGrams().setScale(2, RoundingMode.HALF_UP);
        BigDecimal lifetimeKg = lifetimeGrams.divide(BigDecimal.valueOf(1000), 3, RoundingMode.HALF_UP);
        String tier = LeaderboardService.resolveGreenTier(lifetimeGrams);
        String tierLabel = LeaderboardService.resolveGreenTierLabel(tier);
        BigDecimal nextTierGrams = LeaderboardService.resolveNextTierThresholdGrams(lifetimeGrams);
        double tierProgress = nextTierGrams.compareTo(BigDecimal.ZERO) > 0
                ? Math.min(100.0, lifetimeGrams.multiply(BigDecimal.valueOf(100))
                        .divide(nextTierGrams, 1, RoundingMode.HALF_UP).doubleValue())
                : 100.0;

        String roleBucket = (role != null && role.toUpperCase().contains("DRIVER")) ? "DRIVER" : "CUSTOMER";
        LeaderboardService.UserRankSnapshot weeklySnap = leaderboardService.getUserRankSnapshot(userId, "WEEKLY", roleBucket);
        LeaderboardService.UserRankSnapshot monthlySnap = leaderboardService.getUserRankSnapshot(userId, "MONTHLY", roleBucket);

        LocalDate today = LocalDate.now(VN_ZONE);
        LocalDate lastDate = streak.getLastGreenTripDate();
        boolean activeToday = lastDate != null && lastDate.equals(today);
        int displayCurrentStreak = (lastDate != null && (lastDate.equals(today) || lastDate.equals(today.minusDays(1))))
                ? streak.getCurrentStreakDays()
                : 0;

        GamificationDtos.GreenStreakDto streakDto = new GamificationDtos.GreenStreakDto(
                displayCurrentStreak,
                streak.getLongestStreakDays(),
                streak.getTotalActiveDays(),
                lastDate,
                activeToday
        );

        return new GamificationDtos.GamificationProfileDto(
                userId,
                role,
                tier,
                tierLabel,
                lifetimeGrams,
                lifetimeKg,
                nextTierGrams,
                tierProgress,
                metrics.totalTrips(),
                metrics.totalDistanceKm().setScale(2, RoundingMode.HALF_UP),
                unlockedBadges.size(),
                allBadges.size(),
                streakDto,
                weeklySnap.rank(),
                monthlySnap.rank(),
                weeklySnap.co2SavedGrams(),
                monthlySnap.co2SavedGrams(),
                unlockedBadges.stream().limit(4).toList()
        );
    }

    private List<GamificationDtos.BadgeItemDto> buildBadgeItems(UUID userId, String role,
                                                                GamificationStatsQueryService.UserGreenMetrics metrics,
                                                                int effectiveStreak) {
        List<EcoBadge> activeBadges = badgeRepository.findByActiveTrueOrderByDisplayOrderAsc();
        Map<UUID, UserBadge> ownedMap = userBadgeRepository.findByUserIdOrderByUnlockedAtDesc(userId)
                .stream()
                .collect(Collectors.toMap(UserBadge::getBadgeId, ub -> ub, (a, b) -> a));

        List<GamificationDtos.BadgeItemDto> result = new ArrayList<>();
        for (EcoBadge b : activeBadges) {
            if (!isBadgeApplicableToRole(b.getTargetRole(), role)) {
                continue;
            }
            UserBadge ub = ownedMap.get(b.getId());
            BigDecimal currentVal = resolveMetricValue(b.getMetricType(), metrics, effectiveStreak);
            double progress = b.getThresholdValue().compareTo(BigDecimal.ZERO) > 0
                    ? Math.min(100.0, currentVal.multiply(BigDecimal.valueOf(100))
                            .divide(b.getThresholdValue(), 1, RoundingMode.HALF_UP).doubleValue())
                    : 100.0;
            boolean unlocked = ub != null;
            if (unlocked) {
                progress = 100.0;
            }
            result.add(new GamificationDtos.BadgeItemDto(
                    b.getId(), b.getCode(), b.getName(), b.getDescription(),
                    b.getIconKey(), b.getCategory(), b.getTargetRole(), b.getMetricType(),
                    b.getThresholdValue(), currentVal.setScale(2, RoundingMode.HALF_UP),
                    progress, b.getTier(), unlocked,
                    ub != null ? ub.getUnlockedAt() : null
            ));
        }
        return result;
    }

    private boolean isBadgeApplicableToRole(String targetRole, String userRole) {
        if (targetRole == null || "ALL".equalsIgnoreCase(targetRole)) return true;
        if (userRole == null) return "CUSTOMER".equalsIgnoreCase(targetRole);
        boolean isDriver = userRole.toUpperCase().contains("DRIVER");
        if (isDriver) return "DRIVER".equalsIgnoreCase(targetRole);
        return "CUSTOMER".equalsIgnoreCase(targetRole);
    }

    private BigDecimal resolveMetricValue(String metricType, GamificationStatsQueryService.UserGreenMetrics metrics, int streakDays) {
        return switch (metricType) {
            case "TOTAL_TRIPS" -> BigDecimal.valueOf(metrics.totalTrips());
            case "TOTAL_CO2_GRAMS" -> metrics.totalCo2SavedGrams();
            case "TOTAL_DISTANCE_KM" -> metrics.totalDistanceKm();
            case "STREAK_DAYS" -> BigDecimal.valueOf(streakDays);
            case "TREE_REDEMPTIONS" -> BigDecimal.valueOf(metrics.treeRedemptions());
            default -> BigDecimal.ZERO;
        };
    }

    private void notifyNewlyUnlockedBadges(UUID userId, UUID tripId, List<EcoBadge> newlyUnlocked) {
        if (messagingTemplate == null || newlyUnlocked == null || newlyUnlocked.isEmpty()) {
            return;
        }
        for (EcoBadge badge : newlyUnlocked) {
            try {
                Map<String, Object> payload = new HashMap<>();
                payload.put("event", "BADGE_UNLOCKED");
                payload.put("badgeCode", badge.getCode());
                payload.put("badgeName", badge.getName());
                payload.put("badgeTier", badge.getTier());
                payload.put("iconKey", badge.getIconKey());
                payload.put("tripId", tripId != null ? tripId.toString() : null);
                payload.put("unlockedAt", Instant.now().toString());
                messagingTemplate.convertAndSendToUser(userId.toString(), "/queue/gamification", payload);
            } catch (Exception ignored) {}
        }
    }
}
