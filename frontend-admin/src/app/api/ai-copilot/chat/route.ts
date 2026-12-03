import { NextRequest, NextResponse } from "next/server";

const GEMINI_API_KEY = process.env.GEMINI_API_KEY;
const BACKEND_BASE_URL =
  process.env.BACKEND_API_URL ||
  process.env.NEXT_PUBLIC_API_BASE_URL ||
  "http://localhost:8080/api/v1";

interface LiveSnapshot {
  fetchedAtVn: string;
  todayIso: string;
  hasLiveData: boolean;
  finance: {
    todayGmvVnd: number;
    todayCommissionVnd: number;
    todayDriverEarningsVnd: number;
    totalGmvVnd: number;
    totalCommissionVnd: number;
    totalDriverEarningsVnd: number;
    totalWalletBalanceVnd: number;
    activeDriversCount: number;
    paymentMethods: { method: string; count: number; amountVnd: number }[];
    reconciliationStatus: string;
    reconciliationAnomalies: number;
    pendingWithdrawalsCount: number;
    pendingWithdrawalsVnd: number;
  };
  trips: {
    total: number;
    todayTotal: number;
    todayCompleted: number;
    todayCancelled: number;
    completedTotal: number;
    activeNow: number;
    cancelledTotal: number;
    todayCo2SavedGrams: number;
    totalCo2SavedGrams: number;
    todayTripGmvVnd: number;
  };
  vehicles: {
    total: number;
    verified: number;
    motorbikes: number;
    cars: number;
    samples: {
      model: string;
      plate: string;
      type: string;
      batteryKwh: number;
      rangeKm: number;
      verified: boolean;
      driverName: string;
    }[];
  };
  drivers: {
    total: number;
    kycApproved: number;
    kycPending: number;
    onlineShift: number;
  };
  emissions: {
    vehicleCategory: string;
    baselineGasoline: number;
    secKwhKm: number;
    gridFactor: number;
    evFactor: number;
    netSavingPerKm: number;
    effectiveFrom: string;
  }[];
  fraud: {
    totalAlerts: number;
    pendingAlerts: number;
    resolvedAlerts: number;
    highRiskRatio: number;
    recentAlerts: {
      type: string;
      riskScore: number;
      driverName: string;
      vehiclePlate: string;
      status: string;
      accountStatus: string;
      walletFrozen: boolean;
      reason: string;
    }[];
  };
}

function getVnNowInfo() {
  const now = new Date();
  const vnDate = new Intl.DateTimeFormat("en-CA", {
    timeZone: "Asia/Ho_Chi_Minh",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).format(now);
  const vnDateTime = new Intl.DateTimeFormat("vi-VN", {
    timeZone: "Asia/Ho_Chi_Minh",
    dateStyle: "short",
    timeStyle: "medium",
  }).format(now);
  return { todayIso: vnDate, fetchedAtVn: vnDateTime };
}

function toVnIsoDate(dateStr?: string | null): string | null {
  if (!dateStr) return null;
  const parsed = new Date(dateStr);
  if (Number.isNaN(parsed.getTime())) return null;
  return new Intl.DateTimeFormat("en-CA", {
    timeZone: "Asia/Ho_Chi_Minh",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).format(parsed);
}

function formatVnd(amount: number): string {
  return `${Math.round(amount).toLocaleString("vi-VN")} VNĐ`;
}

async function fetchBackendJson(path: string, authHeader: string | null): Promise<any | null> {
  try {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), 3500);
    const headers: Record<string, string> = { "Content-Type": "application/json" };
    if (authHeader) headers["Authorization"] = authHeader;

    const res = await fetch(`${BACKEND_BASE_URL}${path}`, {
      method: "GET",
      headers,
      signal: controller.signal,
      cache: "no-store",
    });
    clearTimeout(timer);
    if (!res.ok) return null;
    const json = await res.json();
    return json?.success ? json.data : null;
  } catch {
    return null;
  }
}

