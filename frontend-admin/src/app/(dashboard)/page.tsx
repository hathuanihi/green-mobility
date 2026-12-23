"use client";

import React, { useCallback, useEffect, useState } from "react";
import Link from "next/link";
import {
  Car,
  Leaf,
  Activity,
  Trees,
  CheckCircle2,
  Users,
  ArrowRight,
  ShieldCheck,
  RefreshCw,
  Download,
  Trophy,
  TrendingUp,
  Coins,
  MapPin,
  Lightbulb,
} from "lucide-react";
import {
  AreaChart,
  Area,
  XAxis,
  YAxis,
  CartesianGrid,
  Tooltip,
  ResponsiveContainer,
  PieChart,
  Pie,
  Cell,
  BarChart,
  Bar,
  Legend,
} from "recharts";
import Header from "@/components/layout/Header";
import apiClient from "@/lib/api";
import type {
  AdminExecutiveOverview,
  AdminCarbonTrendPoint,
  FleetDistributionItem,
  DistrictCarbonStat,
  LeaderboardResponse,
} from "@/types/analytics";

type PeriodKey = "WEEKLY" | "MONTHLY" | "YEARLY" | "ALL_TIME";

const PERIOD_OPTIONS: { key: PeriodKey; label: string }[] = [
  { key: "WEEKLY", label: "7 ngày" },
  { key: "MONTHLY", label: "Tháng này" },
  { key: "YEARLY", label: "Năm nay" },
  { key: "ALL_TIME", label: "Toàn thời gian" },
];

const PIE_COLORS = ["#10B981", "#06B6D4", "#F59E0B"];

function formatNumber(n: number, digits = 0): string {
  return new Intl.NumberFormat("vi-VN", {
    minimumFractionDigits: digits,
    maximumFractionDigits: digits,
  }).format(n || 0);
}

function formatVnd(n: number): string {
  if (n >= 1_000_000_000) return `${(n / 1_000_000_000).toFixed(2)} tỷ đ`;
  if (n >= 1_000_000) return `${(n / 1_000_000).toFixed(1)} tr đ`;
  return `${formatNumber(n)} đ`;
}

function tierBadge(tier: string): { label: string; cls: string } {
  switch (tier) {
    case "PLATINUM_NET_ZERO":
      return { label: "Bạch kim", cls: "bg-cyan-500/15 text-cyan-300 border-cyan-500/30" };
    case "GOLD_ECO_WARRIOR":
      return { label: "Vàng", cls: "bg-amber-500/15 text-amber-300 border-amber-500/30" };
    case "SILVER_ECO":
      return { label: "Bạc", cls: "bg-slate-400/15 text-slate-200 border-slate-400/30" };
    case "BRONZE_ECO":
      return { label: "Đồng", cls: "bg-orange-500/15 text-orange-300 border-orange-500/30" };
    default:
      return { label: "Mầm Xanh", cls: "bg-emerald-500/15 text-emerald-300 border-emerald-500/30" };
  }
}

