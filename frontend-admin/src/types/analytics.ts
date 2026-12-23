export interface AdminExecutiveOverview {
  period: string;
  periodLabel: string;
  totalCo2SavedKg: number;
  totalCo2SavedTons: number;
  co2GrowthPercent: number;
  treeAbsorptionDaysEquiv: number;
  ledBulbHoursEquiv: number;
  totalCompletedTrips: number;
  totalRequestedTrips: number;
  matchRatePercent: number;
  avgMatchTimeSeconds: number;
  onlineDriversCount: number;
  onlineMotorbikesCount: number;
  onlineCars4Count: number;
  onlineCars7Count: number;
  totalRegisteredVehicles: number;
  approvedDriversCount: number;
  pendingKycDriversCount: number;
  totalGmvVnd: number;
  totalPccIssued: number;
  totalEcoPointsIssued: number;
  activeGridEmissionFactorGco2Kwh: number;
  emissionFactorReference: string;
}

export interface AdminCarbonTrendPoint {
  label: string;
  dateKey: string;
  baselineGasolineCo2Kg: number;
  evEmittedCo2Kg: number;
  co2SavedKg: number;
  tripsCount: number;
  revenueVnd: number;
}

export interface FleetDistributionItem {
  vehicleType: string;
  label: string;
  registeredVehicles: number;
  onlineVehicles: number;
  completedTrips: number;
  totalDistanceKm: number;
  co2SavedKg: number;
  netCo2SavingPerKm: number;
  tripSharePercent: number;
}

export interface DistrictCarbonStat {
  district: string;
  lat: number;
  lng: number;
  tripsCount: number;
  totalDistanceKm: number;
  co2SavedKg: number;
  sharePercent: number;
}

export interface LeaderboardEntry {
  rank: number;
  userId: string;
  fullName: string;
  role: string;
  co2SavedGrams: number;
  co2SavedKg: number;
  totalTrips: number;
  greenTier: string;
  isCurrentUser: boolean;
}

export interface LeaderboardResponse {
  period: string;
  periodLabel: string;
  roleFilter: string;
  totalParticipants: number;
  entries: LeaderboardEntry[];
  currentUserEntry: LeaderboardEntry | null;
  nextRankGapGrams: number;
}

export interface AdminBadgeStat {
  badgeId: string;
  code: string;
  name: string;
  tier: string;
  category: string;
  targetRole: string;
  thresholdValue: number;
  unlockedCount: number;
}