async function fetchLiveSnapshot(authHeader: string | null): Promise<LiveSnapshot> {
  const { todayIso, fetchedAtVn } = getVnNowInfo();

  const [
    financeOverview,
    reconciliation,
    tripsRaw,
    vehiclesRaw,
    driversRaw,
    emissionsRaw,
    fraudAlertsRaw,
    fraudStatsRaw,
    withdrawalsRaw,
  ] = await Promise.all([
    fetchBackendJson("/admin/finance/overview", authHeader),
    fetchBackendJson("/admin/finance/reconciliation", authHeader),
    fetchBackendJson("/admin/trips", authHeader),
    fetchBackendJson("/admin/vehicles", authHeader),
    fetchBackendJson("/admin/drivers", authHeader),
    fetchBackendJson("/admin/emissions", authHeader),
    fetchBackendJson("/admin/fraud/alerts", authHeader),
    fetchBackendJson("/admin/fraud/stats", authHeader),
    fetchBackendJson("/admin/withdrawals?status=PENDING&page=0&size=50", authHeader),
  ]);

  const hasLiveData = Boolean(
    financeOverview || tripsRaw || vehiclesRaw || driversRaw || emissionsRaw || fraudAlertsRaw
  );

  // 1. Trips
  const trips: any[] = Array.isArray(tripsRaw) ? tripsRaw : [];
  const activeStatuses = new Set(["REQUESTED", "SEARCHING", "MATCHED", "DRIVER_ARRIVING", "ARRIVED", "IN_TRIP"]);
  let todayTotal = 0;
  let todayCompleted = 0;
  let todayCancelled = 0;
  let completedTotal = 0;
  let activeNow = 0;
  let cancelledTotal = 0;
  let todayCo2SavedGrams = 0;
  let totalCo2SavedGrams = 0;
  let todayTripGmvVnd = 0;

  for (const t of trips) {
    const status = String(t.status || "").toUpperCase();
    const tripDate = toVnIsoDate(t.completedAt || t.requestedAt);
    const isToday = tripDate === todayIso;
    const fare = Number(t.finalAmountVnd ?? t.fareAmountVnd ?? 0);
    const co2 = Number(t.co2SavedGrams ?? 0);

    if (isToday) todayTotal++;
    if (status === "COMPLETED") {
      completedTotal++;
      totalCo2SavedGrams += co2;
      if (isToday) {
        todayCompleted++;
        todayCo2SavedGrams += co2;
        todayTripGmvVnd += fare;
      }
    } else if (status === "CANCELLED" || status === "NO_DRIVER_AVAILABLE") {
      cancelledTotal++;
      if (isToday) todayCancelled++;
    } else if (activeStatuses.has(status)) {
      activeNow++;
    }
  }

  // 2. Finance
  const totalGmvVnd = Number(financeOverview?.totalGmvVnd ?? 0);
  const totalCommissionVnd = Number(financeOverview?.totalCommissionVnd ?? 0);
  const totalDriverEarningsVnd = Math.max(0, totalGmvVnd - totalCommissionVnd);
  const totalWalletBalanceVnd = Number(financeOverview?.totalWalletBalanceVnd ?? 0);
  const activeDriversCount = Number(financeOverview?.activeDriversCount ?? 0);

  const revenueByDay: any[] = Array.isArray(financeOverview?.revenueByDay)
    ? financeOverview.revenueByDay
    : [];
  const todayBucket = revenueByDay.find(
    (pt) => String(pt.date || "").slice(0, 10) === todayIso
  );

  const todayGmvFromFinance = Number(todayBucket?.gmv ?? 0);
  const todayGmvVnd = Math.max(todayGmvFromFinance, todayTripGmvVnd);
  const todayCommissionVnd =
    todayBucket && todayGmvFromFinance >= todayTripGmvVnd
      ? Number(todayBucket.commission ?? Math.round(todayGmvVnd * 0.2))
      : Math.round(todayGmvVnd * 0.2);
  const todayDriverEarningsVnd = Math.max(0, todayGmvVnd - todayCommissionVnd);

  const methodCounts = financeOverview?.paymentsByMethod || {};
  const methodAmounts = financeOverview?.methodAmountsVnd || {};
  const paymentMethods = Object.entries(methodCounts).map(([method, count]) => ({
    method,
    count: Number(count || 0),
    amountVnd: Number(methodAmounts[method] ?? 0),
  }));

  const reconAnomalies =
    Number(reconciliation?.unbalancedTransactionsCount ?? 0) +
    Number(reconciliation?.accountDiscrepanciesCount ?? 0) +
    Number(reconciliation?.latePendingPaymentsCount ?? 0);
  const reconciliationStatus = reconciliation
    ? reconciliation.isBalanced
      ? "BALANCED (Cân bằng tuyệt đối)"
      : `DISCREPANCY (${reconAnomalies} bất thường)`
    : "Chưa có dữ liệu đối soát";

  const withdrawalList: any[] = Array.isArray(withdrawalsRaw?.content)
    ? withdrawalsRaw.content
    : [];
  const pendingWithdrawalsCount = Number(withdrawalsRaw?.totalElements ?? withdrawalList.length);
  const pendingWithdrawalsVnd = withdrawalList.reduce(
    (sum, w) => sum + Number(w.amountVnd ?? w.amount ?? 0),
    0
  );

  // 3. Vehicles
  const vehicles: any[] = Array.isArray(vehiclesRaw) ? vehiclesRaw : [];
  const verifiedVehicles = vehicles.filter((v) => v.isVerified).length;
  const motorbikes = vehicles.filter((v) => v.vehicleType === "ELECTRIC_MOTORBIKE").length;
  const cars = vehicles.length - motorbikes;

  // 4. Drivers
  const drivers: any[] = Array.isArray(driversRaw) ? driversRaw : [];
  const kycApproved = drivers.filter((d) => d.kycStatus === "APPROVED").length;
  const kycPending = drivers.filter((d) => d.kycStatus === "PENDING").length;
  const onlineShift = drivers.filter((d) => Boolean(d.isActiveShift)).length;

  // 5. Emissions (active factors)
  const emissionsList: any[] = Array.isArray(emissionsRaw) ? emissionsRaw : [];
  const activeEmissions = emissionsList
    .filter((f) => f.isActive !== false)
    .map((f) => {
      const base = Number(f.baselineGasolineFactorGco2Km ?? 0);
      const sec = Number(f.evEnergyConsumptionKwhKm ?? 0);
      const grid = Number(f.gridEmissionFactorGco2Kwh ?? 0);
      const evFactor = Number(f.calculatedEvFactorGco2Km ?? (sec * grid).toFixed(2));
      return {
        vehicleCategory: String(f.vehicleCategory || ""),
        baselineGasoline: base,
        secKwhKm: sec,
        gridFactor: grid,
        evFactor,
        netSavingPerKm: Number((base - evFactor).toFixed(2)),
        effectiveFrom: String(f.effectiveFrom || ""),
      };
    });

  // 6. Fraud
  const fraudAlerts: any[] = Array.isArray(fraudAlertsRaw) ? fraudAlertsRaw : [];
  const recentAlerts = fraudAlerts.slice(0, 5).map((a) => {
    let reason = String(a.details || "");
    try {
      const parsed = JSON.parse(a.details);
      if (parsed?.reason) reason = parsed.reason;
    } catch {}
    return {
      type: String(a.alertType || ""),
      riskScore: Number(a.riskScore ?? 0),
      driverName: String(a.driverName || "Tài xế"),
      vehiclePlate: String(a.vehiclePlate || "-"),
      status: String(a.resolutionStatus || "PENDING"),
      accountStatus: String(a.driverAccountStatus || "ACTIVE"),
      walletFrozen: Boolean(a.carbonWalletFrozen),
      reason,
    };
  });

  return {
    fetchedAtVn,
    todayIso,
    hasLiveData,
    finance: {
      todayGmvVnd,
      todayCommissionVnd,
      todayDriverEarningsVnd,
      totalGmvVnd,
      totalCommissionVnd,
      totalDriverEarningsVnd,
      totalWalletBalanceVnd,
      activeDriversCount,
      paymentMethods,
      reconciliationStatus,
      reconciliationAnomalies: reconAnomalies,
      pendingWithdrawalsCount,
      pendingWithdrawalsVnd,
    },
    trips: {
      total: trips.length,
      todayTotal,
      todayCompleted,
      todayCancelled,
      completedTotal,
      activeNow,
      cancelledTotal,
      todayCo2SavedGrams,
      totalCo2SavedGrams,
      todayTripGmvVnd,
    },
    vehicles: {
      total: vehicles.length,
      verified: verifiedVehicles,
      motorbikes,
      cars,
      samples: vehicles.slice(0, 8).map((v) => ({
        model: `${v.make || ""} ${v.model || ""}`.trim(),
        plate: String(v.licensePlate || "-"),
        type: String(v.vehicleType || ""),
        batteryKwh: Number(v.batteryCapacityKwh ?? 0),
        rangeKm: Number(v.rangePerChargeKm ?? 0),
        verified: Boolean(v.isVerified),
        driverName: String(v.driverName || "Chưa gán"),
      })),
    },
    drivers: {
      total: drivers.length,
      kycApproved,
      kycPending,
      onlineShift,
    },
    emissions: activeEmissions,
    fraud: {
      totalAlerts: Number(fraudStatsRaw?.totalAlerts ?? fraudAlerts.length),
      pendingAlerts: Number(
        fraudStatsRaw?.pendingAlerts ??
          fraudAlerts.filter((a) => a.resolutionStatus === "PENDING").length
      ),
      resolvedAlerts: Number(
        fraudStatsRaw?.resolvedAlerts ??
          fraudAlerts.filter((a) => a.resolutionStatus === "RESOLVED").length
      ),
      highRiskRatio: Number(fraudStatsRaw?.highRiskRatio ?? 0),
      recentAlerts,
    },
  };
}

