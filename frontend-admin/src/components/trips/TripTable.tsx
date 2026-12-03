"use client";

import React, { useEffect, useMemo, useState } from "react";
import Link from "next/link";
import { Eye, Car, Leaf, Radio, ChevronLeft, ChevronRight } from "lucide-react";
import { Trip } from "@/types";
import { VEHICLE_CONFIG, isActiveTrip } from "@/constants";
import { formatCurrency, formatDateTime } from "@/lib/formatters";
import TripStatusBadge from "./TripStatusBadge";

interface TripTableProps {
  trips: Trip[];
  isLoading: boolean;
  onViewDetails: (trip: Trip) => void;
}

export default function TripTable({
  trips,
  isLoading,
  onViewDetails,
}: TripTableProps) {
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(10);

  const totalItems = trips.length;
  const totalPages = Math.max(1, Math.ceil(totalItems / pageSize));

  useEffect(() => {
    if (page > totalPages) {
      setPage(totalPages);
    }
  }, [page, totalPages]);

  const paginatedTrips = useMemo(() => {
    const start = (page - 1) * pageSize;
    return trips.slice(start, start + pageSize);
  }, [trips, page, pageSize]);

  const pageNumbers = useMemo(() => {
    const pages: (number | "...")[] = [];
    if (totalPages <= 7) {
      for (let i = 1; i <= totalPages; i++) pages.push(i);
    } else {
      pages.push(1);
      if (page > 3) pages.push("...");
      const start = Math.max(2, page - 1);
      const end = Math.min(totalPages - 1, page + 1);
      for (let i = start; i <= end; i++) pages.push(i);
      if (page < totalPages - 2) pages.push("...");
      pages.push(totalPages);
    }
    return pages;
  }, [page, totalPages]);

  const startIdx = totalItems === 0 ? 0 : (page - 1) * pageSize + 1;
  const endIdx = Math.min(page * pageSize, totalItems);
  if (isLoading) {
    return (
      <div className="w-full bg-slate-900 border border-slate-800 rounded-2xl p-12 text-center">
        <div className="w-10 h-10 border-4 border-emerald-500/20 border-t-emerald-500 rounded-full animate-spin mx-auto mb-3" />
        <p className="text-sm text-slate-400 font-medium">Đang tải dữ liệu cuốc xe từ máy chủ...</p>
      </div>
    );
  }

  if (trips.length === 0) {
    return (
      <div className="w-full bg-slate-900 border border-slate-800 rounded-2xl p-12 text-center text-slate-400">
        <div className="w-12 h-12 rounded-2xl bg-slate-800 flex items-center justify-center mx-auto mb-3 text-slate-500">
          <Car className="w-6 h-6" />
        </div>
        <h4 className="text-base font-semibold text-white mb-1">Không tìm thấy cuốc xe nào</h4>
        <p className="text-xs text-slate-500 max-w-sm mx-auto">
          Hiện tại không có chuyến đi nào phù hợp với bộ lọc hoặc từ khóa tìm kiếm của bạn.
        </p>
      </div>
    );
  }

  return (
    <div className="w-full overflow-hidden border border-slate-800 rounded-2xl bg-slate-900/60 shadow-xl backdrop-blur-sm">
      <div className="overflow-x-auto">
        <table className="w-full text-left border-collapse text-sm">
          <thead>
            <tr className="border-b border-slate-800 bg-slate-950/60 text-slate-400 text-xs font-semibold uppercase tracking-wider">
              <th className="py-3.5 px-4">Mã Cuốc Xe</th>
              <th className="py-3.5 px-4">Phương Tiện</th>
              <th className="py-3.5 px-4">Lộ Trình</th>
              <th className="py-3.5 px-4">Tài Xế Nhận</th>
              <th className="py-3.5 px-4">Cước Phí</th>
              <th className="py-3.5 px-4">Quãng Đường TT</th>
              <th className="py-3.5 px-4">Thời Gian TT</th>
              <th className="py-3.5 px-4">Giảm CO2</th>
              <th className="py-3.5 px-4">Trạng Thái</th>
              <th className="py-3.5 px-4 text-right">Thao Tác</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-800/60 text-slate-300">
            {paginatedTrips.map((trip) => (
              <tr
                key={trip.tripId}
                className="hover:bg-slate-800/40 transition group cursor-pointer"
                onClick={() => onViewDetails(trip)}
              >
                {/* Trip Code */}
                <td className="py-4 px-4 font-mono font-bold text-white whitespace-nowrap">
                  <div>
                    <span className="text-emerald-400 group-hover:underline">{trip.tripCode}</span>
                    <p className="text-[11px] font-sans font-normal text-slate-500 mt-0.5">
                      {formatDateTime(trip.requestedAt)}
                    </p>
                  </div>
                </td>

                {/* Vehicle */}
                <td className="py-4 px-4 whitespace-nowrap">
                  <span className="text-xs text-slate-300 font-medium">
                    {VEHICLE_CONFIG[trip.vehicleType]?.icon}{" "}
                    {VEHICLE_CONFIG[trip.vehicleType]?.shortLabel || trip.vehicleType}
                  </span>
                </td>

                {/* Route */}
                <td className="py-4 px-4 max-w-xs">
                  <div className="space-y-0.5">
                    <p className="text-xs font-medium text-slate-200 truncate flex items-center gap-1">
                      <span className="w-1.5 h-1.5 rounded-full bg-emerald-400 shrink-0" />
                      {trip.pickupAddress}
                    </p>
                    <p className="text-xs text-slate-400 truncate flex items-center gap-1">
                      <span className="w-1.5 h-1.5 rounded-full bg-cyan-400 shrink-0" />
                      {trip.dropoffAddress}
                    </p>
                  </div>
                  <span className="text-[11px] text-slate-500 font-mono">
                    {trip.estimatedDistanceKm} km • {trip.estimatedDurationMinutes}m
                  </span>
                </td>

                {/* Driver */}
                <td className="py-4 px-4 whitespace-nowrap">
                  {trip.driver ? (
                    <div>
                      <p className="text-xs font-semibold text-white">{trip.driver.fullName}</p>
                      <p className="text-[11px] text-slate-400 font-mono">{trip.driver.licensePlate}</p>
                    </div>
                  ) : (
                    <span className="text-xs text-slate-500 italic">
                      {trip.status === "SEARCHING" ? "Đang quét..." : "Chưa có"}
                    </span>
                  )}
                </td>

                {/* Fare */}
                <td className="py-4 px-4 whitespace-nowrap font-mono font-bold text-slate-100">
                  {formatCurrency(trip.finalAmountVnd)}
                </td>

                {/* Actual Distance */}
                <td className="py-4 px-4 whitespace-nowrap font-mono text-xs">
                  {trip.status === "COMPLETED" ? (
                    <span className="text-emerald-400 font-bold">
                      {trip.actualDistanceM
                        ? `${(trip.actualDistanceM / 1000).toFixed(1)} km`
                        : `${trip.estimatedDistanceKm} km`}
                    </span>
                  ) : isActiveTrip(trip.status) ? (
                    <span className="text-amber-400 font-semibold text-[11px] animate-pulse">
                      Đang di chuyển
                    </span>
                  ) : (
                    <span className="text-slate-500">-</span>
                  )}
                </td>

                {/* Actual Duration */}
                <td className="py-4 px-4 whitespace-nowrap font-mono text-xs">
                  {trip.status === "COMPLETED" ? (
                    <span className="text-slate-200">
                      {trip.actualDurationS
                        ? `${Math.max(1, Math.round(trip.actualDurationS / 60))} phút`
                        : `${trip.estimatedDurationMinutes} phút`}
                    </span>
                  ) : isActiveTrip(trip.status) ? (
                    <span className="text-slate-400 text-[11px]">
                      ~{trip.estimatedDurationMinutes}m
                    </span>
                  ) : (
                    <span className="text-slate-500">-</span>
                  )}
                </td>

                {/* CO2 Saved */}
                <td className="py-4 px-4 whitespace-nowrap">
                  <span className="inline-flex items-center gap-1 text-xs font-bold text-emerald-400 font-mono">
                    <Leaf className="w-3 h-3" />
                    +{trip.co2SavedGrams}g
                  </span>
                </td>

                {/* Status */}
                <td className="py-4 px-4 whitespace-nowrap">
                  <TripStatusBadge status={trip.status} size="sm" />
                </td>

                {/* Action */}
                <td className="py-4 px-4 text-right whitespace-nowrap">
                  <div className="inline-flex items-center gap-2 justify-end">
                    {isActiveTrip(trip.status) && (
                      <Link
                        href={`/trips/live-tracking?tripId=${trip.tripId}`}
                        onClick={(e) => e.stopPropagation()}
                        className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-lg bg-emerald-500/10 hover:bg-emerald-500/20 text-emerald-400 text-xs font-semibold border border-emerald-500/30 transition shadow-sm"
                        title="Giám sát trực tiếp trên bản đồ"
                      >
                        <Radio className="w-3.5 h-3.5 text-emerald-400 animate-pulse" />
                        <span>Live</span>
                      </Link>
                    )}
                    <button
                      onClick={(e) => {
                        e.stopPropagation();
                        onViewDetails(trip);
                      }}
                      className="p-1.5 rounded-lg bg-slate-800/80 hover:bg-emerald-500/20 text-slate-400 hover:text-emerald-400 transition"
                      title="Xem chi tiết chuyến đi"
                    >
                      <Eye className="w-4 h-4" />
                    </button>
                  </div>
                </td>

              </tr>
            ))}
          </tbody>
        </table>
      </div>

      {/* Pagination Bar */}
      <div className="px-4 py-3.5 border-t border-slate-800 bg-slate-950/60 flex flex-col sm:flex-row items-center justify-between gap-3 text-xs text-slate-400">
        <div className="flex items-center gap-3">
          <span>
            Hiển thị <strong className="text-white">{startIdx}–{endIdx}</strong> /{" "}
            <strong className="text-emerald-400">{totalItems}</strong> chuyến đi (mới nhất trước)
          </span>
          <select
            value={pageSize}
            onChange={(e) => {
              setPageSize(Number(e.target.value));
              setPage(1);
            }}
            className="bg-slate-900 border border-slate-700 rounded-lg px-2 py-1 text-xs text-slate-200 focus:outline-none focus:border-emerald-500"
          >
            <option value={10}>10 / trang</option>
            <option value={20}>20 / trang</option>
            <option value={50}>50 / trang</option>
          </select>
        </div>

        <div className="flex items-center gap-1.5">
          <button
            onClick={() => setPage((p) => Math.max(1, p - 1))}
            disabled={page <= 1}
            className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg bg-slate-900 border border-slate-800 text-slate-300 hover:bg-slate-800 hover:text-white disabled:opacity-40 disabled:cursor-not-allowed transition"
          >
            <ChevronLeft className="w-3.5 h-3.5" />
            <span>Trước</span>
          </button>

          {pageNumbers.map((item, idx) =>
            item === "..." ? (
              <span key={`dots-${idx}`} className="px-2 text-slate-500">
                ...
              </span>
            ) : (
              <button
                key={item}
                onClick={() => setPage(item)}
                className={`min-w-[32px] h-8 px-2 rounded-lg font-semibold transition ${
                  page === item
                    ? "bg-emerald-500 text-slate-950 shadow-sm shadow-emerald-500/20"
                    : "bg-slate-900 border border-slate-800 text-slate-300 hover:bg-slate-800 hover:text-white"
                }`}
              >
                {item}
              </button>
            )
          )}

          <button
            onClick={() => setPage((p) => Math.min(totalPages, p + 1))}
            disabled={page >= totalPages}
            className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg bg-slate-900 border border-slate-800 text-slate-300 hover:bg-slate-800 hover:text-white disabled:opacity-40 disabled:cursor-not-allowed transition"
          >
            <span>Sau</span>
            <ChevronRight className="w-3.5 h-3.5" />
          </button>
        </div>
      </div>
    </div>
  );
}
