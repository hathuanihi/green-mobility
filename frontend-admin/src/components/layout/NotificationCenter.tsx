"use client";

import React, { useEffect, useRef, useState } from "react";
import { useRouter } from "next/navigation";
import {
  Bell,
  BellRing,
  CheckCheck,
  ShieldAlert,
  UserCheck,
  Wallet,
  Sparkles,
  X,
} from "lucide-react";
import apiClient from "@/lib/api";
import { ApiResponse } from "@/types";
import { useToast } from "@/components/Toast";

interface NotificationItem {
  id: string;
  userId?: string;
  audience: string;
  type: string;
  title: string;
  body: string;
  payload?: string;
  fcmDeliveryStatus?: string;
  read: boolean;
  createdAt: string;
}

interface NotificationFeedResponse {
  items: NotificationItem[];
  unreadCount: number;
  fcmConfigured: boolean;
  deliveryMode: string;
}

export default function NotificationCenter() {
  const router = useRouter();
  const { showToast } = useToast();
  const [open, setOpen] = useState(false);
  const [items, setItems] = useState<NotificationItem[]>([]);
  const [unreadCount, setUnreadCount] = useState(0);
  const [deliveryMode, setDeliveryMode] = useState("HYBRID_STOMP_LOCAL");
  const [browserPerm, setBrowserPerm] = useState<string>("default");
  const seenIdsRef = useRef<Set<string>>(new Set());
  const initializedRef = useRef(false);
  const dropdownRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (typeof window !== "undefined" && "Notification" in window) {
      setBrowserPerm(window.Notification.permission);
    }
  }, []);

  useEffect(() => {
    const handleClickOutside = (e: MouseEvent) => {
      if (dropdownRef.current && !dropdownRef.current.contains(e.target as Node)) {
        setOpen(false);
      }
    };
    document.addEventListener("mousedown", handleClickOutside);
    return () => document.removeEventListener("mousedown", handleClickOutside);
  }, []);

  const requestBrowserPermission = async () => {
    if (typeof window === "undefined" || !("Notification" in window)) {
      showToast("Trình duyệt không hỗ trợ Browser Notification", "warning");
      return;
    }
    const perm = await window.Notification.requestPermission();
    setBrowserPerm(perm);
    if (perm === "granted") {
      showToast("Đã bật thông báo hệ thống trên Chrome / macOS!", "success");
      new window.Notification("Green Mobility Admin", {
        body: "Thông báo thời gian thực (Gian lận GPS, KYC, Rút tiền) đã được kích hoạt!",
      });
    }
  };

  const triggerOsNotification = (n: NotificationItem) => {
    const isUrgent = n.type.includes("FRAUD");
    showToast(`${n.title}: ${n.body}`, isUrgent ? "warning" : "info");

    if (
      typeof window !== "undefined" &&
      "Notification" in window &&
      window.Notification.permission === "granted"
    ) {
      try {
        const osNotif = new window.Notification(n.title, {
          body: n.body,
          tag: n.id,
        });
        osNotif.onclick = () => {
          window.focus();
          navigateForType(n.type);
          osNotif.close();
        };
      } catch {
        // Ignore OS notification errors
      }
    }
  };

  const fetchNotifications = async () => {
    try {
      const res = await apiClient.get<ApiResponse<NotificationFeedResponse>>(
        "/notifications?limit=25"
      );
      if (res.data.success && res.data.data) {
        const feed = res.data.data;
        const incoming = Array.isArray(feed.items) ? feed.items : [];
        setItems(incoming);
        setUnreadCount(Number(feed.unreadCount ?? 0));
        setDeliveryMode(feed.deliveryMode || "HYBRID_STOMP_LOCAL");

        if (!initializedRef.current) {
          incoming.forEach((n) => seenIdsRef.current.add(n.id));
          initializedRef.current = true;
        } else {
          for (const n of incoming) {
            if (!seenIdsRef.current.has(n.id)) {
              seenIdsRef.current.add(n.id);
              if (!n.read) {
                triggerOsNotification(n);
              }
            }
          }
        }
      }
    } catch {
      // Silent background polling
    }
  };

  useEffect(() => {
    fetchNotifications();
    const interval = setInterval(fetchNotifications, 3500);
    return () => clearInterval(interval);
  }, []);

  const navigateForType = (type: string) => {
    if (type.includes("FRAUD")) {
      router.push("/fraud-monitor");
    } else if (type.includes("KYC")) {
      router.push("/drivers");
    } else if (type.includes("WITHDRAWAL")) {
      router.push("/withdrawals");
    } else if (type.includes("TRIP")) {
      router.push("/trips/live-tracking");
    }
  };

  const handleItemClick = async (n: NotificationItem) => {
    if (!n.read) {
      try {
        await apiClient.patch(`/notifications/${n.id}/read`);
        setItems((prev) => prev.map((it) => (it.id === n.id ? { ...it, read: true } : it)));
        setUnreadCount((c) => Math.max(0, c - 1));
      } catch {}
    }
    setOpen(false);
    navigateForType(n.type);
  };

  const handleMarkAllRead = async () => {
    try {
      await apiClient.patch("/notifications/read-all");
      setItems((prev) => prev.map((it) => ({ ...it, read: true })));
      setUnreadCount(0);
    } catch {}
  };

  const renderIcon = (type: string) => {
    if (type.includes("FRAUD")) {
      return <ShieldAlert className="w-4 h-4 text-rose-400 shrink-0" />;
    }
    if (type.includes("KYC")) {
      return <UserCheck className="w-4 h-4 text-emerald-400 shrink-0" />;
    }
    if (type.includes("WITHDRAWAL")) {
      return <Wallet className="w-4 h-4 text-amber-400 shrink-0" />;
    }
    return <Sparkles className="w-4 h-4 text-cyan-400 shrink-0" />;
  };

  return (
    <div ref={dropdownRef} className="fixed top-5 right-6 z-40">
      <button
        onClick={() => setOpen((prev) => !prev)}
        className="relative flex items-center justify-center w-11 h-11 rounded-2xl bg-slate-900/90 hover:bg-slate-800 border border-slate-700/80 text-slate-200 shadow-xl backdrop-blur-md transition active:scale-95"
        title="Trung tâm Thông báo Thời gian thực"
      >
        {unreadCount > 0 ? (
          <BellRing className="w-5 h-5 text-emerald-400 animate-pulse" />
        ) : (
          <Bell className="w-5 h-5 text-slate-300" />
        )}
        {unreadCount > 0 && (
          <span className="absolute -top-1.5 -right-1.5 min-w-[20px] h-5 px-1 rounded-full bg-rose-500 text-white text-[10px] font-extrabold flex items-center justify-center border-2 border-slate-950 shadow">
            {unreadCount > 99 ? "99+" : unreadCount}
          </span>
        )}
      </button>

      {open && (
        <div className="absolute right-0 mt-3 w-96 max-w-[calc(100vw-2rem)] bg-slate-900/95 border border-slate-700/80 rounded-2xl shadow-2xl backdrop-blur-xl overflow-hidden animate-in fade-in zoom-in-95 duration-150">
          <div className="px-4 py-3.5 border-b border-slate-800 flex items-center justify-between">
            <div>
              <div className="flex items-center gap-2">
                <h3 className="font-bold text-sm text-white">Thông báo Điều hành</h3>
                <span className="px-1.5 py-0.5 rounded bg-emerald-500/15 border border-emerald-500/30 text-[10px] font-mono text-emerald-300">
                  {deliveryMode === "FCM_AND_STOMP" ? "FCM Live" : "Hybrid • FCM Ready"}
                </span>
              </div>
              <p className="text-[11px] text-slate-400 mt-0.5">
                {unreadCount > 0 ? `${unreadCount} thông báo chưa đọc` : "Đã xem tất cả thông báo"}
              </p>
            </div>
            <div className="flex items-center gap-1.5">
              {unreadCount > 0 && (
                <button
                  onClick={handleMarkAllRead}
                  className="p-1.5 rounded-lg bg-slate-800 hover:bg-slate-700 text-emerald-400 transition"
                  title="Đánh dấu tất cả đã đọc"
                >
                  <CheckCheck className="w-4 h-4" />
                </button>
              )}
              <button
                onClick={() => setOpen(false)}
                className="p-1.5 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-400 hover:text-white transition"
              >
                <X className="w-4 h-4" />
              </button>
            </div>
          </div>

          {browserPerm !== "granted" && (
            <div className="px-4 py-2.5 bg-amber-500/10 border-b border-amber-500/20 flex items-center justify-between gap-2">
              <span className="text-[11px] text-amber-200">
                Bật popup thông báo hệ thống macOS/Chrome?
              </span>
              <button
                onClick={requestBrowserPermission}
                className="px-2.5 py-1 rounded-lg bg-amber-500 hover:bg-amber-400 text-slate-950 font-bold text-[11px] shrink-0 transition"
              >
                Bật ngay
              </button>
            </div>
          )}

          <div className="max-h-96 overflow-y-auto divide-y divide-slate-800/80">
            {items.length === 0 ? (
              <div className="py-10 px-4 text-center text-xs text-slate-500">
                Chưa có thông báo nào. Cảnh báo gian lận GPS, hồ sơ KYC hoặc rút tiền mới sẽ hiện ngay tại đây!
              </div>
            ) : (
              items.map((n) => (
                <button
                  key={n.id}
                  onClick={() => handleItemClick(n)}
                  className={`w-full text-left px-4 py-3 hover:bg-slate-800/60 transition flex items-start gap-3 ${
                    !n.read ? "bg-emerald-500/5" : ""
                  }`}
                >
                  <div className="mt-0.5 w-8 h-8 rounded-xl bg-slate-800 border border-slate-700 flex items-center justify-center shrink-0">
                    {renderIcon(n.type)}
                  </div>
                  <div className="flex-1 min-w-0">
                    <div className="flex items-center justify-between gap-2">
                      <span className={`text-xs font-semibold truncate ${!n.read ? "text-white" : "text-slate-300"}`}>
                        {n.title}
                      </span>
                      {!n.read && <span className="w-2 h-2 rounded-full bg-emerald-400 shrink-0" />}
                    </div>
                    <p className="text-[11px] text-slate-400 mt-0.5 line-clamp-2 leading-relaxed">
                      {n.body}
                    </p>
                    <span className="text-[10px] text-slate-500 mt-1 block font-mono">
                      {new Date(n.createdAt).toLocaleTimeString("vi-VN", { hour: "2-digit", minute: "2-digit" })} •{" "}
                      {new Date(n.createdAt).toLocaleDateString("vi-VN")}
                    </span>
                  </div>
                </button>
              ))
            )}
          </div>
        </div>
      )}
    </div>
  );
}