function buildSystemInstruction(snapshot: LiveSnapshot): string {
  return `Bạn là **Green Mobility AI Copilot** — Trợ lý phân tích dữ liệu & điều hành cấp cao của nền tảng gọi xe thuần điện 100% tích hợp đo lường và khuyến khích giảm phát thải Carbon (Green Mobility Việt Nam).

NGUYÊN TẮC BẮT BUỘC:
1. **Dựa 100% vào DỮ LIỆU THỜI GIAN THỰC (LIVE SNAPSHOT)** bên dưới. Tuyệt đối KHÔNG tự bịa số liệu hay dùng số liệu cũ không có trong snapshot.
2. Trả lời **trực tiếp, đúng trọng tâm câu hỏi** của người dùng (nếu hỏi tài chính hôm nay thì tập trung sâu vào bảng tài chính hôm nay + đối chiếu lũy kế; nếu hỏi gian lận thì phân tích từng cảnh báo thực tế; nếu hỏi IPCC thì lấy đúng thông số trong bảng hệ số).
3. Nếu một chỉ số hôm nay bằng 0 (ví dụ chưa phát sinh giao dịch/chuyến đi hôm nay), hãy nêu rõ là **0** cho hôm nay VÀ cung cấp thêm số liệu **lũy kế toàn hệ thống** để quản trị viên nắm đầy đủ bức tranh.
4. Trình bày chuyên nghiệp bằng tiếng Việt, sử dụng **bảng Markdown**, số tiền định dạng \`VNĐ\`, khối lượng CO₂ định dạng \`g / kg CO₂\`, kết thúc bằng **2–3 khuyến nghị điều hành cụ thể, hành động được ngay**.
5. Công thức IPCC chuẩn đang vận hành trên hệ thống: \`ΔE_CO2 = d_actual × [ EF_baseline - (SEC × EF_grid) ]\`, với hệ số phát thải lưới điện VN hiện hành theo Công văn 11232/BNNMT-BĐKH (xem trong snapshot).

=== DỮ LIỆU VẬN HÀNH THỜI GIAN THỰC (LIVE SNAPSHOT) ===
Thời điểm truy xuất (GMT+7): ${snapshot.fetchedAtVn} (Ngày hôm nay: ${snapshot.todayIso})
Trạng thái kết nối Backend: ${snapshot.hasLiveData ? "ĐÃ ĐỒNG BỘ DỮ LIỆU THẬT TỪ CƠ SỞ DỮ LIỆU" : "KHÔNG THỂ TRUY XUẤT BACKEND (chỉ trả lời theo kiến thức nghiệp vụ)"}

${JSON.stringify(
  {
    finance: snapshot.finance,
    trips: snapshot.trips,
    drivers: snapshot.drivers,
    vehicles: snapshot.vehicles,
    emissions: snapshot.emissions,
    fraud: snapshot.fraud,
  },
  null,
  2
)}
=== HẾT SNAPSHOT ===`;
}

