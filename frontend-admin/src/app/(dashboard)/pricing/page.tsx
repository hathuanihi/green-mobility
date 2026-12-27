"use client";

import React, { useEffect, useState } from "react";
import { useAuth } from "@/lib/auth";
import { useToast } from "@/components/Toast";
import Header from "@/components/layout/Header";
import {
  FareConfigItem,
  PromoCampaignItem,
  fetchActiveFares,
  fetchFareHistory,
  updateFareConfig,
  fetchPromos,
  createPromo,
  togglePromoStatus,
} from "@/lib/pricingService";
import { VEHICLE_TYPE_LABELS } from "@/constants";
import { formatCurrency, formatDateTime } from "@/lib/formatters";
import { Plus, Sliders, Tag, History, Power } from "lucide-react";

export default function PricingPage() {
  const { user } = useAuth();
  const { showToast } = useToast();
  const isReadOnly = user?.role === "ROLE_OPERATOR";

  const [tab, setTab] = useState<"FARES" | "PROMOS">("FARES");
  const [fares, setFares] = useState<FareConfigItem[]>([]);
  const [history, setHistory] = useState<FareConfigItem[]>([]);
  const [promos, setPromos] = useState<PromoCampaignItem[]>([]);
  const [editingFare, setEditingFare] = useState<FareConfigItem | null>(null);
  const [changeReason, setChangeReason] = useState("");
  const [showPromoModal, setShowPromoModal] = useState(false);
  const [promoForm, setPromoForm] = useState({
    code: "",
    title: "",
    discountType: "PERCENT" as "PERCENT" | "FIXED_VND",
    discountValue: 20,
    maxDiscountVnd: 15000,
    minFareVnd: 20000,
    maxTotalUses: 100,
    maxUsesPerUser: 2,
    daysValid: 30,
  });

  const loadAll = async () => {
    try {
      const [f, h, p] = await Promise.all([fetchActiveFares(), fetchFareHistory(), fetchPromos()]);
      setFares(f);
      setHistory(h);
      setPromos(p);
    } catch (e) {
      console.error("Failed loading pricing:", e);
    }
  };

  useEffect(() => {
    loadAll();
  }, []);

  const handleSaveFare = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!editingFare) return;
    if (changeReason.trim().length < 10) {
      showToast("Lý do thay đổi biểu giá phải có ít nhất 10 ký tự!", "error");
      return;
    }
    try {
      await updateFareConfig(editingFare.vehicleType, {
        baseFareVnd: editingFare.baseFareVnd,
        baseDistanceKm: editingFare.baseDistanceKm,
        ratePerKmVnd: editingFare.ratePerKmVnd,
        ratePerMinuteVnd: editingFare.ratePerMinuteVnd,
        nightSurchargeVnd: editingFare.nightSurchargeVnd,
        nightStartHour: editingFare.nightStartHour,
        nightEndHour: editingFare.nightEndHour,
        peakMultiplier: editingFare.peakMultiplier,
        peakWindows: editingFare.peakWindows,
        minFareVnd: editingFare.minFareVnd,
        cancelFeeVnd: editingFare.cancelFeeVnd,
        changeReason: changeReason.trim(),
      });
      showToast("Đã phát hành phiên bản biểu giá mới!", "success");
      setEditingFare(null);
      setChangeReason("");
      loadAll();
    } catch (err: any) {
      showToast(err?.response?.data?.message || "Lỗi cập nhật biểu giá", "error");
    }
  };

  const handleCreatePromo = async (e: React.FormEvent) => {
    e.preventDefault();
    try {
      const now = new Date();
      const end = new Date(now.getTime() + promoForm.daysValid * 86400 * 1000);
      await createPromo({
        code: promoForm.code.trim().toUpperCase(),
        title: promoForm.title.trim(),
        discountType: promoForm.discountType,
        discountValue: Number(promoForm.discountValue),
        maxDiscountVnd: promoForm.discountType === "PERCENT" ? Number(promoForm.maxDiscountVnd) : null,
        minFareVnd: Number(promoForm.minFareVnd),
        applicableVehicleTypes: ["ELECTRIC_MOTORBIKE", "ELECTRIC_CAR_4SEAT", "ELECTRIC_CAR_7SEAT"],
        maxTotalUses: Number(promoForm.maxTotalUses),
        maxUsesPerUser: Number(promoForm.maxUsesPerUser),
        startsAt: now.toISOString(),
        endsAt: end.toISOString(),
      });
      showToast("Đã tạo chiến dịch khuyến mãi mới!", "success");
      setShowPromoModal(false);
      loadAll();
    } catch (err: any) {
      showToast(err?.response?.data?.message || "Lỗi tạo chiến dịch khuyến mãi", "error");
    }
  };

  const handleTogglePromo = async (p: PromoCampaignItem) => {
    try {
      await togglePromoStatus(p.id, !p.isActive);
      showToast(!p.isActive ? "Đã kích hoạt mã khuyến mãi" : "Đã tạm dừng mã khuyến mãi", "success");
      loadAll();
    } catch (err: any) {
      showToast(err?.response?.data?.message || "Lỗi cập nhật trạng thái", "error");
    }
  };

  return (
    <div className="space-y-6 max-w-7xl mx-auto pb-12">
      <Header
        title="Giá cước Động & Chiến dịch Khuyến mãi"
        description="Quản trị phiên bản bảng giá theo dòng xe điện (giờ cao điểm & phụ thu đêm) và mã khuyến mãi nền tảng"
      />

      {isReadOnly && (
        <div className="px-4 py-2.5 rounded-xl bg-amber-500/10 border border-amber-500/30 text-amber-300 text-xs">
          Tài khoản <strong>ROLE_OPERATOR</strong> chỉ có quyền xem (Read-Only).
        </div>
      )}

      <div className="flex items-center justify-between">
        <div className="flex gap-2 bg-slate-900/60 border border-slate-800 p-1 rounded-xl">
          <button
            onClick={() => setTab("FARES")}
            className={`flex items-center gap-1.5 px-4 py-2 rounded-lg text-xs font-semibold ${
              tab === "FARES" ? "bg-emerald-500 text-slate-950" : "text-slate-400 hover:text-white"
            }`}
          >
            <Sliders className="w-3.5 h-3.5" /> Biểu giá Xe điện
          </button>
          <button
            onClick={() => setTab("PROMOS")}
            className={`flex items-center gap-1.5 px-4 py-2 rounded-lg text-xs font-semibold ${
              tab === "PROMOS" ? "bg-emerald-500 text-slate-950" : "text-slate-400 hover:text-white"
            }`}
          >
            <Tag className="w-3.5 h-3.5" /> Chiến dịch Khuyến mãi ({promos.length})
          </button>
        </div>

        {tab === "PROMOS" && !isReadOnly && (
          <button
            onClick={() => setShowPromoModal(true)}
            className="flex items-center gap-1.5 px-4 py-2 rounded-xl bg-emerald-500 hover:bg-emerald-400 text-slate-950 text-xs font-bold"
          >
            <Plus className="w-4 h-4" /> Tạo mã khuyến mãi
          </button>
        )}
      </div>

      {tab === "FARES" ? (
        <div className="space-y-6">
          <div className="grid grid-cols-1 md:grid-cols-3 gap-5">
            {fares.map((f) => (
              <div key={f.id} className="p-5 rounded-2xl bg-slate-900/60 border border-slate-800 space-y-3">
                <div className="flex items-center justify-between">
                  <h3 className="font-bold text-white text-sm">
                    {VEHICLE_TYPE_LABELS[f.vehicleType] || f.vehicleType}
                  </h3>
                  <span className="px-2 py-0.5 text-[10px] rounded-full bg-emerald-500/15 text-emerald-300 border border-emerald-500/30">
                    Active
                  </span>
                </div>
                <div className="space-y-1.5 text-xs text-slate-300">
                  <div className="flex justify-between">
                    <span className="text-slate-400">Giá mở cửa ({f.baseDistanceKm}km):</span>
                    <span className="font-mono font-semibold">{formatCurrency(f.baseFareVnd)}</span>
                  </div>
                  <div className="flex justify-between">
                    <span className="text-slate-400">Đơn giá mỗi km tiếp:</span>
                    <span className="font-mono font-semibold">{formatCurrency(f.ratePerKmVnd)}</span>
                  </div>
                  <div className="flex justify-between">
                    <span className="text-slate-400">Phụ thu đêm ({f.nightStartHour}h-{f.nightEndHour}h):</span>
                    <span className="font-mono">{formatCurrency(f.nightSurchargeVnd)}</span>
                  </div>
                  <div className="flex justify-between">
                    <span className="text-slate-400">Hệ số giờ cao điểm:</span>
                    <span className="font-mono text-amber-300 font-bold">{f.peakMultiplier}x</span>
                  </div>
                </div>
                <p className="text-[11px] text-slate-500 italic line-clamp-2">{f.changeReason}</p>
                {!isReadOnly && (
                  <button
                    onClick={() => {
                      setEditingFare({ ...f });
                      setChangeReason("");
                    }}
                    className="w-full py-2 rounded-xl bg-slate-800 hover:bg-emerald-500/20 hover:text-emerald-300 text-xs font-semibold transition border border-slate-700"
                  >
                    Cập nhật phiên bản mới
                  </button>
                )}
              </div>
            ))}
          </div>

          <div className="p-5 rounded-2xl bg-slate-900/60 border border-slate-800">
            <h3 className="flex items-center gap-2 font-bold text-sm text-white mb-4">
              <History className="w-4 h-4 text-emerald-400" /> Lịch sử Phiên bản Biểu giá
            </h3>
            <div className="overflow-x-auto">
              <table className="w-full text-xs text-left">
                <thead className="text-slate-400 border-b border-slate-800">
                  <tr>
                    <th className="py-2 pr-4">Loại xe</th>
                    <th className="py-2 pr-4">Mở cửa</th>
                    <th className="py-2 pr-4">Giá/km</th>
                    <th className="py-2 pr-4">Cao điểm</th>
                    <th className="py-2 pr-4">Hiệu lực từ</th>
                    <th className="py-2 pr-4">Lý do</th>
                    <th className="py-2">Trạng thái</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-800/60 text-slate-300">
                  {history.map((h) => (
                    <tr key={h.id}>
                      <td className="py-2.5 pr-4">{VEHICLE_TYPE_LABELS[h.vehicleType] || h.vehicleType}</td>
                      <td className="py-2.5 pr-4 font-mono">{formatCurrency(h.baseFareVnd)}</td>
                      <td className="py-2.5 pr-4 font-mono">{formatCurrency(h.ratePerKmVnd)}</td>
                      <td className="py-2.5 pr-4 font-mono">{h.peakMultiplier}x</td>
                      <td className="py-2.5 pr-4">{formatDateTime(h.effectiveFrom)}</td>
                      <td className="py-2.5 pr-4 text-slate-400 max-w-xs truncate">{h.changeReason}</td>
                      <td className="py-2.5">
                        {h.isActive ? (
                          <span className="text-emerald-400 font-semibold">Đang áp dụng</span>
                        ) : (
                          <span className="text-slate-500">Đã lưu trữ</span>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>
        </div>
      ) : (
        <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-4">
          {promos.map((p) => {
            const pct = Math.min(100, Math.round((p.usedCount / Math.max(1, p.maxTotalUses)) * 100));
            return (
              <div key={p.id} className="p-4 rounded-2xl bg-slate-900/60 border border-slate-800 space-y-3">
                <div className="flex items-start justify-between">
                  <div>
                    <span className="font-mono text-sm font-bold text-emerald-400">{p.code}</span>
                    <p className="text-xs text-slate-200 font-medium mt-0.5">{p.title}</p>
                  </div>
                  {!isReadOnly && (
                    <button
                      onClick={() => handleTogglePromo(p)}
                      className={`p-1.5 rounded-lg border ${
                        p.isActive
                          ? "bg-emerald-500/10 border-emerald-500/30 text-emerald-400"
                          : "bg-slate-800 border-slate-700 text-slate-500"
                      }`}
                      title={p.isActive ? "Đang bật — nhấn để tạm dừng" : "Đang tắt — nhấn để bật"}
                    >
                      <Power className="w-3.5 h-3.5" />
                    </button>
                  )}
                </div>
                <div className="text-xs text-slate-400 space-y-1">
                  <p>
                    Giảm:{" "}
                    <strong className="text-white">
                      {p.discountType === "PERCENT"
                        ? `${p.discountValue}% (tối đa ${formatCurrency(p.maxDiscountVnd || 0)})`
                        : formatCurrency(p.discountValue)}
                    </strong>
                  </p>
                  <p>Cước tối thiểu: {formatCurrency(p.minFareVnd)}</p>
                  <p>Hết hạn: {formatDateTime(p.endsAt)}</p>
                </div>
                <div>
                  <div className="flex justify-between text-[11px] text-slate-400 mb-1">
                    <span>Đã dùng</span>
                    <span className="font-mono">
                      {p.usedCount} / {p.maxTotalUses} ({pct}%)
                    </span>
                  </div>
                  <div className="h-2 rounded-full bg-slate-800 overflow-hidden">
                    <div className="h-full bg-emerald-500" style={{ width: `${pct}%` }} />
                  </div>
                </div>
              </div>
            );
          })}
          {promos.length === 0 && (
            <div className="col-span-full p-8 text-center text-sm text-slate-400 rounded-2xl border border-dashed border-slate-800">
              Chưa có chiến dịch khuyến mãi nào.
            </div>
          )}
        </div>
      )}

      {/* Modal cập nhật biểu giá */}
      {editingFare && (
        <div className="fixed inset-0 z-50 bg-black/70 flex items-center justify-center p-4">
          <form
            onSubmit={handleSaveFare}
            className="w-full max-w-md rounded-2xl bg-slate-900 border border-slate-700 p-6 space-y-4"
          >
            <h3 className="font-bold text-white">
              Cập nhật biểu giá: {VEHICLE_TYPE_LABELS[editingFare.vehicleType]}
            </h3>
            <div className="grid grid-cols-2 gap-3 text-xs">
              <label className="space-y-1">
                <span className="text-slate-400">Giá mở cửa (VNĐ)</span>
                <input
                  type="number"
                  value={editingFare.baseFareVnd}
                  onChange={(e) => setEditingFare({ ...editingFare, baseFareVnd: Number(e.target.value) })}
                  className="w-full bg-slate-950 border border-slate-700 rounded-lg px-3 py-2 text-white"
                />
              </label>
              <label className="space-y-1">
                <span className="text-slate-400">Giá / km (VNĐ)</span>
                <input
                  type="number"
                  value={editingFare.ratePerKmVnd}
                  onChange={(e) => setEditingFare({ ...editingFare, ratePerKmVnd: Number(e.target.value) })}
                  className="w-full bg-slate-950 border border-slate-700 rounded-lg px-3 py-2 text-white"
                />
              </label>
              <label className="space-y-1">
                <span className="text-slate-400">Phụ thu đêm (VNĐ)</span>
                <input
                  type="number"
                  value={editingFare.nightSurchargeVnd}
                  onChange={(e) =>
                    setEditingFare({ ...editingFare, nightSurchargeVnd: Number(e.target.value) })
                  }
                  className="w-full bg-slate-950 border border-slate-700 rounded-lg px-3 py-2 text-white"
                />
              </label>
              <label className="space-y-1">
                <span className="text-slate-400">Hệ số cao điểm (1.0–3.0)</span>
                <input
                  type="number"
                  step="0.05"
                  min="1"
                  max="3"
                  value={editingFare.peakMultiplier}
                  onChange={(e) => setEditingFare({ ...editingFare, peakMultiplier: Number(e.target.value) })}
                  className="w-full bg-slate-950 border border-slate-700 rounded-lg px-3 py-2 text-white"
                />
              </label>
            </div>
            <label className="block space-y-1 text-xs">
              <span className="text-slate-400">Lý do thay đổi (bắt buộc ≥ 10 ký tự)</span>
              <textarea
                rows={3}
                value={changeReason}
                onChange={(e) => setChangeReason(e.target.value)}
                required
                className="w-full bg-slate-950 border border-slate-700 rounded-lg px-3 py-2 text-white"
                placeholder="Ví dụ: Điều chỉnh giá khung giờ cao điểm TP.HCM quý 4/2026..."
              />
            </label>
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setEditingFare(null)}
                className="px-4 py-2 rounded-xl bg-slate-800 text-xs text-slate-300"
              >
                Hủy
              </button>
              <button
                type="submit"
                className="px-4 py-2 rounded-xl bg-emerald-500 text-slate-950 text-xs font-bold"
              >
                Lưu phiên bản mới
              </button>
            </div>
          </form>
        </div>
      )}

      {/* Modal tạo mã khuyến mãi */}
      {showPromoModal && (
        <div className="fixed inset-0 z-50 bg-black/70 flex items-center justify-center p-4">
          <form
            onSubmit={handleCreatePromo}
            className="w-full max-w-md rounded-2xl bg-slate-900 border border-slate-700 p-6 space-y-3 text-xs"
          >
            <h3 className="font-bold text-white text-sm">Tạo Chiến dịch Khuyến mãi</h3>
            <div className="grid grid-cols-2 gap-3">
              <label className="space-y-1">
                <span className="text-slate-400">Mã code</span>
                <input
                  required
                  value={promoForm.code}
                  onChange={(e) => setPromoForm({ ...promoForm, code: e.target.value.toUpperCase() })}
                  placeholder="GREENNEW20"
                  className="w-full bg-slate-950 border border-slate-700 rounded-lg px-3 py-2 text-white font-mono"
                />
              </label>
              <label className="space-y-1">
                <span className="text-slate-400">Loại giảm</span>
                <select
                  value={promoForm.discountType}
                  onChange={(e) =>
                    setPromoForm({ ...promoForm, discountType: e.target.value as "PERCENT" | "FIXED_VND" })
                  }
                  className="w-full bg-slate-950 border border-slate-700 rounded-lg px-3 py-2 text-white"
                >
                  <option value="PERCENT">Phần trăm (%)</option>
                  <option value="FIXED_VND">Số tiền cố định (VNĐ)</option>
                </select>
              </label>
            </div>
            <label className="block space-y-1">
              <span className="text-slate-400">Tiêu đề chiến dịch</span>
              <input
                required
                value={promoForm.title}
                onChange={(e) => setPromoForm({ ...promoForm, title: e.target.value })}
                className="w-full bg-slate-950 border border-slate-700 rounded-lg px-3 py-2 text-white"
              />
            </label>
            <div className="grid grid-cols-2 gap-3">
              <label className="space-y-1">
                <span className="text-slate-400">Giá trị giảm</span>
                <input
                  type="number"
                  value={promoForm.discountValue}
                  onChange={(e) => setPromoForm({ ...promoForm, discountValue: Number(e.target.value) })}
                  className="w-full bg-slate-950 border border-slate-700 rounded-lg px-3 py-2 text-white"
                />
              </label>
              <label className="space-y-1">
                <span className="text-slate-400">Tổng lượt tối đa</span>
                <input
                  type="number"
                  value={promoForm.maxTotalUses}
                  onChange={(e) => setPromoForm({ ...promoForm, maxTotalUses: Number(e.target.value) })}
                  className="w-full bg-slate-950 border border-slate-700 rounded-lg px-3 py-2 text-white"
                />
              </label>
              <label className="space-y-1">
                <span className="text-slate-400">Cước tối thiểu</span>
                <input
                  type="number"
                  value={promoForm.minFareVnd}
                  onChange={(e) => setPromoForm({ ...promoForm, minFareVnd: Number(e.target.value) })}
                  className="w-full bg-slate-950 border border-slate-700 rounded-lg px-3 py-2 text-white"
                />
              </label>
              <label className="space-y-1">
                <span className="text-slate-400">Thời hạn (ngày)</span>
                <input
                  type="number"
                  value={promoForm.daysValid}
                  onChange={(e) => setPromoForm({ ...promoForm, daysValid: Number(e.target.value) })}
                  className="w-full bg-slate-950 border border-slate-700 rounded-lg px-3 py-2 text-white"
                />
              </label>
            </div>
            <div className="flex justify-end gap-2 pt-2">
              <button
                type="button"
                onClick={() => setShowPromoModal(false)}
                className="px-4 py-2 rounded-xl bg-slate-800 text-slate-300"
              >
                Hủy
              </button>
              <button type="submit" className="px-4 py-2 rounded-xl bg-emerald-500 text-slate-950 font-bold">
                Tạo chiến dịch
              </button>
            </div>
          </form>
        </div>
      )}
    </div>
  );
}
