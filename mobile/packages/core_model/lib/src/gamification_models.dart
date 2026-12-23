// Sprint 7: Gamification (Leaderboard, Eco Badges, Green Streaks) & Personal ESG Report Models

int _gInt(dynamic v, [int fallback = 0]) {
  if (v is num) return v.toInt();
  return int.tryParse(v?.toString() ?? '') ?? fallback;
}

double _gDouble(dynamic v, [double fallback = 0.0]) {
  if (v is num) return v.toDouble();
  return double.tryParse(v?.toString() ?? '') ?? fallback;
}

class LeaderboardEntryModel {
  final int rank;
  final String userId;
  final String fullName;
  final String role;
  final double co2SavedGrams;
  final double co2SavedKg;
  final int totalTrips;
  final String greenTier;
  final bool isCurrentUser;

  const LeaderboardEntryModel({
    required this.rank,
    required this.userId,
    required this.fullName,
    required this.role,
    required this.co2SavedGrams,
    required this.co2SavedKg,
    required this.totalTrips,
    required this.greenTier,
    required this.isCurrentUser,
  });

  factory LeaderboardEntryModel.fromJson(Map<String, dynamic> json) {
    return LeaderboardEntryModel(
      rank: _gInt(json['rank']),
      userId: json['userId']?.toString() ?? '',
      fullName: json['fullName']?.toString() ?? 'Người dùng Xanh',
      role: json['role']?.toString() ?? 'ROLE_CUSTOMER',
      co2SavedGrams: _gDouble(json['co2SavedGrams']),
      co2SavedKg: _gDouble(json['co2SavedKg']),
      totalTrips: _gInt(json['totalTrips']),
      greenTier: json['greenTier']?.toString() ?? 'SEEDLING',
      isCurrentUser: json['isCurrentUser'] == true,
    );
  }
}

class LeaderboardResponseModel {
  final String period;
  final String periodLabel;
  final String roleFilter;
  final int totalParticipants;
  final List<LeaderboardEntryModel> entries;
  final LeaderboardEntryModel? currentUserEntry;
  final double nextRankGapGrams;

  const LeaderboardResponseModel({
    required this.period,
    required this.periodLabel,
    required this.roleFilter,
    required this.totalParticipants,
    required this.entries,
    this.currentUserEntry,
    required this.nextRankGapGrams,
  });

  factory LeaderboardResponseModel.fromJson(Map<String, dynamic> json) {
    final list = (json['entries'] as List<dynamic>?)
            ?.map((e) => LeaderboardEntryModel.fromJson(e as Map<String, dynamic>))
            .toList() ??
        [];
    return LeaderboardResponseModel(
      period: json['period']?.toString() ?? 'WEEKLY',
      periodLabel: json['periodLabel']?.toString() ?? '',
      roleFilter: json['roleFilter']?.toString() ?? 'CUSTOMER',
      totalParticipants: _gInt(json['totalParticipants']),
      entries: list,
      currentUserEntry: json['currentUserEntry'] is Map<String, dynamic>
          ? LeaderboardEntryModel.fromJson(json['currentUserEntry'] as Map<String, dynamic>)
          : null,
      nextRankGapGrams: _gDouble(json['nextRankGapGrams']),
    );
  }
}

class EcoBadgeModel {
  final String id;
  final String code;
  final String name;
  final String description;
  final String iconKey;
  final String category;
  final String targetRole;
  final String metricType;
  final double thresholdValue;
  final double currentValue;
  final double progressPercent;
  final String tier;
  final bool unlocked;
  final String? unlockedAt;

  const EcoBadgeModel({
    required this.id,
    required this.code,
    required this.name,
    required this.description,
    required this.iconKey,
    required this.category,
    required this.targetRole,
    required this.metricType,
    required this.thresholdValue,
    required this.currentValue,
    required this.progressPercent,
    required this.tier,
    required this.unlocked,
    this.unlockedAt,
  });

  factory EcoBadgeModel.fromJson(Map<String, dynamic> json) {
    return EcoBadgeModel(
      id: json['id']?.toString() ?? '',
      code: json['code']?.toString() ?? '',
      name: json['name']?.toString() ?? '',
      description: json['description']?.toString() ?? '',
      iconKey: json['iconKey']?.toString() ?? 'eco_seedling',
      category: json['category']?.toString() ?? 'TRIPS',
      targetRole: json['targetRole']?.toString() ?? 'ALL',
      metricType: json['metricType']?.toString() ?? 'TOTAL_TRIPS',
      thresholdValue: _gDouble(json['thresholdValue']),
      currentValue: _gDouble(json['currentValue']),
      progressPercent: _gDouble(json['progressPercent']),
      tier: json['tier']?.toString() ?? 'BRONZE',
      unlocked: json['unlocked'] == true,
      unlockedAt: json['unlockedAt']?.toString(),
    );
  }
}

class GreenStreakModel {
  final int currentStreakDays;
  final int longestStreakDays;
  final int totalActiveDays;
  final String? lastGreenTripDate;
  final bool activeToday;