function buildSmartLocalReport(userPrompt: string, s: LiveSnapshot): string {
  const q = userPrompt.toLowerCase();

  const isFinance =
    /tài chính|doanh thu|gmv|hoa hồng|tiền|thanh toán|rút tiền|ví|đối soát|finance|revenue|thu nhập/.test(q);
  const isFraud =
    /gian lận|fraud|gps|mock|giả lập|rủi ro|tốc độ|lệch pin|khóa tài khoản/.test(q);
  const isFleet =
    /đội xe|xe điện|vinfast|dat bike|pin|phương tiện|tài xế|kyc|điều phối|geohash/.test(q);
  const isCarbon =
    /carbon|co2|ipcc|phát thải|cây xanh|tín chỉ|pcc|môi trường|công thức/.test(q);

  const headerNote = `> ⚡ **Dữ liệu thời gian thực** trích xuất lúc \`${s.fetchedAtVn}\` *(chế độ Phân tích Dữ liệu Trực tiếp — đảm bảo vận hành liên tục khi Google Gemini quá tải)*\n\n`;

  if (isFinance) {
    const methodRows =
      s.finance.paymentMethods.length > 0
        ? s.finance.paymentMethods
            .map(
              (m) =>
                `| \`${m.method}\` | ${m.count} giao dịch | ${formatVnd(m.amountVnd)} |`
            )
            .join("\n")
        : "| *(Chưa có dữ liệu phân bổ)* | 0 | 0 VNĐ |";

    return (
      headerNote +
      `## 📊 Báo cáo Thống kê Tài chính — Ngày ${s.todayIso}\n\n` +
      `### 1. Tổng hợp Doanh thu & Phân chia (80% Tài xế / 20% Nền tảng)\n` +
      `| Chỉ tiêu Tài chính | Hôm nay (${s.todayIso}) | Lũy kế Toàn hệ thống |\n` +
      `| :--- | ---: | ---: |\n` +
      `| **Tổng giá trị giao dịch (GMV)** | **${formatVnd(s.finance.todayGmvVnd)}** | **${formatVnd(s.finance.totalGmvVnd)}** |\n` +
      `| **Doanh thu nền tảng (Hoa hồng 20%)** | ${formatVnd(s.finance.todayCommissionVnd)} | ${formatVnd(s.finance.totalCommissionVnd)} |\n` +
      `| **Thu nhập ròng tài xế (80%)** | ${formatVnd(s.finance.todayDriverEarningsVnd)} | ${formatVnd(s.finance.totalDriverEarningsVnd)} |\n` +
      `| **Chuyến đi hoàn thành** | ${s.trips.todayCompleted} chuyến *(Tổng hôm nay: ${s.trips.todayTotal})* | ${s.trips.completedTotal} / ${s.trips.total} chuyến |\n` +
      `| **Tổng số dư Ví khách hàng** | — | ${formatVnd(s.finance.totalWalletBalanceVnd)} |\n` +
      `| **Yêu cầu rút tiền chờ duyệt** | ${s.finance.pendingWithdrawalsCount} yêu cầu (${formatVnd(s.finance.pendingWithdrawalsVnd)}) | — |\n\n` +
      `### 2. Phân bổ theo Phương thức Thanh toán\n` +
      `| Phương thức | Số lượng | Tổng giá trị |\n` +
      `| :--- | ---: | ---: |\n` +
      `${methodRows}\n\n` +
      `### 3. Đối soát Sổ cái Kép & Khuyến nghị\n` +
      `- **Trạng thái đối soát:** ${s.finance.reconciliationStatus}.\n` +
      `- **Tác động xanh đi kèm:** Các chuyến hoàn thành hôm nay cắt giảm **${s.trips.todayCo2SavedGrams.toFixed(1)} g CO₂** (lũy kế **${(s.trips.totalCo2SavedGrams / 1000).toFixed(2)} kg CO₂**).\n` +
      (s.finance.pendingWithdrawalsCount > 0
        ? `- **Hành động đề xuất:** Rà soát và phê duyệt **${s.finance.pendingWithdrawalsCount} yêu cầu rút tiền** tại mục *Duyệt Rút tiền* (\`/withdrawals\`).`
        : `- **Hành động đề xuất:** Hệ thống tài chính vận hành ổn định, chưa có yêu cầu rút tiền tồn đọng.`)
    );
  }

  if (isFraud) {
    const alertRows =
      s.fraud.recentAlerts.length > 0
        ? s.fraud.recentAlerts
            .map(
              (a) =>
                `| \`${a.type}\` | **${a.riskScore}%** | ${a.driverName} (\`${a.vehiclePlate}\`) | ${a.status} ${a.accountStatus === "SUSPENDED" ? "🔒" : ""} ${a.walletFrozen ? "❄️" : ""} |`
            )
            .join("\n")
        : "| *(Chưa có cảnh báo)* | — | — | — |";

    return (
      headerNote +
      `## 🛡️ Báo cáo Giám sát Gian lận & An toàn GPS\n\n` +
      `| Chỉ số | Giá trị thực tế |\n` +
      `| :--- | ---: |\n` +
      `| Tổng số cảnh báo ghi nhận | **${s.fraud.totalAlerts}** |\n` +
      `| Đang chờ xử lý (\`PENDING\`) | **${s.fraud.pendingAlerts}** |\n` +
      `| Đã giải quyết (\`RESOLVED\`) | ${s.fraud.resolvedAlerts} |\n` +
      `| Tỷ lệ rủi ro tồn đọng | **${s.fraud.highRiskRatio}%** |\n\n` +
      `### Danh sách Cảnh báo Gần nhất\n` +
      `| Loại cảnh báo | Risk Score | Tài xế & Biển số | Trạng thái |\n` +
      `| :--- | :---: | :--- | :--- |\n` +
      `${alertRows}\n\n` +
      `### Khuyến nghị Xử lý\n` +
      `- Ưu tiên rà soát các cảnh báo \`PENDING\` có **Risk Score ≥ 90%** trong mục *Giám sát Gian lận* (\`/fraud-monitor\`).\n` +
      `- Với trường hợp giả lập GPS lặp lại, sử dụng chức năng **Đóng băng Ví Carbon** hoặc **Khóa tài khoản** để bảo toàn tính minh bạch tín chỉ PCC.`
    );
  }

  if (isCarbon) {
    const factorRows =
      s.emissions.length > 0
        ? s.emissions
            .map(
              (e) =>
                `| \`${e.vehicleCategory}\` | ${e.baselineGasoline} | ${e.secKwhKm} | ${e.gridFactor} | ${e.evFactor} | **${e.netSavingPerKm} g/km** |`
            )
            .join("\n")
        : "| *(Chưa tải được bảng hệ số)* | — | — | — | — | — |";

    const totalKg = s.trips.totalCo2SavedGrams / 1000;
    const treeDays = s.trips.totalCo2SavedGrams / 60;
    const ledHours = s.trips.totalCo2SavedGrams / 6.187;

    return (
      headerNote +
      `## 🌿 Báo cáo Đo lường Giảm Phát thải Carbon (Chuẩn IPCC)\n\n` +
      `**Công thức chuẩn hệ thống:** \`ΔE_CO2 = d_actual × [ EF_baseline − (SEC × EF_grid) ]\`\n\n` +
      `| Phân khúc Xe điện | Xe xăng (g/km) | SEC (kWh/km) | Lưới điện VN (g/kWh) | Phát thải EV (g/km) | **Cắt giảm ròng** |\n` +
      `| :--- | ---: | ---: | ---: | ---: | ---: |\n` +
      `${factorRows}\n\n` +
      `### Kết quả Cắt giảm Thực tế trên Nền tảng\n` +
      `- **Hôm nay (${s.todayIso}):** Cắt giảm **${s.trips.todayCo2SavedGrams.toFixed(1)} g CO₂** từ ${s.trips.todayCompleted} chuyến hoàn thành.\n` +
      `- **Lũy kế toàn hệ thống:** **${totalKg.toFixed(3)} kg CO₂** *(tương đương **${treeDays.toFixed(1)} ngày** hấp thụ của 1 cây xanh hoặc **${ledHours.toFixed(1)} giờ** thắp sáng bóng LED 10W)*.`
    );
  }

  if (isFleet) {
    const vehRows =
      s.vehicles.samples.length > 0
        ? s.vehicles.samples
            .map(
              (v) =>
                `| ${v.model} | \`${v.plate}\` | ${v.batteryKwh} kWh / ${v.rangeKm} km | ${v.driverName} | ${v.verified ? "✅ Đã duyệt" : "⏳ Chờ duyệt"} |`
            )
            .join("\n")
        : "| *(Chưa có dữ liệu xe)* | — | — | — | — |";

    return (
      headerNote +
      `## 🛵 Báo cáo Đội Xe Điện & Điều phối Tài xế\n\n` +
      `- **Tổng đội xe thuần điện:** **${s.vehicles.total} xe** (${s.vehicles.motorbikes} xe máy điện, ${s.vehicles.cars} ô tô điện) — **${s.vehicles.verified}/${s.vehicles.total}** xe đã kiểm định an toàn.\n` +
      `- **Tài xế:** **${s.drivers.total} hồ sơ** (${s.drivers.kycApproved} đã duyệt KYC, ${s.drivers.kycPending} chờ duyệt, **${s.drivers.onlineShift} tài xế đang bật ca trực tuyến**).\n` +
      `- **Chuyến đi đang thực hiện:** **${s.trips.activeNow} chuyến** đang theo dõi real-time.\n\n` +
      `| Mẫu xe | Biển số | Pin & Cự ly | Tài xế | Kiểm định |\n` +
      `| :--- | :---: | :---: | :--- | :---: |\n` +
      `${vehRows}`
    );
  }

  // Comprehensive overview fallback
  return (
    headerNote +
    `## 📈 Tổng quan Vận hành Green Mobility — Ngày ${s.todayIso}\n\n` +
    `| Mảng vận hành | Hôm nay (${s.todayIso}) | Lũy kế Toàn hệ thống |\n` +
    `| :--- | :--- | :--- |\n` +
    `| **Tài chính (GMV / Phí 20%)** | **${formatVnd(s.finance.todayGmvVnd)}** / ${formatVnd(s.finance.todayCommissionVnd)} | **${formatVnd(s.finance.totalGmvVnd)}** / ${formatVnd(s.finance.totalCommissionVnd)} |\n` +
    `| **Chuyến đi** | ${s.trips.todayCompleted} hoàn thành / ${s.trips.todayTotal} tổng | ${s.trips.completedTotal} hoàn thành • ${s.trips.activeNow} đang chạy |\n` +
    `| **CO₂ cắt giảm** | **${s.trips.todayCo2SavedGrams.toFixed(1)} g CO₂** | **${(s.trips.totalCo2SavedGrams / 1000).toFixed(3)} kg CO₂** |\n` +
    `| **Đội xe & Tài xế** | ${s.drivers.onlineShift} tài xế đang trực tuyến | ${s.vehicles.verified}/${s.vehicles.total} xe kiểm định • ${s.drivers.kycPending} KYC chờ duyệt |\n` +
    `| **An toàn & Gian lận** | **${s.fraud.pendingAlerts}** cảnh báo chờ xử lý | ${s.fraud.totalAlerts} tổng cảnh báo (${s.fraud.highRiskRatio}% rủi ro) |\n\n` +
    `- **Đối soát sổ cái:** ${s.finance.reconciliationStatus}.`
  );
}