export default function AdminDashboardPage() {
  const [period, setPeriod] = useState<PeriodKey>("ALL_TIME");
  const [lbRole, setLbRole] = useState<"CUSTOMER" | "DRIVER">("CUSTOMER");
  const [loading, setLoading] = useState(true);
  const [exporting, setExporting] = useState(false);

  const [overview, setOverview] = useState<AdminExecutiveOverview | null>(null);
  const [trend, setTrend] = useState<AdminCarbonTrendPoint[]>([]);
  const [fleet, setFleet] = useState<FleetDistributionItem[]>([]);
  const [districts, setDistricts] = useState<DistrictCarbonStat[]>([]);
  const [leaderboard, setLeaderboard] = useState<LeaderboardResponse | null>(null);

  const fetchData = useCallback(async (selectedPeriod: PeriodKey, selectedRole: "CUSTOMER" | "DRIVER") => {
    setLoading(true);
    try {
      const trendPeriod = selectedPeriod === "ALL_TIME" ? "MONTHLY" : selectedPeriod;
      const lbPeriod = selectedPeriod === "YEARLY" ? "ALL_TIME" : selectedPeriod;

      const [ovRes, trRes, flRes, dtRes, lbRes] = await Promise.all([
        apiClient.get(`/admin/analytics/overview?period=${selectedPeriod}`),
        apiClient.get(`/admin/analytics/carbon-trend?period=${trendPeriod}`),
        apiClient.get(`/admin/analytics/fleet-distribution?period=${selectedPeriod}`),
        apiClient.get(`/admin/analytics/districts?period=${selectedPeriod}`),
        apiClient.get(`/admin/analytics/leaderboard?period=${lbPeriod}&role=${selectedRole}&limit=5`),
      ]);

      if (ovRes.data?.success) setOverview(ovRes.data.data);
      if (trRes.data?.success) setTrend(trRes.data.data || []);
      if (flRes.data?.success) setFleet(flRes.data.data || []);
      if (dtRes.data?.success) setDistricts(dtRes.data.data || []);
      if (lbRes.data?.success) setLeaderboard(lbRes.data.data);
    } catch (err) {
      console.error("Failed to fetch admin executive analytics:", err);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    fetchData(period, lbRole);
  }, [period, lbRole, fetchData]);

  const handleExportCsv = async () => {
    setExporting(true);
    try {
      const res = await apiClient.get(`/admin/analytics/esg-export?period=${period}`, {
        responseType: "blob",
      });
      const url = window.URL.createObjectURL(new Blob([res.data], { type: "text/csv;charset=utf-8;" }));
      const link = document.createElement("a");
      link.href = url;
      link.setAttribute("download", `green-mobility-esg-${period.toLowerCase()}.csv`);
      document.body.appendChild(link);
      link.click();
      link.remove();
      window.URL.revokeObjectURL(url);
    } catch (err) {
      console.error("Failed to export ESG CSV:", err);
    } finally {
      setExporting(false);
    }
  };

  const co2Display =
    (overview?.totalCo2SavedKg ?? 0) >= 1000
      ? { value: formatNumber(overview?.totalCo2SavedTons ?? 0, 3), unit: "tấn" }
      : { value: formatNumber(overview?.totalCo2SavedKg ?? 0, 2), unit: "kg" };

  const pieData = fleet
    .filter((f) => f.completedTrips > 0 || f.registeredVehicles > 0)
    .map((f) => ({
      name: f.label,
      value: f.completedTrips > 0 ? f.completedTrips : f.registeredVehicles,
      co2Kg: f.co2SavedKg,
    }));

  return (
    <div className="max-w-7xl mx-auto space-y-6">
      <Header
        title="Trung tâm Điều hành & Báo cáo Carbon"
        description="Số liệu trực tiếp từ cơ sở dữ liệu vận hành, Redis GEO và hệ thống kiểm kê phát thải ESG Scope 3"
        actions={
          <div className="flex flex-wrap items-center gap-2">
            <button
              onClick={handleExportCsv}
              disabled={exporting}
              className="flex items-center gap-1.5 px-3.5 py-2 rounded-xl bg-slate-800 hover:bg-slate-700 text-slate-200 text-xs font-semibold border border-slate-700 transition disabled:opacity-50"
            >
              <Download className="w-3.5 h-3.5 text-cyan-400" />
              <span>{exporting ? "Đang xuất..." : "Xuất ESG CSV"}</span>
            </button>
            <button
              onClick={() => fetchData(period, lbRole)}
              disabled={loading}
              className="flex items-center gap-1.5 px-3 py-2 rounded-xl bg-slate-800 hover:bg-slate-700 text-slate-200 text-xs font-semibold border border-slate-700 transition"
            >
              <RefreshCw className={`w-3.5 h-3.5 ${loading ? "animate-spin text-emerald-400" : ""}`} />
              <span>Làm mới</span>
            </button>
            <Link
              href="/drivers"
              className="flex items-center gap-2 px-4 py-2 rounded-xl bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-semibold shadow-lg shadow-emerald-950 transition"
            >
              <Users className="w-3.5 h-3.5" />
              <span>KYC Chờ duyệt ({overview?.pendingKycDriversCount ?? 0})</span>
              <ArrowRight className="w-3.5 h-3.5" />
            </Link>
          </div>
        }
      />

      {/* Period Filter Tabs */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="inline-flex items-center gap-1 p-1 rounded-xl bg-slate-900 border border-slate-800">
          {PERIOD_OPTIONS.map((opt) => (
            <button
              key={opt.key}
              onClick={() => setPeriod(opt.key)}
              className={`px-3.5 py-1.5 rounded-lg text-xs font-semibold transition ${
                period === opt.key
                  ? "bg-emerald-500/20 text-emerald-400 border border-emerald-500/30"
                  : "text-slate-400 hover:text-slate-200"
              }`}
            >
              {opt.label}
            </button>
          ))}
        </div>
        <Link
          href="/reports"
          className="text-xs font-semibold text-emerald-400 hover:text-emerald-300 flex items-center gap-1"
        >
          <Trophy className="w-3.5 h-3.5" />
          <span>Xem chi tiết Báo cáo ESG & Bảng xếp hạng</span>
          <ArrowRight className="w-3.5 h-3.5" />
        </Link>
      </div>

      {/* Live KPI Cards */}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-5 gap-4">
        <div className="p-5 rounded-2xl bg-slate-900 border border-slate-800 space-y-2 hover:border-emerald-500/40 transition">
          <div className="flex justify-between items-center text-slate-400">
            <span className="text-[11px] font-semibold uppercase tracking-wider">Tổng CO2 Đã Giảm</span>
            <div className="w-8 h-8 rounded-lg bg-emerald-500/10 flex items-center justify-center text-emerald-400">
              <Leaf className="w-4 h-4" />
            </div>
          </div>
          <p className="text-2xl font-extrabold text-white">
            {co2Display.value} <span className="text-sm font-medium text-emerald-400">{co2Display.unit}</span>
          </p>
          <p className={`text-xs font-medium ${(overview?.co2GrowthPercent ?? 0) >= 0 ? "text-emerald-400" : "text-rose-400"}`}>
            {(overview?.co2GrowthPercent ?? 0) >= 0 ? "+" : ""}
            {formatNumber(overview?.co2GrowthPercent ?? 0, 1)}% so với kỳ trước
          </p>
        </div>

        <div className="p-5 rounded-2xl bg-slate-900 border border-slate-800 space-y-2 hover:border-cyan-500/40 transition">
          <div className="flex justify-between items-center text-slate-400">
            <span className="text-[11px] font-semibold uppercase tracking-wider">Quy đổi Môi trường</span>
            <div className="w-8 h-8 rounded-lg bg-cyan-500/10 flex items-center justify-center text-cyan-400">
              <Trees className="w-4 h-4" />
            </div>
          </div>
          <p className="text-2xl font-extrabold text-white">
            {formatNumber(overview?.treeAbsorptionDaysEquiv ?? 0, 1)}{" "}
            <span className="text-sm font-medium text-cyan-400">ngày cây</span>
          </p>
          <p className="text-xs text-slate-400 flex items-center gap-1">
            <Lightbulb className="w-3 h-3 text-amber-400" />
            {formatNumber(overview?.ledBulbHoursEquiv ?? 0, 0)} giờ đèn LED 10W
          </p>
        </div>

        <div className="p-5 rounded-2xl bg-slate-900 border border-slate-800 space-y-2 hover:border-amber-500/40 transition">
          <div className="flex justify-between items-center text-slate-400">
            <span className="text-[11px] font-semibold uppercase tracking-wider">Chuyến Xe Xanh</span>
            <div className="w-8 h-8 rounded-lg bg-amber-500/10 flex items-center justify-center text-amber-400">
              <Car className="w-4 h-4" />
            </div>
          </div>
          <p className="text-2xl font-extrabold text-white">
            {formatNumber(overview?.totalCompletedTrips ?? 0)}
          </p>
          <p className="text-xs text-slate-400">
            Ghép thành công: <span className="text-emerald-400 font-semibold">{formatNumber(overview?.matchRatePercent ?? 0, 1)}%</span>
            {" • "}TB {formatNumber(overview?.avgMatchTimeSeconds ?? 0, 1)}s
          </p>
        </div>

        <div className="p-5 rounded-2xl bg-slate-900 border border-slate-800 space-y-2 hover:border-indigo-500/40 transition">
          <div className="flex justify-between items-center text-slate-400">
            <span className="text-[11px] font-semibold uppercase tracking-wider">Đội xe Trực tuyến</span>
            <div className="w-8 h-8 rounded-lg bg-indigo-500/10 flex items-center justify-center text-indigo-400">
              <Activity className="w-4 h-4" />
            </div>
          </div>
          <p className="text-2xl font-extrabold text-white">
            {formatNumber(overview?.onlineDriversCount ?? 0)}
            <span className="text-sm font-normal text-slate-400"> / {formatNumber(overview?.totalRegisteredVehicles ?? 0)}</span>
          </p>
          <p className="text-xs text-slate-400">
            {overview?.onlineMotorbikesCount ?? 0} Xe máy • {(overview?.onlineCars4Count ?? 0) + (overview?.onlineCars7Count ?? 0)} Ô tô
          </p>
        </div>

        <div className="p-5 rounded-2xl bg-slate-900 border border-slate-800 space-y-2 hover:border-emerald-500/40 transition">
          <div className="flex justify-between items-center text-slate-400">
            <span className="text-[11px] font-semibold uppercase tracking-wider">GMV & Tín chỉ PCC</span>
            <div className="w-8 h-8 rounded-lg bg-emerald-500/10 flex items-center justify-center text-emerald-400">
              <Coins className="w-4 h-4" />
            </div>
          </div>
          <p className="text-2xl font-extrabold text-white">
            {formatVnd(overview?.totalGmvVnd ?? 0)}
          </p>
          <p className="text-xs text-cyan-400 font-medium">
            {formatNumber(overview?.totalPccIssued ?? 0, 4)} PCC • {formatNumber(overview?.totalEcoPointsIssued ?? 0)} PTS
          </p>
        </div>
      </div>

      {/* Main Charts Row: Carbon Offset Trend + Fleet Distribution */}
      <div className="grid grid-cols-1 lg:grid-cols-3 gap-6">
        <div className="p-6 rounded-2xl bg-slate-900/70 border border-slate-800 lg:col-span-2 space-y-4">
          <div className="flex items-center justify-between">
            <div>
              <h3 className="font-semibold text-white flex items-center gap-2">
                <TrendingUp className="w-4 h-4 text-emerald-400" />
                Xu hướng Cắt giảm Phát thải CO2 (Baseline Xe xăng vs Xe điện EV)
              </h3>
              <p className="text-xs text-slate-400 mt-0.5">
                Đơn vị: kg CO2 • Dữ liệu tổng hợp thực tế từ TripImpactReceipt ({overview?.periodLabel ?? "Đang tải..."})
              </p>
            </div>
          </div>
          <div className="h-72 w-full">
            <ResponsiveContainer width="100%" height="100%">
              <AreaChart data={trend} margin={{ top: 10, right: 16, left: 0, bottom: 0 }}>
                <defs>
                  <linearGradient id="gradBaseline" x1="0" y1="0" x2="0" y2="1">
                    <stop offset="5%" stopColor="#94A3B8" stopOpacity={0.35} />
                    <stop offset="95%" stopColor="#94A3B8" stopOpacity={0} />
                  </linearGradient>
                  <linearGradient id="gradSaved" x1="0" y1="0" x2="0" y2="1">
                    <stop offset="5%" stopColor="#10B981" stopOpacity={0.5} />
                    <stop offset="95%" stopColor="#10B981" stopOpacity={0.02} />
                  </linearGradient>
                  <linearGradient id="gradEv" x1="0" y1="0" x2="0" y2="1">
                    <stop offset="5%" stopColor="#06B6D4" stopOpacity={0.35} />
                    <stop offset="95%" stopColor="#06B6D4" stopOpacity={0} />
                  </linearGradient>
                </defs>
                <CartesianGrid strokeDasharray="3 3" stroke="#1E293B" />
                <XAxis dataKey="label" stroke="#64748B" fontSize={11} />
                <YAxis stroke="#64748B" fontSize={11} unit=" kg" />
                <Tooltip
                  contentStyle={{
                    backgroundColor: "#0F172A",
                    borderColor: "#334155",
                    borderRadius: "12px",
                    fontSize: "12px",
                  }}
                />
                <Legend wrapperStyle={{ fontSize: "12px" }} />
                <Area
                  type="monotone"
                  dataKey="baselineGasolineCo2Kg"
                  name="Baseline Xe xăng (kg)"
                  stroke="#94A3B8"
                  fill="url(#gradBaseline)"
                  strokeWidth={2}
                />
                <Area
                  type="monotone"
                  dataKey="evEmittedCo2Kg"
                  name="Phát thải EV gián tiếp (kg)"
                  stroke="#06B6D4"
                  fill="url(#gradEv)"
                  strokeWidth={2}
                />
                <Area
                  type="monotone"
                  dataKey="co2SavedKg"
                  name="CO2 Cắt giảm ròng (kg)"
                  stroke="#10B981"
                  fill="url(#gradSaved)"
                  strokeWidth={2.5}
                />
              </AreaChart>
            </ResponsiveContainer>
          </div>
        </div>

        {/* Fleet Pie & Grid Factor Card */}
        <div className="p-6 rounded-2xl bg-slate-900/70 border border-slate-800 space-y-4 flex flex-col justify-between">
          <div>
            <h3 className="font-semibold text-white">Cơ cấu Đội xe Điện</h3>
            <p className="text-xs text-slate-400 mt-0.5">Theo chuyến đi hoàn thành & hệ số giảm 2024</p>
            <div className="h-44 w-full mt-2">
              {pieData.length > 0 ? (
                <ResponsiveContainer width="100%" height="100%">
                  <PieChart>
                    <Pie
                      data={pieData}
                      dataKey="value"
                      nameKey="name"
                      cx="50%"
                      cy="50%"
                      innerRadius={42}
                      outerRadius={68}
                      paddingAngle={3}
                    >
                      {pieData.map((_, idx) => (
                        <Cell key={idx} fill={PIE_COLORS[idx % PIE_COLORS.length]} />
                      ))}
                    </Pie>
                    <Tooltip
                      contentStyle={{
                        backgroundColor: "#0F172A",
                        borderColor: "#334155",
                        borderRadius: "10px",
                        fontSize: "12px",
                      }}
                    />
                  </PieChart>
                </ResponsiveContainer>
              ) : (
                <div className="h-full flex items-center justify-center text-xs text-slate-500">
                  Chưa có dữ liệu chuyến xe trong kỳ
                </div>
              )}
            </div>
            <div className="space-y-2 mt-2">
              {fleet.map((item, idx) => (
                <div
                  key={item.vehicleType}
                  className="p-2.5 rounded-xl bg-slate-950 border border-slate-800/80 flex items-center justify-between text-xs"
                >
                  <div className="flex items-center gap-2">
                    <span
                      className="w-2.5 h-2.5 rounded-full shrink-0"
                      style={{ backgroundColor: PIE_COLORS[idx % PIE_COLORS.length] }}
                    />
                    <div>
                      <p className="font-semibold text-slate-200">{item.label}</p>
                      <p className="text-[11px] text-slate-400">
                        {item.completedTrips} chuyến • Giảm {formatNumber(item.netCo2SavingPerKm, 2)} g/km
                      </p>
                    </div>
                  </div>
                  <div className="text-right">
                    <p className="font-bold text-emerald-400">{formatNumber(item.co2SavedKg, 2)} kg</p>
                    <p className="text-[11px] text-slate-400">{formatNumber(item.tripSharePercent, 1)}%</p>
                  </div>
                </div>
              ))}
            </div>
          </div>

          <div className="p-3.5 rounded-xl bg-emerald-950/20 border border-emerald-800/30 space-y-1.5">
            <div className="flex items-center justify-between">
              <span className="flex items-center gap-1.5 text-emerald-400 font-semibold text-xs">
                <CheckCircle2 className="w-3.5 h-3.5" /> Hệ số Lưới điện VN 2024
              </span>
              <span className="text-sm font-extrabold text-white">
                {formatNumber(overview?.activeGridEmissionFactorGco2Kwh ?? 618.7, 2)}{" "}
                <span className="text-[11px] font-normal text-slate-400">g/kWh</span>
              </span>
            </div>
            <p className="text-[11px] text-slate-400">
              {overview?.emissionFactorReference || "Công văn 11232/BNNMT-BĐKH"}
            </p>
          </div>
        </div>
      </div>

      {/* Bottom Row: District Carbon Chart + Top Green Leaderboard */}
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
        {/* District Breakdown */}
        <div className="p-6 rounded-2xl bg-slate-900/70 border border-slate-800 space-y-4">
          <div className="flex items-center justify-between">
            <div>
              <h3 className="font-semibold text-white flex items-center gap-2">
                <MapPin className="w-4 h-4 text-cyan-400" />
                Phân bố CO2 Giảm theo Khu vực TP.HCM
              </h3>
              <p className="text-xs text-slate-400 mt-0.5">
                Tổng hợp từ tọa độ & địa chỉ đón khách của chuyến xe xanh hoàn thành
              </p>
            </div>
          </div>
          <div className="h-64 w-full">
            {districts.length > 0 ? (
              <ResponsiveContainer width="100%" height="100%">
                <BarChart data={districts.slice(0, 7)} layout="vertical" margin={{ top: 4, right: 20, left: 10, bottom: 4 }}>
                  <CartesianGrid strokeDasharray="3 3" stroke="#1E293B" horizontal={false} />
                  <XAxis type="number" stroke="#64748B" fontSize={11} unit=" kg" />
                  <YAxis type="category" dataKey="district" stroke="#94A3B8" fontSize={11} width={105} />
                  <Tooltip
                    contentStyle={{
                      backgroundColor: "#0F172A",
                      borderColor: "#334155",
                      borderRadius: "10px",
                      fontSize: "12px",
                    }}
                  />
                  <Bar dataKey="co2SavedKg" name="CO2 giảm (kg)" fill="#10B981" radius={[0, 6, 6, 0]} />
                </BarChart>
              </ResponsiveContainer>
            ) : (
              <div className="h-full flex items-center justify-center text-xs text-slate-500">
                Chưa có chuyến xe hoàn thành trong kỳ báo cáo này
              </div>
            )}
          </div>
        </div>

        {/* Top 5 Green Leaderboard */}
        <div className="p-6 rounded-2xl bg-slate-900/70 border border-slate-800 space-y-4">
          <div className="flex items-center justify-between">
            <div>
              <h3 className="font-semibold text-white flex items-center gap-2">
                <Trophy className="w-4 h-4 text-amber-400" />
                Top 5 Bảng xếp hạng Sống xanh
              </h3>
              <p className="text-xs text-slate-400 mt-0.5">
                Redis Sorted Set Realtime • {leaderboard?.totalParticipants ?? 0} thành viên tham gia
              </p>
            </div>
            <div className="inline-flex rounded-lg bg-slate-950 border border-slate-800 p-0.5 text-xs">
              <button
                onClick={() => setLbRole("CUSTOMER")}
                className={`px-2.5 py-1 rounded-md font-medium transition ${
                  lbRole === "CUSTOMER" ? "bg-emerald-500/20 text-emerald-400" : "text-slate-400"
                }`}
              >
                Khách hàng
              </button>
              <button
                onClick={() => setLbRole("DRIVER")}
                className={`px-2.5 py-1 rounded-md font-medium transition ${
                  lbRole === "DRIVER" ? "bg-emerald-500/20 text-emerald-400" : "text-slate-400"
                }`}
              >
                Tài xế
              </button>
            </div>
          </div>

          <div className="space-y-2.5">
            {leaderboard && leaderboard.entries.length > 0 ? (
              leaderboard.entries.map((entry) => {
                const badge = tierBadge(entry.greenTier);
                return (
                  <div
                    key={entry.userId}
                    className="p-3 rounded-xl bg-slate-950 border border-slate-800/80 flex items-center justify-between hover:border-slate-700 transition"
                  >
                    <div className="flex items-center gap-3 min-w-0">
                      <div
                        className={`w-8 h-8 rounded-lg flex items-center justify-center font-extrabold text-xs shrink-0 ${
                          entry.rank === 1
                            ? "bg-amber-500/20 text-amber-300 border border-amber-500/40"
                            : entry.rank === 2
                            ? "bg-slate-400/20 text-slate-200 border border-slate-400/40"
                            : entry.rank === 3
                            ? "bg-orange-500/20 text-orange-300 border border-orange-500/40"
                            : "bg-slate-800 text-slate-400"
                        }`}
                      >
                        #{entry.rank}
                      </div>
                      <div className="min-w-0">
                        <p className="text-sm font-semibold text-white truncate">{entry.fullName}</p>
                        <div className="flex items-center gap-2 mt-0.5">
                          <span className={`text-[10px] px-1.5 py-0.5 rounded border font-medium ${badge.cls}`}>
                            {badge.label}
                          </span>
                          <span className="text-[11px] text-slate-400">{entry.totalTrips} chuyến xanh</span>
                        </div>
                      </div>
                    </div>
                    <div className="text-right shrink-0">
                      <p className="text-sm font-bold text-emerald-400">
                        {formatNumber(entry.co2SavedKg, 2)} kg
                      </p>
                      <p className="text-[11px] text-slate-500">
                        {formatNumber(entry.co2SavedGrams, 0)} g CO2
                      </p>
                    </div>
                  </div>
                );
              })
            ) : (
              <div className="py-10 text-center text-xs text-slate-500">
                Chưa có dữ liệu bảng xếp hạng cho kỳ này
              </div>
            )}
          </div>

          <div className="pt-2 border-t border-slate-800/80 flex items-center justify-between text-xs text-slate-400">
            <span className="flex items-center gap-1.5">
              <ShieldCheck className="w-3.5 h-3.5 text-cyan-400" />
              Cập nhật tự động qua RabbitMQ & Redis ZSET
            </span>
            <Link href="/reports" className="text-emerald-400 hover:underline font-semibold">
              Xem toàn bộ →
            </Link>
          </div>
        </div>
      </div>
    </div>
  );
}
