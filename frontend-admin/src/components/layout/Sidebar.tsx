"use client";

import React from "react";
import Link from "next/link";
import { usePathname } from "next/navigation";
import {
  Car,
  Leaf,
  TrendingUp,
  ShieldCheck,
  Sliders,
  Users,
  Bot,
  Activity,
  LogOut,
  ChevronRight,
  Radio,
  CreditCard,
  ArrowDownCircle,
  BarChart3,
  Gift,
  BookOpenCheck,
  Trophy,
  Tag,
  Scale,
} from "lucide-react";
import { useAuth } from "@/lib/auth";

const navItems = [
  { href: "/", label: "Tổng quan Hệ thống", icon: Activity },
  { href: "/reports", label: "Báo cáo ESG & Xếp hạng", icon: Trophy },
  { href: "/drivers", label: "Tài xế & KYC", icon: Users },
  { href: "/vehicles", label: "Phương tiện Xe điện", icon: Car },
  { href: "/trips", label: "Chuyến đi & Replay", icon: TrendingUp },
  { href: "/trips/live-tracking", label: "Live Tracking", icon: Radio },
  { href: "/payments", label: "Giao dịch Thanh toán", icon: CreditCard },
  { href: "/withdrawals", label: "Duyệt Rút tiền", icon: ArrowDownCircle },
  { href: "/finance", label: "Đối soát & Tài chính", icon: BarChart3 },
  { href: "/incentives/catalog", label: "Eco-Store & Khuyến khích", icon: Gift },
  { href: "/incentives/ledger-audit", label: "Kiểm toán Sổ cái 3 Tiền tệ", icon: BookOpenCheck },
  { href: "/emissions", label: "Hệ số Phát thải", icon: Sliders },
  { href: "/pricing", label: "Giá cước & Khuyến mãi", icon: Tag },
  { href: "/disputes", label: "Khiếu nại & Tranh chấp", icon: Scale },
  { href: "/fraud-monitor", label: "Giám sát Gian lận", icon: ShieldCheck },
  { href: "/ai-copilot", label: "AI Admin Copilot", icon: Bot },
];

export default function Sidebar() {
  const pathname = usePathname();
  const { user, logout } = useAuth();

  const isActive = (path: string) => {
    if (path === "/") {
      return pathname === "/";
    }
    if (path === "/trips") {
      return pathname === "/trips";
    }
    return pathname?.startsWith(path);
  };


  return (
    <aside className="w-64 border-r border-slate-800 bg-slate-900/60 backdrop-blur-md flex flex-col shrink-0 h-screen sticky top-0 overflow-hidden">
      {/* Brand Logo (pinned top) */}
      <div className="px-5 pt-5 pb-4 shrink-0">
        <Link href="/" className="flex items-center gap-3 group">
          <div className="w-10 h-10 rounded-xl bg-emerald-500/20 border border-emerald-500/40 flex items-center justify-center text-emerald-400 group-hover:scale-105 transition shrink-0">
            <Leaf className="w-6 h-6" />
          </div>
          <div className="min-w-0">
            <h1 className="font-bold text-lg leading-tight text-white tracking-tight truncate">
              Green Mobility
            </h1>
            <p className="text-xs text-emerald-400 font-medium">Admin Portal 1.0</p>
          </div>
        </Link>
      </div>

      {/* Scrollable Navigation */}
      <nav className="flex-1 min-h-0 overflow-y-auto px-4 pb-3 space-y-1 text-sm">
        {navItems.map((item) => {
          const Icon = item.icon;
          const active = isActive(item.href);
          return (
            <Link
              key={item.href}
              href={item.href}
              className={`flex items-center justify-between gap-2 px-3 py-2 rounded-xl font-medium transition ${
                active
                  ? "bg-emerald-500/10 text-emerald-400 border border-emerald-500/20 shadow-sm shadow-emerald-950"
                  : "text-slate-400 hover:text-slate-100 hover:bg-slate-800/60"
              }`}
            >
              <div className="flex items-center gap-3 min-w-0">
                <Icon className={`w-4 h-4 shrink-0 ${active ? "text-emerald-400" : "text-slate-400"}`} />
                <span className="truncate">{item.label}</span>
              </div>
              {active && <ChevronRight className="w-4 h-4 shrink-0 text-emerald-400" />}
            </Link>
          );
        })}
      </nav>

      {/* User Info & Logout (pinned bottom — always visible) */}
      <div className="px-5 py-4 border-t border-slate-800 bg-slate-900/80 space-y-3 shrink-0">
        <div className="flex items-center gap-3">
          <div className="w-9 h-9 rounded-xl bg-emerald-500/20 border border-emerald-500/30 flex items-center justify-center text-xs font-bold text-emerald-400 shrink-0">
            {user?.fullName ? user.fullName.substring(0, 2).toUpperCase() : "AD"}
          </div>
          <div className="flex-1 min-w-0">
            <p className="text-sm font-semibold text-slate-200 truncate">
              {user?.fullName || "Admin Quản trị"}
            </p>
            <p className="text-xs text-slate-400 truncate">
              {user?.phoneNumber || "admin@greenmobility.vn"}
            </p>
            {user?.role && (
              <span className="inline-block mt-0.5 px-1.5 py-0.5 rounded text-[9px] font-mono bg-emerald-500/15 text-emerald-300 border border-emerald-500/20">
                {user.role.replace("ROLE_", "")}
              </span>
            )}
          </div>
        </div>

        <button
          onClick={logout}
          className="w-full flex items-center gap-2.5 px-3 py-2 text-xs font-medium text-slate-400 hover:text-rose-400 hover:bg-rose-500/10 rounded-lg transition border border-transparent hover:border-rose-500/20"
        >
          <LogOut className="w-3.5 h-3.5 shrink-0" />
          <span>Đăng xuất hệ thống</span>
        </button>
      </div>
    </aside>
  );
}