async function callGeminiModel(
  model: string,
  systemInstruction: string,
  contents: { role: string; parts: { text: string }[] }[]
): Promise<{ ok: boolean; reply?: string; status?: number; errorMessage?: string }> {
  const url = `https://generativelanguage.googleapis.com/v1beta/models/${model}:generateContent?key=${GEMINI_API_KEY}`;
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 12000);

  try {
    const res = await fetch(url, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      signal: controller.signal,
      body: JSON.stringify({
        systemInstruction: { parts: [{ text: systemInstruction }] },
        contents,
        generationConfig: {
          temperature: 0.25,
          maxOutputTokens: 2048,
        },
      }),
    });
    clearTimeout(timer);

    const data = await res.json();
    if (res.ok && data.candidates?.length > 0) {
      const replyText = data.candidates[0]?.content?.parts
        ?.map((p: any) => p.text || "")
        .join("")
        .trim();
      if (replyText) {
        return { ok: true, reply: replyText, status: res.status };
      }
    }
    return {
      ok: false,
      status: res.status,
      errorMessage: data?.error?.message || `HTTP ${res.status}`,
    };
  } catch (err: any) {
    clearTimeout(timer);
    return { ok: false, status: 500, errorMessage: err?.message || "Network error" };
  }
}

export async function POST(req: NextRequest) {
  try {
    const { messages } = await req.json();

    if (!messages || !Array.isArray(messages) || messages.length === 0) {
      return NextResponse.json(
        { error: "Danh sách tin nhắn không hợp lệ" },
        { status: 400 }
      );
    }

    const authHeader = req.headers.get("authorization");
    const snapshot = await fetchLiveSnapshot(authHeader);

    // Strip leading synthetic welcome assistant turns — Gemini API requires contents to start with 'user'
    const normalized = messages
      .filter((m: any) => m && typeof m.content === "string" && m.content.trim().length > 0)
      .map((m: { role: string; content: string }) => ({
        role: m.role === "user" ? "user" : "model",
        parts: [{ text: m.content.trim() }],
      }));
    while (normalized.length > 0 && normalized[0].role !== "user") {
      normalized.shift();
    }

    const lastUserPrompt =
      [...normalized].reverse().find((m) => m.role === "user")?.parts?.[0]?.text || "";

    if (GEMINI_API_KEY && normalized.length > 0) {
      const systemInstruction = buildSystemInstruction(snapshot);
      // Real, stable Gemini models in priority order
      const modelsToTry = [
        "gemini-2.5-flash",
        "gemini-2.5-flash-lite",
        "gemini-2.0-flash",
        "gemini-2.0-flash-lite",
        "gemini-flash-latest",
      ];

      for (const model of modelsToTry) {
        let result = await callGeminiModel(model, systemInstruction, normalized);
        // Retry once on transient 503/429 spike
        if (!result.ok && (result.status === 503 || result.status === 429)) {
          await new Promise((r) => setTimeout(r, 600));
          result = await callGeminiModel(model, systemInstruction, normalized);
        }
        if (result.ok && result.reply) {
          return NextResponse.json({
            reply: result.reply,
            model,
            groundedLiveData: snapshot.hasLiveData,
            fetchedAt: snapshot.fetchedAtVn,
          });
        }
        console.warn(`[AI Copilot] Model ${model} failed (${result.status}): ${result.errorMessage}`);
      }
    }

    // Smart Intent-Aware Local Live Analytics fallback (uses 100% real DB snapshot, never fake static text!)
    const localReply = buildSmartLocalReport(lastUserPrompt, snapshot);
    return NextResponse.json({
      reply: localReply,
      model: "local-live-analytics",
      groundedLiveData: snapshot.hasLiveData,
      fetchedAt: snapshot.fetchedAtVn,
    });
  } catch (error: any) {
    console.error("AI Copilot Route Error:", error);
    return NextResponse.json(
      { error: "Lỗi nội bộ xử lý AI Copilot: " + error.message },
      { status: 500 }
    );
  }
}
