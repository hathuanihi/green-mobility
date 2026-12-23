"use client";

import React, { useCallback, useEffect, useState } from "react";
import {
  Trophy,
  Award,
  Download,
  RefreshCw,
  MapPin,
  Leaf,
  Trees,
  Lightbulb,
  Users,
  Car,
} from "lucide-react";
import Header from "@/components/layout/Header";
import apiClient from "@/lib/api";
import type {
  AdminExecutiveOverview,
  DistrictCarbonStat,
  LeaderboardResponse,
  AdminBadgeStat,
} from "@/types/analytics";

type LbPeriod = "WEEKLY" | "MONTHLY" | "ALL_TIME";
type LbRole = "CUSTOMER" | "DRIVER" | "ALL";

function fmtNum(n: number, digits = 0): string {
  return new Intl.NumberFormat("vi-VN", {
    minimumFractionDigits: digits,
    maximumFractionDigits: digits,
  }).format(n || 0);
}

function badgeTierStyle(tier: string): string {
  switch (tier) {
    case "PLATINUM":
      return "bg-cyan-500/15 text-cyan-300 border-cyan-500/30";
    case "GOLD":
      return "bg-amber-500/15 text-amber-300 border-amber-500/30";
    case "SILVER":
      return "bg-slate-400/15 text-slate-200 border-slate-400/30";
    default:
      return "bg-orange-500/15 text-orange-300 border-orange-500/30";
  }
}