  const GreenStreakModel({
    required this.currentStreakDays,
    required this.longestStreakDays,
    required this.totalActiveDays,
    this.lastGreenTripDate,
    required this.activeToday,
  });

  factory GreenStreakModel.fromJson(Map<String, dynamic> json) {
    return GreenStreakModel(
      currentStreakDays: _gInt(json['currentStreakDays']),
      longestStreakDays: _gInt(json['longestStreakDays']),
      totalActiveDays: _gInt(json['totalActiveDays']),
      lastGreenTripDate: json['lastGreenTripDate']?.toString(),
      activeToday: json['activeToday'] == true,
    );
  }
}

class GamificationProfileModel {
  final String userId;
  final String role;
  final String greenTier;
  final String greenTierLabel;
  final double lifetimeCo2SavedGrams;
  final double lifetimeCo2SavedKg;
  final double nextTierCo2Grams;
  final double tierProgressPercent;
  final int totalGreenTrips;
  final double totalDistanceKm;
  final int unlockedBadgesCount;
  final int totalBadgesCount;
  final GreenStreakModel streak;
  final int? weeklyRank;
  final int? monthlyRank;
  final double weeklyCo2SavedGrams;
  final double monthlyCo2SavedGrams;
  final List<EcoBadgeModel> recentBadges;

  const GamificationProfileModel({
    required this.userId,
    required this.role,
    required this.greenTier,
    required this.greenTierLabel,
    required this.lifetimeCo2SavedGrams,
    required this.lifetimeCo2SavedKg,
    required this.nextTierCo2Grams,
    required this.tierProgressPercent,
    required this.totalGreenTrips,
    required this.totalDistanceKm,
    required this.unlockedBadgesCount,
    required this.totalBadgesCount,
    required this.streak,
    this.weeklyRank,
    this.monthlyRank,
    required this.weeklyCo2SavedGrams,
    required this.monthlyCo2SavedGrams,
    required this.recentBadges,
  });

  factory GamificationProfileModel.fromJson(Map<String, dynamic> json) {
    final streakMap = json['streak'] is Map<String, dynamic>
        ? json['streak'] as Map<String, dynamic>
        : <String, dynamic>{};
    final badges = (json['recentBadges'] as List<dynamic>?)
            ?.map((e) => EcoBadgeModel.fromJson(e as Map<String, dynamic>))
            .toList() ??
        [];
    return GamificationProfileModel(
      userId: json['userId']?.toString() ?? '',
      role: json['role']?.toString() ?? 'ROLE_CUSTOMER',
      greenTier: json['greenTier']?.toString() ?? 'SEEDLING',
      greenTierLabel: json['greenTierLabel']?.toString() ?? 'Mầm Xanh Khởi đầu',
      lifetimeCo2SavedGrams: _gDouble(json['lifetimeCo2SavedGrams']),
      lifetimeCo2SavedKg: _gDouble(json['lifetimeCo2SavedKg']),
      nextTierCo2Grams: _gDouble(json['nextTierCo2Grams'], 1000.0),
      tierProgressPercent: _gDouble(json['tierProgressPercent']),
      totalGreenTrips: _gInt(json['totalGreenTrips']),
      totalDistanceKm: _gDouble(json['totalDistanceKm']),
      unlockedBadgesCount: _gInt(json['unlockedBadgesCount']),
      totalBadgesCount: _gInt(json['totalBadgesCount']),
      streak: GreenStreakModel.fromJson(streakMap),
      weeklyRank: json['weeklyRank'] != null ? _gInt(json['weeklyRank']) : null,
      monthlyRank: json['monthlyRank'] != null ? _gInt(json['monthlyRank']) : null,
      weeklyCo2SavedGrams: _gDouble(json['weeklyCo2SavedGrams']),
      monthlyCo2SavedGrams: _gDouble(json['monthlyCo2SavedGrams']),
      recentBadges: badges,
    );
  }
}

class ReportTimeSeriesPointModel {
  final String label;
  final String dateKey;
  final int tripsCount;
  final double distanceKm;
  final double co2SavedGrams;
  final double baselineGasolineGrams;
  final double evEmittedGrams;

  const ReportTimeSeriesPointModel({
    required this.label,
    required this.dateKey,
    required this.tripsCount,
    required this.distanceKm,
    required this.co2SavedGrams,
    required this.baselineGasolineGrams,
    required this.evEmittedGrams,
  });

  factory ReportTimeSeriesPointModel.fromJson(Map<String, dynamic> json) {
    return ReportTimeSeriesPointModel(
      label: json['label']?.toString() ?? '',
      dateKey: json['dateKey']?.toString() ?? '',
      tripsCount: _gInt(json['tripsCount']),
      distanceKm: _gDouble(json['distanceKm']),
      co2SavedGrams: _gDouble(json['co2SavedGrams']),
      baselineGasolineGrams: _gDouble(json['baselineGasolineGrams']),
      evEmittedGrams: _gDouble(json['evEmittedGrams']),
    );
  }
}

