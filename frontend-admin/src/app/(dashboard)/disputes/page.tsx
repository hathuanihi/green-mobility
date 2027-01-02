"use client";

import React, { useEffect, useState } from "react";
import Link from "next/link";
import { useAuth } from "@/lib/auth";
import { useToast } from "@/components/Toast";
import Header from "@/components/layout/Header";
import {
  AdminDisputeDetail,
  DisputeStats,
  TripDisputeItem,
  assignDispute,
  fetchDisputeDetail,
  fetchDisputeStats,
  fetchDisputes,
  resolveDispute,
} from "@/lib/disputeService";
import { formatCurrency, formatDateTime } from "@/lib/formatters";
import { getFraudAlertTitle, getDetectionSourceLabel } from "@/lib/fraudLabels";
import { AlertTriangle, CheckCircle2, Route, X } from "lucide-react";

const STATUS_BADGE: Record<string, string> = {
  OPEN: "bg-amber-500/15 text-amber-300 border-amber-500/30",
  INVESTIGATING: "bg-cyan-500/15 text-cyan-300 border-cyan-500/30",
  RESOLVED_REFUNDED: "bg-emerald-500/15 text-emerald-300 border-emerald-500/30",
  RESOLVED_COMPENSATED: "bg-purple-500/15 text-purple-300 border-purple-500/30",
  RESOLVED_NO_ACTION: "bg-slate-700/40 text-slate-300 border-slate-600",
  REJECTED: "bg-rose-500/15 text-rose-300 border-rose-500/30",
};