export default function EsgReportsAndGamificationPage() {
  const [period, setPeriod] = useState<LbPeriod>("MONTHLY");
  const [role, setRole] = useState<LbRole>("CUSTOMER");
  const [loading, setLoading] = useState(true);
  const [exporting, setExporting] = useState(false);

  const [overview, setOverview] = useState<AdminExecutiveOverview | null>(null);
  const [districts, setDistricts] = useState<DistrictCarbonStat[]>([]);
  const [leaderboard, setLeaderboard] = useState<LeaderboardResponse | null>(null);
  const [badges, setBadges] = useState<AdminBadgeStat[]>([]);

  const loadAll = useCallback(async (p: LbPeriod, r: LbRole) => {
    setLoading(true);
    try {
      const [ovRes, dtRes, lbRes, bgRes] = await Promise.all([
        apiClient.get(`/admin/analytics/overview?period=${p}`),
        apiClient.get(`/admin/analytics/districts?period=${p}`),
        apiClient.get(`/admin/analytics/leaderboard?period=${p}&role=${r}&limit=20`),
        apiClient.get("/admin/analytics/badges"),
      ]);
      if (ovRes.data?.success) setOverview(ovRes.data.data);
      if (dtRes.data?.success) setDistricts(dtRes.data.data || []);
      if (lbRes.data?.success) setLeaderboard(lbRes.data.data);
      if (bgRes.data?.success) setBadges(bgRes.data.data || []);
    } catch (err) {
      console.error("Failed loading ESG & Gamification report:", err);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    loadAll(period, role);
  }, [period, role, loadAll]);

  const handleExportCsv = async () => {
    setExporting(true);
    try {
      const res = await apiClient.get(`/admin/analytics/esg-export?period=${period}`, {
        responseType: "blob",
      });
      const url = window.URL.createObjectURL(new Blob([res.data], { type: "text/csv;charset=utf-8;" }));
      const link = document.createElement("a");
      link.href = url;
      link.setAttribute("download", `green-mobility-esg-scope3-${period.toLowerCase()}.csv`);
      document.body.appendChild(link);
      link.click();
      link.remove();
      window.URL.revokeObjectURL(url);
    } finally {
      setExporting(false);
    }
  };

  return (
    <div className="max-w-7xl mx-auto space-y-6">
      <Header
        title="Báo cáo ESG Scope 3 & Gamification"
        description="Kiểm kê phát thải theo khu vực TP.HCM, Bảng xếp hạng Sống xanh (Redis ZSET) và thống kê Huy hiệu Thành tựu"
        actions={
          <div className="flex items-center gap-2">
            <button
              onClick={handleExportCsv}
              disabled={exporting}
              className="flex items-center gap-2 px-4 py-2 rounded-xl bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-semibold shadow-lg shadow-emerald-950 transition disabled:opacity-50"
            >
              <Download className="w-3.5 h-3.5" />
              <span>{exporting ? "Đang xuất báo cáo..." : "Xuất CSV ESG Scope 3"}</span>
            </button>
            <button
              onClick={() => loadAll(period, role)}
              disabled={loading}
              className="flex items-center gap-1.5 px-3 py-2 rounded-xl bg-slate-800 hover:bg-slate-700 text-slate-200 text-xs font-semibold border border-slate-700 transition"
            >
              <RefreshCw className={`w-3.5 h-3.5 ${loading ? "animate-spin text-emerald-400" : ""}`} />
              <span>Làm mới</span>
            </button>
          </div>
        }
      />

      {/* Period Filter */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="inline-flex items-center gap-1 p-1 rounded-xl bg-slate-900 border border-slate-800">
          {(["WEEKLY", "MONTHLY", "ALL_TIME"] as LbPeriod[]).map((p) => (
            <button
              key={p}
              onClick={() => setPeriod(p)}
              className={`px-3.5 py-1.5 rounded-lg text-xs font-semibold transition ${
                period === p
                  ? "bg-emerald-500/20 text-emerald-400 border border-emerald-500/30"
                  : "text-slate-400 hover:text-slate-200"
              }`}
            >
              {p === "WEEKLY" ? "Tuần này" : p === "MONTHLY" ? "Tháng này" : "Toàn thời gian"}
            </button>
          ))}
        </div>
        <div className="text-xs text-slate-400">
          Chuẩn kiểm kê:{" "}
          <span className="text-emerald-400 font-semibold">
            {overview?.activeGridEmissionFactorGco2Kwh ?? 618.7} gCO2/kWh
          </span>{" "}
          (CV 11232/BNNMT-BĐKH)
        </div>
      </div>

      {/* ESG Impact Summary Row */}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        <div className="p-5 rounded-2xl bg-slate-900 border border-slate-800 space-y-1.5">
          <div className="flex items-center gap-2 text-xs text-slate-400 uppercase font-semibold">
            <Leaf className="w-4 h-4 text-emerald-400" /> CO2 Cắt giảm ({overview?.periodLabel})
          </div>
          <p className="text-2xl font-extrabold text-white">
            {fmtNum(overview?.totalCo2SavedKg ?? 0, 2)}{" "}
            <span className="text-sm text-emerald-400 font-medium">kg CO2</span>
          </p>
          <p className="text-xs text-slate-400">
            ≈ {fmtNum(overview?.totalCo2SavedTons ?? 0, 4)} tấn CO2e
          </p>
        </div>

        <div className="p-5 rounded-2xl bg-slate-900 border border-slate-800 space-y-1.5">
          <div className="flex items-center gap-2 text-xs text-slate-400 uppercase font-semibold">
            <Trees className="w-4 h-4 text-cyan-400" /> Quy đổi Cây xanh
          </div>
          <p className="text-2xl font-extrabold text-white">
            {fmtNum(overview?.treeAbsorptionDaysEquiv ?? 0, 1)}{" "}
            <span className="text-sm text-cyan-400 font-medium">ngày cây</span>
          </p>
          <p className="text-xs text-slate-400 flex items-center gap-1">
            <Lightbulb className="w-3 h-3 text-amber-400" />
            {fmtNum(overview?.ledBulbHoursEquiv ?? 0, 0)} giờ bóng LED 10W
          </p>
        </div>

        <div className="p-5 rounded-2xl bg-slate-900 border border-slate-800 space-y-1.5">
          <div className="flex items-center gap-2 text-xs text-slate-400 uppercase font-semibold">
            <Car className="w-4 h-4 text-amber-400" /> Chuyến xanh & PCC
          </div>
          <p className="text-2xl font-extrabold text-white">
            {fmtNum(overview?.totalCompletedTrips ?? 0)}{" "}
            <span className="text-sm text-amber-400 font-medium">chuyến</span>
          </p>
          <p className="text-xs text-slate-400">
            Phát hành {fmtNum(overview?.totalPccIssued ?? 0, 4)} PCC
          </p>
        </div>

        <div className="p-5 rounded-2xl bg-slate-900 border border-slate-800 space-y-1.5">
          <div className="flex items-center gap-2 text-xs text-slate-400 uppercase font-semibold">
            <Users className="w-4 h-4 text-indigo-400" /> Thành viên Xếp hạng
          </div>
          <p className="text-2xl font-extrabold text-white">
            {fmtNum(leaderboard?.totalParticipants ?? 0)}
          </p>
          <p className="text-xs text-slate-400">
            Kỳ {leaderboard?.periodLabel ?? "-"} ({role})
          </p>
        </div>
      </div>

      {/* Leaderboard + District Breakdown */}
      <div className="grid grid-cols-1 lg:grid-cols-3 gap-6">
        {/* Leaderboard Table */}
        <div className="p-6 rounded-2xl bg-slate-900/70 border border-slate-800 lg:col-span-2 space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <h3 className="font-semibold text-white flex items-center gap-2">
              <Trophy className="w-4 h-4 text-amber-400" />
              Bảng xếp hạng Sống xanh (Top 20)
            </h3>
            <div className="inline-flex rounded-lg bg-slate-950 border border-slate-800 p-0.5 text-xs">
              {(["CUSTOMER", "DRIVER", "ALL"] as LbRole[]).map((r) => (
                <button
                  key={r}
                  onClick={() => setRole(r)}
                  className={`px-3 py-1 rounded-md font-medium transition ${
                    role === r ? "bg-emerald-500/20 text-emerald-400" : "text-slate-400 hover:text-slate-200"
                  }`}
                >
                  {r === "CUSTOMER" ? "Khách hàng" : r === "DRIVER" ? "Tài xế" : "Tất cả"}
                </button>
              ))}
            </div>
          </div>

          <div className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead>
                <tr className="border-b border-slate-800 text-slate-400 uppercase">
                  <th className="py-3 px-3">Hạng</th>
                  <th className="py-3 px-3">Thành viên</th>
                  <th className="py-3 px-3">Vai trò</th>
                  <th className="py-3 px-3 text-right">Chuyến xanh</th>
                  <th className="py-3 px-3 text-right">CO2 Giảm</th>
                  <th className="py-3 px-3 text-right">Hạng Xanh</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-800/60">
                {leaderboard && leaderboard.entries.length > 0 ? (
                  leaderboard.entries.map((e) => (
                    <tr key={e.userId} className="hover:bg-slate-800/30 transition">
                      <td className="py-3 px-3 font-extrabold text-white">
                        {e.rank <= 3 ? (
                          <span
                            className={`inline-flex items-center justify-center w-6 h-6 rounded-md ${
                              e.rank === 1
                                ? "bg-amber-500/20 text-amber-300"
                                : e.rank === 2
                                ? "bg-slate-400/20 text-slate-200"
                                : "bg-orange-500/20 text-orange-300"
                            }`}
                          >
                            {e.rank}
                          </span>
                        ) : (
                          `#${e.rank}`
                        )}
                      </td>
                      <td className="py-3 px-3 font-semibold text-slate-200">{e.fullName}</td>
                      <td className="py-3 px-3 text-slate-400">
                        {e.role.includes("DRIVER") ? "Tài xế EV" : "Khách hàng"}
                      </td>
                      <td className="py-3 px-3 text-right text-slate-300">{e.totalTrips}</td>
                      <td className="py-3 px-3 text-right font-bold text-emerald-400">
                        {fmtNum(e.co2SavedKg, 3)} kg
                      </td>
                      <td className="py-3 px-3 text-right">
                        <span className="px-2 py-0.5 rounded bg-emerald-500/10 text-emerald-300 border border-emerald-500/20 text-[11px]">
                          {e.greenTier}
                        </span>
                      </td>
                    </tr>
                  ))
                ) : (
                  <tr>
                    <td colSpan={6} className="py-10 text-center text-slate-500">
                      Chưa có thành viên nào trong kỳ này
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
        </div>

        {/* District Breakdown Table */}
        <div className="p-6 rounded-2xl bg-slate-900/70 border border-slate-800 space-y-4">
          <h3 className="font-semibold text-white flex items-center gap-2">
            <MapPin className="w-4 h-4 text-cyan-400" />
            Kiểm kê theo Khu vực TP.HCM
          </h3>
          <div className="space-y-3">
            {districts.length > 0 ? (
              districts.map((d) => (
                <div key={d.district} className="p-3 rounded-xl bg-slate-950 border border-slate-800/80 space-y-1.5">
                  <div className="flex items-center justify-between text-xs">
                    <span className="font-semibold text-slate-200">{d.district}</span>
                    <span className="font-bold text-emerald-400">{fmtNum(d.co2SavedKg, 2)} kg</span>
                  </div>
                  <div className="w-full h-1.5 rounded-full bg-slate-800 overflow-hidden">
                    <div
                      className="h-full bg-gradient-to-r from-emerald-500 to-cyan-400 rounded-full"
                      style={{ width: `${Math.min(100, Math.max(4, d.sharePercent))}%` }}
                    />
                  </div>
                  <div className="flex justify-between text-[11px] text-slate-400">
                    <span>{d.tripsCount} chuyến • {fmtNum(d.totalDistanceKm, 1)} km</span>
                    <span>{fmtNum(d.sharePercent, 1)}%</span>
                  </div>
                </div>
              ))
            ) : (
              <p className="text-xs text-slate-500 py-8 text-center">Chưa có dữ liệu khu vực</p>
            )}
          </div>
        </div>
      </div>

      {/* Eco Badges Catalog & Unlock Statistics */}
      <div className="p-6 rounded-2xl bg-slate-900/70 border border-slate-800 space-y-4">
        <div className="flex items-center justify-between">
          <div>
            <h3 className="font-semibold text-white flex items-center gap-2">
              <Award className="w-4 h-4 text-emerald-400" />
              Hệ thống Huy hiệu Thành tựu (Eco Badges)
            </h3>
            <p className="text-xs text-slate-400 mt-0.5">
              Tự động đánh giá & mở khóa qua sự kiện RabbitMQ incentive.event.credited / redeemed
            </p>
          </div>
          <span className="text-xs text-slate-400">{badges.length} huy hiệu đang hoạt động</span>
        </div>

        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3.5">
          {badges.map((b) => (
            <div
              key={b.badgeId}
              className="p-4 rounded-xl bg-slate-950 border border-slate-800/90 flex flex-col justify-between space-y-3"
            >
              <div className="space-y-1">
                <div className="flex items-center justify-between gap-2">
                  <span className={`text-[10px] font-bold px-2 py-0.5 rounded border ${badgeTierStyle(b.tier)}`}>
                    {b.tier}
                  </span>
                  <span className="text-[10px] text-slate-500 font-mono">{b.targetRole}</span>
                </div>
                <p className="text-sm font-bold text-white pt-1">{b.name}</p>
                <p className="text-[11px] text-slate-400 font-mono">{b.code}</p>
              </div>
              <div className="pt-2 border-t border-slate-800/80 flex items-center justify-between text-xs">
                <span className="text-slate-400">Ngưỡng: {fmtNum(b.thresholdValue)}</span>
                <span className="font-bold text-emerald-400">{b.unlockedCount} đạt</span>
              </div>
            </div>
          ))}
        </div>
      </div>
    </div>
  );
}
