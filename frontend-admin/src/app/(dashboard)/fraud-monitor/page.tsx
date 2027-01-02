"use client";

import React, { useState, useEffect, useMemo } from "react";
import apiClient from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { useToast } from "@/components/Toast";
import { FraudAlert, FraudStats, ApiResponse } from "@/types";
import {
  FRAUD_ALERT_TYPE_OPTIONS,
  getFraudAlertTitle,
  getFraudAlertDefaultReason,
  getDetectionSourceLabel,
  getMlAlgorithmLabel,
  getFeatureContributionLabel,
  getEvidenceFieldLabel,
  formatEvidenceFieldValue,
} from "@/lib/fraudLabels";
import {
  ShieldAlert,
  ShieldCheck,
  AlertTriangle,
  Radio,
  ZapOff,
  CheckCircle,
  XCircle,
  RefreshCw,
  Search,
  Filter,
  User,
  Clock,
  Flame,
  Lock,
  Unlock,
  Snowflake,
  PowerOff,
  BellRing,
  ShieldBan,
  Cpu,
  Leaf,
  Wallet,
} from "lucide-react";

export default function FraudMonitorPage() {
  const { user } = useAuth();
  const { showToast } = useToast();
  const isReadOnly = user?.role === "ROLE_OPERATOR";
  const [alerts, setAlerts] = useState<FraudAlert[]>([]);
  const [stats, setStats] = useState<FraudStats | null>(null);
  const [isLoading, setIsLoading] = useState(true);
  const [statusFilter, setStatusFilter] = useState<string>("ALL");
  const [typeFilter, setTypeFilter] = useState<string>("ALL");
  const [searchQuery, setSearchQuery] = useState("");
  const [selectedAlert, setSelectedAlert] = useState<FraudAlert | null>(null);
  const [enforceReason, setEnforceReason] = useState<string>("");
  const [isUpdating, setIsUpdating] = useState(false);
  const [mlStatus, setMlStatus] = useState<{
    activeModelVersion: string;
    algorithm: string;
    numTrees: number;
    subsampleSize: number;
    trainingSampleCount: number;
    contaminationThreshold: number;
  } | null>(null);
  const [isRetraining, setIsRetraining] = useState(false);

  const openAlertModal = (alert: FraudAlert) => {
    setSelectedAlert(alert);
    setEnforceReason(getFraudAlertDefaultReason(alert.alertType));
  };

  const fetchData = async () => {
    setIsLoading(true);
    try {
      const [alertsRes, statsRes] = await Promise.all([
        apiClient.get<ApiResponse<FraudAlert[]>>("/admin/fraud/alerts"),
        apiClient.get<ApiResponse<FraudStats>>("/admin/fraud/stats"),
      ]);

      if (alertsRes.data.success && alertsRes.data.data) {
        setAlerts(alertsRes.data.data);
      }
      if (statsRes.data.success && statsRes.data.data) {
        setStats(statsRes.data.data);
      }
      try {
        const mlRes = await apiClient.get<ApiResponse<any>>("/admin/fraud/ml/status");
        if (mlRes.data.success && mlRes.data.data) setMlStatus(mlRes.data.data);
      } catch {
        // ML status optional
      }
    } catch (err) {
      console.error("Lỗi khi tải cảnh báo gian lận:", err);
    } finally {
      setIsLoading(false);
    }
  };

  useEffect(() => {
    fetchData();
  }, []);

  const handleRetrainMl = async () => {
    try {
      setIsRetraining(true);
      const res = await apiClient.post<ApiResponse<any>>("/admin/fraud/ml/retrain");
      if (res.data.success && res.data.data) {
        setMlStatus(res.data.data);
        showToast("Đã huấn luyện lại mô hình Isolation Forest thành công!", "success");
      }
    } catch (err: any) {
      showToast(err?.response?.data?.message || "Không thể huấn luyện lại mô hình ML", "error");
    } finally {
      setIsRetraining(false);
    }
  };

  const handleResolveAlert = async (id: string, status: "RESOLVED" | "DISMISSED") => {
    try {
      setIsUpdating(true);
      const res = await apiClient.patch<ApiResponse<FraudAlert>>(
        `/admin/fraud/alerts/${id}/resolve?status=${status}`
      );
      if (res.data.success) {
        setAlerts((prev) =>
          prev.map((item) => (item.id === id ? { ...item, resolutionStatus: status } : item))
        );
        if (selectedAlert?.id === id) {
          setSelectedAlert((prev) => (prev ? { ...prev, resolutionStatus: status } : null));
        }
        // Refresh stats
        const statsRes = await apiClient.get<ApiResponse<FraudStats>>("/admin/fraud/stats");
        if (statsRes.data.success && statsRes.data.data) {
          setStats(statsRes.data.data);
        }
      }
    } catch (err) {
      console.error("Lỗi cập nhật cảnh báo:", err);
      showToast("Không thể cập nhật trạng thái cảnh báo!", "error");
    } finally {
      setIsUpdating(false);
    }
  };

  const handleEnforceAction = async (
    alert: FraudAlert,
    action:
      | "WARN_DRIVER"
      | "FORCE_OFFLINE"
      | "FREEZE_WALLET"
      | "UNFREEZE_WALLET"
      | "LOCK_ACCOUNT"
      | "UNLOCK_ACCOUNT"
      | "LOCK_AND_FREEZE",
    markResolved = false
  ) => {
    if (isReadOnly) return;
    try {
      setIsUpdating(true);
      const res = await apiClient.post<ApiResponse<FraudAlert>>(
        `/admin/fraud/alerts/${alert.id}/enforce`,
        {
          action,
          reason: enforceReason.trim() || undefined,
          markResolved,
        }
      );
      if (res.data.success) {
        const updated = res.data.data;
        const isDestructive =
          action === "LOCK_ACCOUNT" ||
          action === "LOCK_AND_FREEZE" ||
          action === "FREEZE_WALLET" ||
          action === "FORCE_OFFLINE";
        showToast(res.data.message || "Thực thi xử lý thành công!", isDestructive ? "warning" : "success");
        await fetchData();
        if (updated) {
          setSelectedAlert(updated);
        }
      }
    } catch (err: any) {
      showToast(
        "Lỗi thực thi chế tài: " + (err.response?.data?.message || err.message),
        "error"
      );
    } finally {
      setIsUpdating(false);
    }
  };

  const filteredAlerts = useMemo(() => {
    const q = searchQuery.toLowerCase();
    return alerts.filter((a) => {
      const matchSearch =
        (a.driverName && a.driverName.toLowerCase().includes(q)) ||
        (a.driverPhone && a.driverPhone.includes(searchQuery)) ||
        (a.vehiclePlate && a.vehiclePlate.toLowerCase().includes(q)) ||
        a.alertType.toLowerCase().includes(q) ||
        getFraudAlertTitle(a.alertType).toLowerCase().includes(q);

      const matchStatus = statusFilter === "ALL" || a.resolutionStatus === statusFilter;
      const matchType = typeFilter === "ALL" || a.alertType === typeFilter;

      return matchSearch && matchStatus && matchType;
    });
  }, [alerts, searchQuery, statusFilter, typeFilter]);

  const parseDetails = (detailsStr: string): Record<string, unknown> => {
    try {
      const parsed = JSON.parse(detailsStr);
      if (parsed && typeof parsed === "object" && !Array.isArray(parsed)) {
        return parsed as Record<string, unknown>;
      }
      return { reason: detailsStr };
    } catch {
      return { reason: detailsStr };
    }
  };

  const getAlertIcon = (type: string) => {
    switch (type) {
      case "GPS_SPOOFING":
        return <Radio className="w-5 h-5 text-rose-400" />;
      case "HIGH_SPEED_ANOMALY":
        return <Flame className="w-5 h-5 text-amber-400" />;
      case "BATTERY_DRAIN_MISMATCH":
        return <ZapOff className="w-5 h-5 text-yellow-400" />;
      case "ML_ANOMALY_DETECTED":
        return <Cpu className="w-5 h-5 text-cyan-400" />;
      case "CARBON_FARMING":
        return <Leaf className="w-5 h-5 text-emerald-400" />;
      case "WALLET_ANOMALY":
        return <Wallet className="w-5 h-5 text-purple-400" />;
      default:
        return <AlertTriangle className="w-5 h-5 text-rose-400" />;
    }
  };

  return (
    <div className="space-y-8 animate-in fade-in duration-500 pb-12">
      {/* Header */}
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4 border-b border-slate-800 pb-6">
        <div>
          <div className="flex items-center gap-2.5">
            <span className="px-2.5 py-1 rounded-md text-xs font-semibold bg-rose-500/10 text-rose-400 border border-rose-500/20 flex items-center gap-1.5">
              <span className="w-2 h-2 rounded-full bg-rose-500 animate-ping" />
              An Toàn &amp; Chống Gian Lận
            </span>
            <span className="text-xs text-slate-400">• Giám sát thời gian thực</span>
          </div>
          <h1 className="text-3xl font-extrabold text-white tracking-tight mt-2 flex items-center gap-3">
            <ShieldAlert className="w-8 h-8 text-rose-400" />
            Giám sát Gian Lận &amp; An Toàn GPS
          </h1>
          <p className="text-slate-400 text-sm mt-1">
            Tự động phát hiện giả lập GPS, nhảy cóc tọa độ, vượt quá tốc độ an toàn và khống hành trình nhận điểm Carbon
          </p>
        </div>

        <button
          onClick={fetchData}
          disabled={isLoading}
          className="flex items-center gap-2 px-4 py-2.5 bg-slate-800 hover:bg-slate-700 text-slate-200 text-sm font-medium rounded-xl border border-slate-700 transition active:scale-95 disabled:opacity-50"
        >
          <RefreshCw className={`w-4 h-4 ${isLoading ? "animate-spin text-rose-400" : ""}`} />
          Làm mới dữ liệu
        </button>
      </div>

      {/* Isolation Forest ML Engine Card */}
      {mlStatus && (
        <div className="flex flex-wrap items-center justify-between gap-4 p-4 rounded-2xl bg-slate-900/60 border border-cyan-500/20">
          <div className="space-y-1 text-xs">
            <div className="flex flex-wrap items-center gap-2">
              <span className="px-2.5 py-0.5 rounded-full bg-cyan-500/15 text-cyan-300 border border-cyan-500/30 font-semibold text-[11px]">
                {getMlAlgorithmLabel(mlStatus.algorithm)}
              </span>
              <span className="text-slate-400">Phiên bản:</span>
              <span className="font-semibold text-white">{mlStatus.activeModelVersion}</span>
            </div>
            <p className="text-slate-400">
              Số cây quyết định: <strong className="text-slate-200">{mlStatus.numTrees}</strong> • Kích thước mẫu con:{" "}
              <strong className="text-slate-200">{mlStatus.subsampleSize}</strong> • Mẫu huấn luyện:{" "}
              <strong className="text-slate-200">{mlStatus.trainingSampleCount}</strong> • Ngưỡng bất thường:{" "}
              <strong className="text-cyan-300">{mlStatus.contaminationThreshold}</strong>
            </p>
          </div>
          {!isReadOnly && (
            <button
              onClick={handleRetrainMl}
              disabled={isRetraining}
              className="flex items-center gap-1.5 px-3.5 py-2 rounded-xl bg-cyan-500/15 hover:bg-cyan-500/25 border border-cyan-500/30 text-cyan-300 text-xs font-semibold disabled:opacity-50"
            >
              <RefreshCw className={`w-3.5 h-3.5 ${isRetraining ? "animate-spin" : ""}`} />
              {isRetraining ? "Đang huấn luyện…" : "Huấn luyện lại mô hình AI"}
            </button>
          )}
        </div>
      )}

      {/* KPI Cards */}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-5">
        <div className="bg-slate-900/60 border border-slate-800 rounded-2xl p-5 backdrop-blur-md group hover:border-slate-700 transition">
          <div className="flex items-center justify-between">
            <span className="text-xs font-semibold text-slate-400 uppercase tracking-wider">Tổng Sự Cố</span>
            <div className="w-10 h-10 rounded-xl bg-slate-800 flex items-center justify-center text-slate-300">
              <ShieldAlert className="w-5 h-5" />
            </div>
          </div>
          <div className="text-3xl font-black text-white mt-3">{stats?.totalAlerts ?? 0}</div>
          <div className="text-xs text-slate-400 mt-1">Toàn bộ lịch sử cảnh báo</div>
        </div>

        <div className="bg-slate-900/60 border border-rose-500/20 rounded-2xl p-5 backdrop-blur-md group hover:border-rose-500/40 transition">
          <div className="flex items-center justify-between">
            <span className="text-xs font-semibold text-rose-400 uppercase tracking-wider">Chờ Xử Lý</span>
            <div className="w-10 h-10 rounded-xl bg-rose-500/10 border border-rose-500/20 flex items-center justify-center text-rose-400">
              <AlertTriangle className="w-5 h-5" />
            </div>
          </div>
          <div className="text-3xl font-black text-rose-400 mt-3">{stats?.pendingAlerts ?? 0}</div>
          <div className="text-xs text-rose-400/80 mt-1">Cần điều hành viên rà soát ngay</div>
        </div>

        <div className="bg-slate-900/60 border border-emerald-500/20 rounded-2xl p-5 backdrop-blur-md group hover:border-emerald-500/40 transition">
          <div className="flex items-center justify-between">
            <span className="text-xs font-semibold text-emerald-400 uppercase tracking-wider">Đã Xử Lý</span>
            <div className="w-10 h-10 rounded-xl bg-emerald-500/10 border border-emerald-500/20 flex items-center justify-center text-emerald-400">
              <ShieldCheck className="w-5 h-5" />
            </div>
          </div>
          <div className="text-3xl font-black text-emerald-400 mt-3">{stats?.resolvedAlerts ?? 0}</div>
          <div className="text-xs text-slate-400 mt-1">Đã xác minh hoặc đóng hồ sơ</div>
        </div>

        <div className="bg-slate-900/60 border border-amber-500/20 rounded-2xl p-5 backdrop-blur-md group hover:border-amber-500/40 transition">
          <div className="flex items-center justify-between">
            <span className="text-xs font-semibold text-amber-400 uppercase tracking-wider">Tỉ Lệ Rủi Ro Cao</span>
            <div className="w-10 h-10 rounded-xl bg-amber-500/10 border border-amber-500/20 flex items-center justify-center text-amber-400">
              <Flame className="w-5 h-5" />
            </div>
          </div>
          <div className="text-3xl font-black text-amber-400 mt-3">{stats?.highRiskRatio ?? 0}%</div>
          <div className="text-xs text-slate-400 mt-1">Tỉ lệ sự cố chưa xử lý</div>
        </div>
      </div>

      {/* Filter and Search Bar */}
      <div className="bg-slate-900/60 border border-slate-800 rounded-2xl p-4 flex flex-col md:flex-row gap-4 justify-between items-center">
        <div className="relative w-full md:w-96">
          <Search className="w-4 h-4 absolute left-3.5 top-1/2 -translate-y-1/2 text-slate-400" />
          <input
            type="text"
            value={searchQuery}
            onChange={(e) => setSearchQuery(e.target.value)}
            placeholder="Tìm tài xế, biển số, loại cảnh báo..."
            className="w-full pl-10 pr-4 py-2 bg-slate-800/80 border border-slate-700/80 rounded-xl text-sm text-slate-200 placeholder:text-slate-500 focus:outline-none focus:border-rose-500 transition"
          />
        </div>

        <div className="flex items-center gap-3 w-full md:w-auto">
          <div className="flex items-center gap-2 bg-slate-800/60 border border-slate-700/60 rounded-xl px-3 py-1.5 text-xs text-slate-300">
            <Filter className="w-3.5 h-3.5 text-slate-400" />
            <span>Trạng thái:</span>
            <select
              value={statusFilter}
              onChange={(e) => setStatusFilter(e.target.value)}
              className="bg-transparent text-rose-400 font-medium focus:outline-none cursor-pointer"
            >
              <option value="ALL" className="bg-slate-900 text-white">Tất cả</option>
              <option value="PENDING" className="bg-slate-900 text-white">Chờ xử lý</option>
              <option value="RESOLVED" className="bg-slate-900 text-white">Đã giải quyết</option>
              <option value="DISMISSED" className="bg-slate-900 text-white">Đã bỏ qua</option>
            </select>
          </div>

          <div className="flex items-center gap-2 bg-slate-800/60 border border-slate-700/60 rounded-xl px-3 py-1.5 text-xs text-slate-300">
            <span>Loại cảnh báo:</span>
            <select
              value={typeFilter}
              onChange={(e) => setTypeFilter(e.target.value)}
              className="bg-transparent text-rose-400 font-medium focus:outline-none cursor-pointer"
            >
              {FRAUD_ALERT_TYPE_OPTIONS.map((opt) => (
                <option key={opt.value} value={opt.value} className="bg-slate-900 text-white">
                  {opt.label}
                </option>
              ))}
            </select>
          </div>
        </div>
      </div>

      {/* Alerts Table */}
      <div className="bg-slate-900/60 border border-slate-800 rounded-2xl overflow-hidden shadow-xl backdrop-blur-md">
        <div className="overflow-x-auto">
          <table className="w-full text-left text-sm text-slate-300">
            <thead className="bg-slate-800/60 text-xs uppercase font-semibold text-slate-400 border-b border-slate-800">
              <tr>
                <th className="px-6 py-4">Loại Cảnh báo &amp; Rủi ro</th>
                <th className="px-6 py-4">Tài xế &amp; Phương tiện</th>
                <th className="px-6 py-4">Chi tiết Phát hiện</th>
                <th className="px-6 py-4">Thời gian</th>
                <th className="px-6 py-4 text-center">Trạng thái</th>
                <th className="px-6 py-4 text-right">Xử lý</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-800/80">
              {isLoading ? (
                <tr>
                  <td colSpan={6} className="px-6 py-12 text-center text-slate-400">
                    <RefreshCw className="w-6 h-6 animate-spin mx-auto text-rose-400 mb-2" />
                    Đang tải dữ liệu cảnh báo gian lận...
                  </td>
                </tr>
              ) : filteredAlerts.length === 0 ? (
                <tr>
                  <td colSpan={6} className="px-6 py-12 text-center text-slate-400">
                    Không có cảnh báo gian lận nào phù hợp điều kiện lọc.
                  </td>
                </tr>
              ) : (
                filteredAlerts.map((a) => {
                  const details = parseDetails(a.details);
                  const isPending = a.resolutionStatus === "PENDING";
                  const isResolved = a.resolutionStatus === "RESOLVED";

                  return (
                    <tr key={a.id} className="hover:bg-slate-800/40 transition">
                      <td className="px-6 py-4">
                        <div className="flex items-start gap-3">
                          <div className="w-10 h-10 rounded-xl bg-slate-800 border border-slate-700 flex items-center justify-center shrink-0 mt-0.5">
                            {getAlertIcon(a.alertType)}
                          </div>
                          <div>
                            <div className="font-semibold text-white">
                              {getFraudAlertTitle(a.alertType)}
                            </div>
                            <div className="mt-1 flex flex-wrap items-center gap-1.5">
                              <span
                                className={`px-2 py-0.5 rounded text-[11px] font-bold ${
                                  a.riskScore >= 90
                                    ? "bg-rose-500/20 text-rose-400 border border-rose-500/30"
                                    : a.riskScore >= 75
                                    ? "bg-amber-500/20 text-amber-400 border border-amber-500/30"
                                    : "bg-blue-500/20 text-blue-400 border border-blue-500/30"
                                }`}
                              >
                                Mức rủi ro: {a.riskScore}%
                              </span>
                              {a.detectionSource && (
                                <span className="px-2 py-0.5 rounded text-[10px] font-medium bg-cyan-500/10 text-cyan-300 border border-cyan-500/20">
                                  {getDetectionSourceLabel(a.detectionSource)}
                                </span>
                              )}
                            </div>
                          </div>
                        </div>
                      </td>

                      <td className="px-6 py-4">
                        <div className="font-medium text-slate-200 flex items-center gap-1.5">
                          <User className="w-3.5 h-3.5 text-slate-400" />
                          {a.driverName}
                        </div>
                        <div className="text-xs text-slate-400 mt-0.5">
                          SĐT: {a.driverPhone}
                        </div>
                        {a.vehiclePlate !== "-" && (
                          <span className="font-mono text-[10px] px-1.5 py-0.5 rounded bg-slate-950 border border-slate-700 text-amber-300 mt-1 inline-block">
                            {a.vehiclePlate}
                          </span>
                        )}
                        <div className="flex flex-wrap items-center gap-1 mt-1.5">
                          {a.driverAccountStatus === "SUSPENDED" && (
                            <span className="inline-flex items-center gap-1 text-[10px] font-semibold px-1.5 py-0.5 rounded bg-rose-500/15 text-rose-300 border border-rose-500/30">
                              <Lock className="w-2.5 h-2.5" /> Đã khóa TK
                            </span>
                          )}
                          {a.carbonWalletFrozen && (
                            <span className="inline-flex items-center gap-1 text-[10px] font-semibold px-1.5 py-0.5 rounded bg-amber-500/15 text-amber-300 border border-amber-500/30">
                              <Snowflake className="w-2.5 h-2.5" /> Ví đóng băng
                            </span>
                          )}
                          {a.driverShiftActive && a.driverAccountStatus !== "SUSPENDED" && (
                            <span className="inline-flex items-center gap-1 text-[10px] font-semibold px-1.5 py-0.5 rounded bg-emerald-500/10 text-emerald-300 border border-emerald-500/20">
                              <span className="w-1.5 h-1.5 rounded-full bg-emerald-400" /> Đang bật ca
                            </span>
                          )}
                        </div>
                      </td>

                      <td className="px-6 py-4 max-w-xs">
                        <div className="text-xs text-slate-300 line-clamp-2 leading-relaxed">
                          {typeof details.reason === "string" ? details.reason : a.details}
                        </div>
                        {details.speed_recorded != null && (
                          <div className="text-[11px] text-amber-400 mt-1">
                            ⚡ Tốc độ ghi nhận: {String(details.speed_recorded)}
                          </div>
                        )}
                        {details.app != null && (
                          <div className="text-[11px] text-rose-400 mt-0.5">
                            📱 Nguồn nghi vấn: {String(details.app)}
                          </div>
                        )}
                      </td>

                      <td className="px-6 py-4">
                        <div className="text-xs text-slate-300 flex items-center gap-1.5">
                          <Clock className="w-3.5 h-3.5 text-slate-400" />
                          {new Date(a.createdAt).toLocaleTimeString("vi-VN", {
                            hour: "2-digit",
                            minute: "2-digit",
                          })}{" "}
                          - {new Date(a.createdAt).toLocaleDateString("vi-VN")}
                        </div>
                      </td>

                      <td className="px-6 py-4 text-center">
                        {isPending ? (
                          <span className="inline-flex items-center gap-1 px-2.5 py-1 rounded-full text-xs font-semibold bg-rose-500/10 text-rose-400 border border-rose-500/20">
                            <AlertTriangle className="w-3 h-3" /> Chờ xử lý
                          </span>
                        ) : isResolved ? (
                          <span className="inline-flex items-center gap-1 px-2.5 py-1 rounded-full text-xs font-semibold bg-emerald-500/10 text-emerald-400 border border-emerald-500/20">
                            <CheckCircle className="w-3 h-3" /> Đã giải quyết
                          </span>
                        ) : (
                          <span className="inline-flex items-center gap-1 px-2.5 py-1 rounded-full text-xs font-semibold bg-slate-700/50 text-slate-400 border border-slate-700">
                            <XCircle className="w-3 h-3" /> Đã bỏ qua
                          </span>
                        )}
                      </td>

                      <td className="px-6 py-4 text-right">
                        <div className="flex items-center justify-end gap-2">
                          <button
                            onClick={() => openAlertModal(a)}
                            className="px-3 py-1.5 text-xs font-medium text-slate-300 hover:text-white bg-slate-800 hover:bg-slate-700 rounded-lg border border-slate-700 transition"
                          >
                            Xử lý / Chế tài
                          </button>

                          {isPending && !isReadOnly && (
                            <button
                              onClick={() => handleResolveAlert(a.id, "RESOLVED")}
                              disabled={isUpdating}
                              className="px-3 py-1.5 text-xs font-semibold bg-emerald-500/10 text-emerald-400 hover:bg-emerald-500/20 border border-emerald-500/20 rounded-lg transition"
                            >
                              Xử lý
                            </button>
                          )}
                        </div>
                      </td>
                    </tr>
                  );
                })
              )}
            </tbody>
          </table>
        </div>
      </div>

      {/* Alert Detail & Driver Enforcement Modal */}
      {selectedAlert && (
        <div className="fixed inset-0 z-50 bg-black/70 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="bg-slate-900 border border-slate-800 rounded-2xl w-full max-w-2xl max-h-[90vh] overflow-y-auto p-6 space-y-5 shadow-2xl animate-in zoom-in-95 duration-200">
            <div className="flex items-center justify-between border-b border-slate-800 pb-4">
              <div className="flex items-center gap-3">
                <div className="w-10 h-10 rounded-xl bg-rose-500/10 border border-rose-500/20 flex items-center justify-center text-rose-400">
                  <ShieldAlert className="w-5 h-5" />
                </div>
                <div>
                  <h3 className="font-bold text-lg text-white">
                    {getFraudAlertTitle(selectedAlert.alertType)}
                  </h3>
                  <p className="text-xs text-slate-400">
                    Mã cảnh báo: <span className="font-mono text-slate-300">{selectedAlert.id}</span>
                  </p>
                </div>
              </div>
              <button
                onClick={() => setSelectedAlert(null)}
                className="text-slate-400 hover:text-white text-lg font-bold"
              >
                ✕
              </button>
            </div>

            <div className="space-y-4 text-sm">
              {/* Driver Live Enforcement Status */}
              <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
                <div className="bg-slate-800/40 p-3 rounded-xl border border-slate-800">
                  <span className="text-[11px] text-slate-400">Tài khoản tài xế</span>
                  <div className="mt-1 flex items-center gap-1.5 font-semibold">
                    {selectedAlert.driverAccountStatus === "SUSPENDED" ? (
                      <span className="text-rose-400 flex items-center gap-1">
                        <Lock className="w-3.5 h-3.5" /> Đã tạm khóa
                      </span>
                    ) : (
                      <span className="text-emerald-400 flex items-center gap-1">
                        <CheckCircle className="w-3.5 h-3.5" /> Đang hoạt động
                      </span>
                    )}
                  </div>
                </div>

                <div className="bg-slate-800/40 p-3 rounded-xl border border-slate-800">
                  <span className="text-[11px] text-slate-400">Ca làm việc</span>
                  <div className="mt-1 font-semibold">
                    {selectedAlert.driverShiftActive ? (
                      <span className="text-emerald-400">● Đang trực tuyến</span>
                    ) : (
                      <span className="text-slate-400">○ Ngoại tuyến</span>
                    )}
                  </div>
                </div>

                <div className="bg-slate-800/40 p-3 rounded-xl border border-slate-800">
                  <span className="text-[11px] text-slate-400">Ví Carbon &amp; Điểm Xanh</span>
                  <div className="mt-1 font-semibold">
                    {selectedAlert.carbonWalletFrozen ? (
                      <span className="text-amber-300 flex items-center gap-1">
                        <Snowflake className="w-3.5 h-3.5" /> Đang đóng băng
                      </span>
                    ) : (
                      <span className="text-emerald-400">Hoạt động bình thường</span>
                    )}
                  </div>
                </div>
              </div>

              {/* Driver & Risk Info */}
              <div className="grid grid-cols-2 gap-3">
                <div className="bg-slate-800/40 p-3 rounded-xl border border-slate-800">
                  <span className="text-xs text-slate-400">Tài xế liên quan</span>
                  <p className="font-semibold text-white mt-1">{selectedAlert.driverName}</p>
                  <p className="text-xs text-slate-400">
                    {selectedAlert.driverPhone}
                    {selectedAlert.vehiclePlate && selectedAlert.vehiclePlate !== "-" ? ` • ${selectedAlert.vehiclePlate}` : ""}
                  </p>
                </div>

                <div className="bg-slate-800/40 p-3 rounded-xl border border-slate-800">
                  <span className="text-xs text-slate-400">Điểm rủi ro đánh giá</span>
                  <p className="text-xl font-bold text-rose-400 mt-1">{selectedAlert.riskScore}%</p>
                </div>
              </div>

              {/* Evidence Details */}
              <div className="bg-slate-800/40 p-4 rounded-xl border border-slate-800">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <span className="text-xs font-semibold text-slate-400 uppercase tracking-wider">
                    Chi tiết Bằng chứng Phát hiện
                  </span>
                  <span className="px-2.5 py-0.5 rounded text-[11px] font-medium bg-cyan-500/15 text-cyan-300 border border-cyan-500/30">
                    {getDetectionSourceLabel(selectedAlert.detectionSource)}
                    {selectedAlert.mlAnomalyScore != null
                      ? ` • Điểm bất thường: ${selectedAlert.mlAnomalyScore}`
                      : ""}
                  </span>
                </div>
                {(() => {
                  const parsed = parseDetails(selectedAlert.details);
                  const reasonText =
                    typeof parsed.reason === "string" ? parsed.reason : null;
                  const extraEntries = Object.entries(parsed).filter(
                    ([k, v]) => k !== "reason" && v !== null && v !== undefined && v !== ""
                  );
                  return (
                    <div className="mt-3 space-y-3">
                      {reasonText && (
                        <div className="text-slate-100 leading-relaxed bg-slate-950/80 p-3 rounded-lg text-xs border border-slate-800">
                          {reasonText}
                        </div>
                      )}
                      {extraEntries.length > 0 && (
                        <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                          {extraEntries.map(([k, v]) => (
                            <div
                              key={k}
                              className="bg-slate-950/70 px-3 py-2 rounded-lg border border-slate-800/80"
                            >
                              <div className="text-[10px] text-slate-400">
                                {getEvidenceFieldLabel(k)}
                              </div>
                              <div className="text-xs font-medium text-slate-200 mt-0.5 break-words">
                                {formatEvidenceFieldValue(k, v)}
                              </div>
                            </div>
                          ))}
                        </div>
                      )}
                    </div>
                  );
                })()}
                {selectedAlert.featureContributions && (() => {
                  try {
                    const parsed = JSON.parse(selectedAlert.featureContributions) as Record<string, number>;
                    const entries = Object.entries(parsed).sort((a, b) => b[1] - a[1]);
                    if (entries.length === 0) return null;
                    return (
                      <div className="mt-3 pt-3 border-t border-slate-700/60 space-y-1.5">
                        <p className="text-[11px] font-semibold text-cyan-300">
                          Phân tích AI — Mức độ ảnh hưởng của từng yếu tố
                        </p>
                        {entries.map(([k, v]) => (
                          <div key={k} className="space-y-0.5">
                            <div className="flex justify-between text-[11px] text-slate-300">
                              <span>{getFeatureContributionLabel(k)}</span>
                              <span className="font-semibold text-cyan-300">{Number(v).toFixed(1)}%</span>
                            </div>
                            <div className="h-1.5 rounded-full bg-slate-900 overflow-hidden">
                              <div className="h-full bg-cyan-400" style={{ width: `${Math.min(100, Number(v))}%` }} />
                            </div>
                          </div>
                        ))}
                      </div>
                    );
                  } catch {
                    return null;
                  }
                })()}
              </div>

              {/* Enforcement Controls */}
              {!isReadOnly && selectedAlert.driverId && (
                <div className="bg-slate-950/60 p-4 rounded-xl border border-rose-500/20 space-y-3">
                  <div className="flex items-center justify-between">
                    <span className="text-xs font-bold text-rose-300 uppercase tracking-wider flex items-center gap-1.5">
                      <ShieldBan className="w-4 h-4" />
                      Chế tài xử lý tài xế (Áp dụng tức thì &amp; lưu nhật ký)
                    </span>
                  </div>

                  <div>
                    <label className="block text-[11px] text-slate-400 mb-1">
                      Lý do xử lý / Thông báo gửi tới ứng dụng Tài xế
                    </label>
                    <input
                      type="text"
                      value={enforceReason}
                      onChange={(e) => setEnforceReason(e.target.value)}
                      placeholder="Nhập lý do cảnh cáo / đình chỉ / khóa tài khoản..."
                      className="w-full px-3 py-2 bg-slate-900 border border-slate-700 rounded-xl text-xs text-slate-100 placeholder:text-slate-500 focus:outline-none focus:border-rose-500"
                    />
                  </div>

                  <div className="grid grid-cols-2 sm:grid-cols-4 gap-2">
                    <button
                      onClick={() => handleEnforceAction(selectedAlert, "WARN_DRIVER")}
                      disabled={isUpdating}
                      className="flex items-center justify-center gap-1.5 px-3 py-2 text-xs font-semibold bg-amber-500/15 hover:bg-amber-500/25 text-amber-300 border border-amber-500/30 rounded-xl transition disabled:opacity-50"
                    >
                      <BellRing className="w-3.5 h-3.5" />
                      Gửi cảnh cáo
                    </button>

                    <button
                      onClick={() => handleEnforceAction(selectedAlert, "FORCE_OFFLINE")}
                      disabled={isUpdating || !selectedAlert.driverShiftActive}
                      className="flex items-center justify-center gap-1.5 px-3 py-2 text-xs font-semibold bg-orange-500/15 hover:bg-orange-500/25 text-orange-300 border border-orange-500/30 rounded-xl transition disabled:opacity-40"
                    >
                      <PowerOff className="w-3.5 h-3.5" />
                      Đình chỉ ca
                    </button>

                    {selectedAlert.carbonWalletFrozen ? (
                      <button
                        onClick={() => handleEnforceAction(selectedAlert, "UNFREEZE_WALLET")}
                        disabled={isUpdating}
                        className="flex items-center justify-center gap-1.5 px-3 py-2 text-xs font-semibold bg-cyan-500/15 hover:bg-cyan-500/25 text-cyan-300 border border-cyan-500/30 rounded-xl transition disabled:opacity-50"
                      >
                        <Unlock className="w-3.5 h-3.5" />
                        Mở khóa Ví
                      </button>
                    ) : (
                      <button
                        onClick={() => handleEnforceAction(selectedAlert, "FREEZE_WALLET")}
                        disabled={isUpdating}
                        className="flex items-center justify-center gap-1.5 px-3 py-2 text-xs font-semibold bg-amber-500/20 hover:bg-amber-500/30 text-amber-200 border border-amber-500/40 rounded-xl transition disabled:opacity-50"
                      >
                        <Snowflake className="w-3.5 h-3.5" />
                        Đóng băng Ví
                      </button>
                    )}

                    {selectedAlert.driverAccountStatus === "SUSPENDED" ? (
                      <button
                        onClick={() => handleEnforceAction(selectedAlert, "UNLOCK_ACCOUNT")}
                        disabled={isUpdating}
                        className="flex items-center justify-center gap-1.5 px-3 py-2 text-xs font-semibold bg-emerald-500/15 hover:bg-emerald-500/25 text-emerald-300 border border-emerald-500/30 rounded-xl transition disabled:opacity-50"
                      >
                        <Unlock className="w-3.5 h-3.5" />
                        Mở khóa TK
                      </button>
                    ) : (
                      <button
                        onClick={() => handleEnforceAction(selectedAlert, "LOCK_ACCOUNT")}
                        disabled={isUpdating}
                        className="flex items-center justify-center gap-1.5 px-3 py-2 text-xs font-semibold bg-rose-500/20 hover:bg-rose-500/30 text-rose-300 border border-rose-500/40 rounded-xl transition disabled:opacity-50"
                      >
                        <Lock className="w-3.5 h-3.5" />
                        Khóa tài khoản
                      </button>
                    )}
                  </div>

                  {selectedAlert.driverAccountStatus !== "SUSPENDED" && (
                    <button
                      onClick={() => handleEnforceAction(selectedAlert, "LOCK_AND_FREEZE", true)}
                      disabled={isUpdating}
                      className="w-full flex items-center justify-center gap-2 px-4 py-2.5 text-xs font-bold bg-gradient-to-r from-rose-600 to-red-600 hover:from-rose-500 hover:to-red-500 text-white rounded-xl shadow-lg shadow-rose-950/50 transition disabled:opacity-50"
                    >
                      <ShieldBan className="w-4 h-4" />
                      Xử lý nghiêm 1 chạm: Khóa Tài Khoản + Đóng Băng Ví Carbon + Đình Chỉ Ca &amp; Đóng Cảnh Báo
                    </button>
                  )}
                </div>
              )}
            </div>

            <div className="flex flex-wrap items-center justify-between gap-2 pt-4 border-t border-slate-800">
              <button
                onClick={() => setSelectedAlert(null)}
                className="px-4 py-2 text-sm font-medium text-slate-300 hover:text-white bg-slate-800 rounded-xl"
              >
                Đóng
              </button>

              {!isReadOnly && (
                <div className="flex items-center gap-2">
                  <button
                    onClick={() => handleResolveAlert(selectedAlert.id, "DISMISSED")}
                    disabled={isUpdating}
                    className="px-4 py-2 text-sm font-medium text-slate-400 hover:text-slate-200 bg-slate-800 hover:bg-slate-700 rounded-xl transition"
                  >
                    Bỏ qua (Cảnh báo giả)
                  </button>
                  <button
                    onClick={() => handleResolveAlert(selectedAlert.id, "RESOLVED")}
                    disabled={isUpdating}
                    className="px-4 py-2 text-sm font-semibold bg-emerald-500 hover:bg-emerald-600 text-white rounded-xl transition"
                  >
                    Xác nhận xử lý cảnh báo
                  </button>
                </div>
              )}
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
