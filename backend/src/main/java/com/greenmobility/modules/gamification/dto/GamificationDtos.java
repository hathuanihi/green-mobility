package com.greenmobility.modules.gamification.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class GamificationDtos {

    private GamificationDtos() {}

    public record LeaderboardEntryDto(
            int rank,
            UUID userId,
            String fullName,
            String role,
            BigDecimal co2SavedGrams,
            BigDecimal co2SavedKg,
            long totalTrips,
            String greenTier,
            boolean isCurrentUser
    ) {}

    public record LeaderboardResponseDto(
            String period,        // WEEKLY, MONTHLY, ALL_TIME
            String periodLabel,   // e.g. "2026-W52", "2026-12", "ALL_TIME"
            String roleFilter,    // CUSTOMER, DRIVER, ALL
            int totalParticipants,
            List<LeaderboardEntryDto> entries,
            LeaderboardEntryDto currentUserEntry,
            BigDecimal nextRankGapGrams
    ) {}

    public record BadgeItemDto(
            UUID id,
            String code,
            String name,
            String description,
            String iconKey,
            String category,
            String targetRole,
            String metricType,
            BigDecimal thresholdValue,
            BigDecimal currentValue,
            double progressPercent,
            String tier,
            boolean unlocked,
            Instant unlockedAt
    ) {}

    public record GreenStreakDto(
            int currentStreakDays,
            int longestStreakDays,
            int totalActiveDays,
            LocalDate lastGreenTripDate,
            boolean activeToday
    ) {}

    public record GamificationProfileDto(
            UUID userId,
            String role,
            String greenTier,
            String greenTierLabel,
            BigDecimal lifetimeCo2SavedGrams,
            BigDecimal lifetimeCo2SavedKg,
            BigDecimal nextTierCo2Grams,
            double tierProgressPercent,
            long totalGreenTrips,
            BigDecimal totalDistanceKm,
            int unlockedBadgesCount,
            int totalBadgesCount,
            GreenStreakDto streak,
            Integer weeklyRank,
            Integer monthlyRank,
            BigDecimal weeklyCo2SavedGrams,
            BigDecimal monthlyCo2SavedGrams,
            List<BadgeItemDto> recentBadges
    ) {}

    public record AdminBadgeStatDto(
            UUID badgeId,
            String code,
            String name,
            String tier,
            String category,
            String targetRole,
            BigDecimal thresholdValue,
            long unlockedCount
    ) {}
}