class VehicleBreakdownModel {
  final String vehicleType;
  final String vehicleLabel;
  final int tripsCount;
  final double distanceKm;
  final double co2SavedGrams;
  final double sharePercent;

  const VehicleBreakdownModel({
    required this.vehicleType,
    required this.vehicleLabel,
    required this.tripsCount,
    required this.distanceKm,
    required this.co2SavedGrams,
    required this.sharePercent,
  });

  factory VehicleBreakdownModel.fromJson(Map<String, dynamic> json) {
    return VehicleBreakdownModel(
      vehicleType: json['vehicleType']?.toString() ?? '',
      vehicleLabel: json['vehicleLabel']?.toString() ?? 'Xe điện',
      tripsCount: _gInt(json['tripsCount']),
      distanceKm: _gDouble(json['distanceKm']),
      co2SavedGrams: _gDouble(json['co2SavedGrams']),
      sharePercent: _gDouble(json['sharePercent']),
    );
  }
}

class PersonalEsgReportModel {
  final String period;
  final String periodLabel;
  final String role;
  final String fromDate;
  final String toDate;
  final int totalTrips;
  final double totalDistanceKm;
  final double totalCo2SavedGrams;
  final double totalCo2SavedKg;
  final double baselineGasolineCo2Grams;
  final double evEmittedCo2Grams;
  final double treeAbsorptionDaysEquiv;
  final double ledBulbHoursEquiv;
  final double smartphoneChargesEquiv;
  final double totalPccEarned;
  final int totalEcoPointsEarned;
  final double totalFareVnd;
  final double previousPeriodCo2SavedGrams;
  final double co2GrowthPercent;
  final double tripsGrowthPercent;
  final List<ReportTimeSeriesPointModel> timeSeries;
  final List<VehicleBreakdownModel> vehicleBreakdown;

  const PersonalEsgReportModel({
    required this.period,
    required this.periodLabel,
    required this.role,
    required this.fromDate,
    required this.toDate,
    required this.totalTrips,
    required this.totalDistanceKm,
    required this.totalCo2SavedGrams,
    required this.totalCo2SavedKg,
    required this.baselineGasolineCo2Grams,
    required this.evEmittedCo2Grams,
    required this.treeAbsorptionDaysEquiv,
    required this.ledBulbHoursEquiv,
    required this.smartphoneChargesEquiv,
    required this.totalPccEarned,
    required this.totalEcoPointsEarned,
    required this.totalFareVnd,
    required this.previousPeriodCo2SavedGrams,
    required this.co2GrowthPercent,
    required this.tripsGrowthPercent,
    required this.timeSeries,
    required this.vehicleBreakdown,
  });

  factory PersonalEsgReportModel.fromJson(Map<String, dynamic> json) {
    final series = (json['timeSeries'] as List<dynamic>?)
            ?.map((e) => ReportTimeSeriesPointModel.fromJson(e as Map<String, dynamic>))
            .toList() ??
        [];
    final breakdown = (json['vehicleBreakdown'] as List<dynamic>?)
            ?.map((e) => VehicleBreakdownModel.fromJson(e as Map<String, dynamic>))
            .toList() ??
        [];
    return PersonalEsgReportModel(
      period: json['period']?.toString() ?? 'WEEKLY',
      periodLabel: json['periodLabel']?.toString() ?? '',
      role: json['role']?.toString() ?? 'ROLE_CUSTOMER',
      fromDate: json['fromDate']?.toString() ?? '',
      toDate: json['toDate']?.toString() ?? '',
      totalTrips: _gInt(json['totalTrips']),
      totalDistanceKm: _gDouble(json['totalDistanceKm']),
      totalCo2SavedGrams: _gDouble(json['totalCo2SavedGrams']),
      totalCo2SavedKg: _gDouble(json['totalCo2SavedKg']),
      baselineGasolineCo2Grams: _gDouble(json['baselineGasolineCo2Grams']),
      evEmittedCo2Grams: _gDouble(json['evEmittedCo2Grams']),
      treeAbsorptionDaysEquiv: _gDouble(json['treeAbsorptionDaysEquiv']),
      ledBulbHoursEquiv: _gDouble(json['ledBulbHoursEquiv']),
      smartphoneChargesEquiv: _gDouble(json['smartphoneChargesEquiv']),
      totalPccEarned: _gDouble(json['totalPccEarned']),
      totalEcoPointsEarned: _gInt(json['totalEcoPointsEarned']),
      totalFareVnd: _gDouble(json['totalFareVnd']),
      previousPeriodCo2SavedGrams: _gDouble(json['previousPeriodCo2SavedGrams']),
      co2GrowthPercent: _gDouble(json['co2GrowthPercent']),
      tripsGrowthPercent: _gDouble(json['tripsGrowthPercent']),
      timeSeries: series,
      vehicleBreakdown: breakdown,
    );
  }
}