export default function DisputesPage() {
  const { user } = useAuth();
  const { showToast } = useToast();
  const isReadOnly = user?.role === "ROLE_OPERATOR";

  const [disputes, setDisputes] = useState<TripDisputeItem[]>([]);
  const [stats, setStats] = useState<DisputeStats | null>(null);
  const [statusFilter, setStatusFilter] = useState("ALL");
  const [detail, setDetail] = useState<AdminDisputeDetail | null>(null);
  const [resolutionStatus, setResolutionStatus] = useState<
    "RESOLVED_REFUNDED" | "RESOLVED_COMPENSATED" | "RESOLVED_NO_ACTION" | "REJECTED"
  >("RESOLVED_COMPENSATED");
  const [note, setNote] = useState("");
  const [refundAmount, setRefundAmount] = useState(15000);
  const [ecoPoints, setEcoPoints] = useState(200);

  const load = async () => {
    try {
      const [list, st] = await Promise.all([
        fetchDisputes({ status: statusFilter }),
        fetchDisputeStats(),
      ]);
      setDisputes(list);
      setStats(st);
    } catch (e) {
      console.error("Error loading disputes:", e);
    }
  };

  useEffect(() => {
    load();
  }, [statusFilter]);

  const openDetail = async (id: string) => {
    try {
      const d = await fetchDisputeDetail(id);
      setDetail(d);
      setNote("");
    } catch {
      showToast("Không tải được chi tiết khiếu nại", "error");
    }
  };

  const handleAssign = async (id: string) => {
    try {
      await assignDispute(id);
      showToast("Đã tiếp nhận xử lý khiếu nại", "success");
      load();
      openDetail(id);
    } catch (err: any) {
      showToast(err?.response?.data?.message || "Lỗi tiếp nhận", "error");
    }
  };

  const handleResolve = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!detail) return;
    if (note.trim().length < 10) {
      showToast("Ghi chú xử lý phải có ít nhất 10 ký tự", "error");
      return;
    }
    try {
      await resolveDispute(detail.dispute.id, {
        resolutionStatus,
        resolutionNote: note.trim(),
        refundAmountVnd: resolutionStatus === "RESOLVED_REFUNDED" ? Number(refundAmount) : undefined,
        compensationEcoPoints:
          resolutionStatus === "RESOLVED_COMPENSATED" ? Number(ecoPoints) : undefined,
      });
      showToast("Đã giải quyết khiếu nại thành công!", "success");
      setDetail(null);
      load();
    } catch (err: any) {
      showToast(err?.response?.data?.message || "Lỗi giải quyết khiếu nại", "error");
    }
  };

  return (
    <div className="space-y-6 max-w-7xl mx-auto pb-12">
      <Header
        title="Trung tâm Khiếu nại & Tranh chấp"
        description="Tiếp nhận phản ánh chuyến đi, đối chiếu GPS Replay & hoàn tiền/đền bù EcoPoints trên sổ cái kép"
      />

      {stats && (
        <div className="grid grid-cols-2 md:grid-cols-4 gap-4">
          <div className="p-4 rounded-2xl bg-slate-900/60 border border-slate-800">
            <p className="text-xs text-slate-400">Tổng khiếu nại</p>
            <p className="text-2xl font-extrabold text-white mt-1">{stats.total}</p>
          </div>
          <div className="p-4 rounded-2xl bg-slate-900/60 border border-amber-500/20">
            <p className="text-xs text-amber-300">Đang mở (OPEN)</p>
            <p className="text-2xl font-extrabold text-amber-400 mt-1">{stats.openCount}</p>
          </div>
          <div className="p-4 rounded-2xl bg-slate-900/60 border border-cyan-500/20">
            <p className="text-xs text-cyan-300">Đang điều tra</p>
            <p className="text-2xl font-extrabold text-cyan-400 mt-1">{stats.investigatingCount}</p>
          </div>
          <div className="p-4 rounded-2xl bg-slate-900/60 border border-emerald-500/20">
            <p className="text-xs text-emerald-300">Đã giải quyết (Hoàn/Đền bù)</p>
            <p className="text-2xl font-extrabold text-emerald-400 mt-1">
              {stats.resolvedRefundedCount + stats.resolvedCompensatedCount}
            </p>
          </div>
        </div>
      )}

      <div className="flex flex-wrap gap-2">
        {["ALL", "OPEN", "INVESTIGATING", "RESOLVED_REFUNDED", "RESOLVED_COMPENSATED", "REJECTED"].map(
          (st) => (
            <button
              key={st}
              onClick={() => setStatusFilter(st)}
              className={`px-3 py-1.5 rounded-xl text-xs font-semibold transition ${
                statusFilter === st
                  ? "bg-emerald-500 text-slate-950"
                  : "bg-slate-900 border border-slate-800 text-slate-400 hover:text-white"
              }`}
            >
              {st}
            </button>
          )
        )}
      </div>

      <div className="rounded-2xl bg-slate-900/60 border border-slate-800 overflow-x-auto">
        <table className="w-full text-xs text-left">
          <thead className="bg-slate-950/60 text-slate-400 border-b border-slate-800">
            <tr>
              <th className="p-3.5">Mã</th>
              <th className="p-3.5">Chuyến</th>
              <th className="p-3.5">Loại</th>
              <th className="p-3.5">Ưu tiên</th>
              <th className="p-3.5">Trạng thái</th>
              <th className="p-3.5">Ngày tạo</th>
              <th className="p-3.5 text-right">Thao tác</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-800/60 text-slate-300">
            {disputes.map((d) => (
              <tr key={d.id} className="hover:bg-slate-800/30">
                <td className="p-3.5 font-mono text-emerald-400">{d.disputeCode}</td>
                <td className="p-3.5 font-mono">{d.tripCode || d.tripId.slice(0, 8)}</td>
                <td className="p-3.5">{d.category}</td>
                <td className="p-3.5">{d.priority}</td>
                <td className="p-3.5">
                  <span
                    className={`px-2 py-0.5 rounded-full border text-[10px] font-semibold ${
                      STATUS_BADGE[d.status] || ""
                    }`}
                  >
                    {d.status}
                  </span>
                </td>
                <td className="p-3.5">{formatDateTime(d.createdAt)}</td>
                <td className="p-3.5 text-right">
                  <button
                    onClick={() => openDetail(d.id)}
                    className="px-3 py-1 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-200 font-semibold"
                  >
                    Chi tiết
                  </button>
                </td>
              </tr>
            ))}
            {disputes.length === 0 && (
              <tr>
                <td colSpan={7} className="p-8 text-center text-slate-500">
                  Không có khiếu nại phù hợp bộ lọc.
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>

      {detail && (
        <div className="fixed inset-0 z-50 bg-black/70 flex justify-end">
          <div className="w-full max-w-lg bg-slate-950 border-l border-slate-800 h-full overflow-y-auto p-6 space-y-5">
            <div className="flex items-center justify-between">
              <h3 className="font-bold text-white">{detail.dispute.disputeCode}</h3>
              <button onClick={() => setDetail(null)} className="text-slate-400 hover:text-white">
                <X className="w-5 h-5" />
              </button>
            </div>

            <div className="p-4 rounded-xl bg-slate-900 border border-slate-800 text-xs space-y-2">
              <p className="text-slate-400">
                Vai trò báo cáo: <strong className="text-white">{detail.dispute.reporterRole}</strong> • Danh mục:{" "}
                <strong className="text-white">{detail.dispute.category}</strong>
              </p>
              <p className="text-slate-200">{detail.dispute.description}</p>
              <Link
                href={`/trips/${detail.dispute.tripId}/replay`}
                className="inline-flex items-center gap-1.5 mt-2 px-3 py-1.5 rounded-lg bg-cyan-500/15 border border-cyan-500/30 text-cyan-300 font-semibold"
              >
                <Route className="w-3.5 h-3.5" /> Mở GPS Replay đối chiếu
              </Link>
            </div>

            {detail.trip && (
              <div className="p-4 rounded-xl bg-slate-900 border border-slate-800 text-xs space-y-1">
                <p className="font-semibold text-white mb-1">Chuyến đi {detail.trip.tripCode}</p>
                <p className="text-slate-400">
                  Cước gốc: {formatCurrency(detail.trip.fareAmount)} • Thực thu:{" "}
                  <strong className="text-emerald-400">{formatCurrency(detail.trip.finalAmount)}</strong>
                </p>
                <p className="text-slate-400">
                  Thanh toán: {detail.trip.paymentMethod} ({detail.trip.paymentStatus})
                </p>
              </div>
            )}

            {detail.fraudAlerts.length > 0 && (
              <div className="p-4 rounded-xl bg-rose-950/20 border border-rose-500/30 text-xs space-y-1">
                <p className="flex items-center gap-1.5 font-semibold text-rose-300">
                  <AlertTriangle className="w-3.5 h-3.5" /> {detail.fraudAlerts.length} cảnh báo gian lận liên quan
                </p>
                {detail.fraudAlerts.map((a) => (
                  <p key={a.id} className="text-rose-200/80">
                    • {getFraudAlertTitle(a.alertType)} ({getDetectionSourceLabel(a.detectionSource)}) — Mức rủi ro {a.riskScore}%
                  </p>
                ))}
              </div>
            )}

            {!isReadOnly &&
              (detail.dispute.status === "OPEN" || detail.dispute.status === "INVESTIGATING") && (
                <form onSubmit={handleResolve} className="space-y-3 p-4 rounded-xl bg-slate-900 border border-slate-800 text-xs">
                  {detail.dispute.status === "OPEN" && (
                    <button
                      type="button"
                      onClick={() => handleAssign(detail.dispute.id)}
                      className="w-full py-2 rounded-xl bg-cyan-500/20 border border-cyan-500/40 text-cyan-300 font-semibold"
                    >
                      Tiếp nhận điều tra (OPEN → INVESTIGATING)
                    </button>
                  )}
                  <label className="block space-y-1">
                    <span className="text-slate-400">Hướng giải quyết</span>
                    <select
                      value={resolutionStatus}
                      onChange={(e) => setResolutionStatus(e.target.value as any)}
                      className="w-full bg-slate-950 border border-slate-700 rounded-lg px-3 py-2 text-white"
                    >
                      <option value="RESOLVED_REFUNDED">Hoàn tiền về Ví Xanh</option>
                      <option value="RESOLVED_COMPENSATED">Đền bù EcoPoints thiện chí</option>
                      <option value="RESOLVED_NO_ACTION">Không điều chỉnh tài chính</option>
                      <option value="REJECTED">Từ chối khiếu nại</option>
                    </select>
                  </label>
                  {resolutionStatus === "RESOLVED_REFUNDED" && (
                    <label className="block space-y-1">
                      <span className="text-slate-400">Số tiền hoàn (VNĐ)</span>
                      <input
                        type="number"
                        value={refundAmount}
                        onChange={(e) => setRefundAmount(Number(e.target.value))}
                        className="w-full bg-slate-950 border border-slate-700 rounded-lg px-3 py-2 text-white"
                      />
                    </label>
                  )}
                  {resolutionStatus === "RESOLVED_COMPENSATED" && (
                    <label className="block space-y-1">
                      <span className="text-slate-400">Số điểm EcoPoints (1 – 5000)</span>
                      <input
                        type="number"
                        min={1}
                        max={5000}
                        value={ecoPoints}
                        onChange={(e) => setEcoPoints(Number(e.target.value))}
                        className="w-full bg-slate-950 border border-slate-700 rounded-lg px-3 py-2 text-white"
                      />
                    </label>
                  )}
                  <label className="block space-y-1">
                    <span className="text-slate-400">Ghi chú kết luận (≥ 10 ký tự)</span>
                    <textarea
                      rows={3}
                      required
                      value={note}
                      onChange={(e) => setNote(e.target.value)}
                      className="w-full bg-slate-950 border border-slate-700 rounded-lg px-3 py-2 text-white"
                    />
                  </label>
                  <button
                    type="submit"
                    className="w-full py-2.5 rounded-xl bg-emerald-500 hover:bg-emerald-400 text-slate-950 font-bold"
                  >
                    Xác nhận giải quyết
                  </button>
                </form>
              )}

            {detail.dispute.resolutionNote && (
              <div className="p-4 rounded-xl bg-emerald-950/20 border border-emerald-500/30 text-xs text-emerald-200 space-y-1">
                <p className="flex items-center gap-1.5 font-semibold">
                  <CheckCircle2 className="w-3.5 h-3.5" /> Kết luận: {detail.dispute.status}
                </p>
                <p>{detail.dispute.resolutionNote}</p>
              </div>
            )}
          </div>
        </div>
      )}
    </div>
  );
}
