# Báo cáo Tiến độ Dự án Green Mobility — Sprint 7

> **Dự án**: Nền tảng gọi xe điện tích hợp hệ thống đo lường, báo cáo và khuyến khích giảm phát thải carbon (Green Mobility)  
> **Giai đoạn**: **Sprint 7 — Dashboard Báo cáo ESG, Gamification (Bảng xếp hạng, Huy hiệu, Chuỗi Xanh) & Tối ưu Định vị / Chống Gian lận**  
> **Trạng thái tổng thể**: **HOÀN THÀNH 100% CÁC HẠNG MỤC SPRINT 7**  
> **Thời gian thực hiện theo Đề cương KLTN**: 07/12/2026 – 13/12/2026  
> **Sinh viên thực hiện**:  
> - **Phạm Hà Anh Thư** — MSSV: 23521544  
> - **Nguyễn Minh Thiện** — MSSV: 23521484  
> **Cán bộ hướng dẫn**: TS. Đỗ Thị Thanh Tuyền  
> **Đơn vị**: Trường Đại học Công nghệ Thông tin, Đại học Quốc gia TP. Hồ Chí Minh (UIT - ĐHQG TP.HCM)  
> **Tài liệu đặc tả tham chiếu**: [SPRINT_7_SPEC.md](./SPRINT_7_SPEC.md)

---

## I. Tổng quan Tiến độ Sprint 7

Kế thừa nền tảng sổ cái đa tiền tệ (`VND`, `PCC`, `ECO_POINT`) cùng luồng sự kiện Outbox `incentive.event.credited` & `incentive.event.redeemed` bàn giao từ **Sprint 6**, **Sprint 7** hiện thực hóa trọn vẹn trụ cột **Báo cáo Tác động Xanh (Green Reporting / ESG Scope 3)** và **Gamification** trên cả 3 phân hệ (**Backend Spring Boot**, **Web Admin Next.js 14** và **2 ứng dụng Mobile Flutter Dark Mode**), đồng thời nâng cao độ chính xác định vị GPS thực tế (`Kalman Filter` + `Polyline Map-Matching`) và tăng cường năng lực phát hiện gian lận (`FraudDetectionService`).

Sprint 7 giải quyết đồng thời 5 bài toán kỹ thuật & nghiệp vụ cốt lõi:
1. **Gamification Engine Hướng Sự kiện (`module-gamification`)**: Tiêu thụ sự kiện từ RabbitMQ queue `q.incentive.events` để tự động cập nhật **Bảng xếp hạng Sống xanh** trên **Redis Sorted Sets (`ZINCRBY` / `ZREVRANGE` / `ZREVRANK`)**, duy trì **Chuỗi ngày Xanh (`user_green_streaks`)**, đánh giá mở khóa **11 Huy hiệu Thành tựu (`eco_badges` / `user_badges`)** theo vai trò (`ALL`, `CUSTOMER`, `DRIVER`) và đẩy thông báo tức thời qua STOMP `/user/queue/gamification`.
2. **Báo cáo ESG Cá nhân Đa Chu kỳ (`module-analytics` — `PersonalReportService`)**: Tổng hợp hiệu suất giảm phát thải theo **7 ngày (`WEEKLY`)**, **Tháng (`MONTHLY`)** và **Năm (`YEARLY`)** cho cả Khách hàng và Tài xế, tính tỷ lệ tăng trưởng so với kỳ liền trước, quy đổi trực quan (Ngày cây xanh, Giờ đèn LED 10W chuẩn CV 11232/BNNMT-BĐKH `618.70 gCO₂/kWh`, Số lần sạc điện thoại), biểu đồ xu hướng và cơ cấu 3 dòng xe điện.
3. **Executive Green Dashboard & Kiểm kê ESG Scope 3 Toàn Hệ thống (`AdminAnalyticsService`)**: Loại bỏ 100% dữ liệu tĩnh/mock ở trang chủ Web Admin `/`, thay bằng 5 KPI thời gian thực (tổng $\text{CO}_2$, quy đổi môi trường, tỷ lệ & thời gian ghép cuốc, đội xe online Redis GEO, GMV & PCC), biểu đồ vùng đối chiếu phát thải **Baseline Xe xăng vs EV**, biểu đồ tròn cơ cấu phương tiện, kiểm kê theo quận/khu vực TP.HCM và **xuất báo cáo ESG Scope 3 dạng CSV UTF-8 BOM**.
4. **Trải nghiệm Mobile Dark Mode Đồng bộ (`customer_app` & `driver_app`)**: Bổ sung tab **Xếp hạng (`GreenLeaderboardScreen`)** với Podium Top 3 Vàng/Bạc/Đồng, thanh khoảng cách lên hạng, Green Tier, Green Streak & lưới Huy hiệu; màn hình **Báo cáo ESG Cá nhân (`PersonalReportScreen`)** và trung tâm **Báo cáo ESG & Top Tài xế Xanh (`DriverGreenHubScreen`)**.
5. **Tối ưu Định vị GPS & Phát hiện Gian lận Thời gian thực**: Bổ sung bộ lọc **GPS Kalman Filter** (`GpsKalmanFilterService`), thuật toán khớp đường **Polyline Map-Matching** (`MapMatchingService`), chuẩn hóa tính quãng đường thực tế (`ActualDistanceCalculator`), nâng cấp **FraudDetectionService** (phát hiện GPS spoofing, vận tốc bất thường, lệch tiêu hao pin) và sửa dứt điểm lỗi đồng thời `INSERT ... ON CONFLICT DO NOTHING` + `SELECT ... FOR UPDATE` trong consumer Gamification khi xử lý song song nhiều luồng RabbitMQ.

```mermaid
sequenceDiagram
    autonumber
    participant Outbox as OutboxPublisher (Sprint 6)
    participant RMQ as RabbitMQ (q.incentive.events)
    participant Consumer as GamificationEventConsumer
    participant Redis as Redis Sorted Sets (leaderboard:carbon:*)
    participant GamSvc as GamificationService (Streaks & Badges)
    participant DB as PostgreSQL (eco_badges / user_badges / streaks / trips)
    participant Analytics as Analytics Services (Personal & Admin ESG)
    participant Clients as Customer / Driver App & Web Admin

    Note over Outbox,RMQ: 1. Chuyến xe hoàn tất & giải ngân PCC/PTS hoặc đổi cây Eco-Store
    Outbox->>RMQ: Publish incentive.event.credited / incentive.event.redeemed
    RMQ->>Consumer: Consume event bất đồng bộ

    par Cập nhật Bảng xếp hạng Realtime
        Consumer->>Redis: ZINCRBY weekly / monthly / alltime (role + ALL) + EXPIRE TTL
    and Cập nhật Chuỗi ngày Xanh & Mở khóa Huy hiệu (Concurrency-Safe)
        Consumer->>GamSvc: updateStreakForDate() -> INSERT ON CONFLICT + SELECT FOR UPDATE
        GamSvc->>DB: Lưu user_green_streaks (current / longest / total_active_days)
        GamSvc->>DB: evaluateAndUnlockBadges() -> INSERT ON CONFLICT DO NOTHING (user_badges)
        GamSvc-->>Clients: Push STOMP /user/queue/gamification (BADGE_UNLOCKED)
    end

    Note over Analytics,Clients: 2. Truy vấn Dashboard ESG, Xếp hạng & Xuất CSV Scope 3
    Clients->>Redis: GET /gamification/leaderboard (Auto-warmup từ PostgreSQL nếu cache rỗng)
    Clients->>Analytics: GET /reports/personal & GET /admin/analytics/*
    Analytics->>DB: SQL Aggregation theo GMT+7 (CV 11232/BNNMT-BĐKH 618.70 g/kWh)
    Analytics-->>Clients: Trả KPI, Area/Pie/Bar Charts, District Breakdown & CSV ESG Scope 3
```

---

## II. Bảng Chi tiết Các Tính Năng Đã Hoàn Thành

### 1. Phân hệ Backend (Spring Boot 3.3.3 + PostgreSQL/PostGIS + Redis + RabbitMQ + MongoDB)

| STT | Tính năng / Thành phần | Chi tiết Kỹ thuật đã triển khai | Trạng thái |
| :---: | :--- | :--- | :---: |
| **1.1** | **Flyway Migration `V7` (`V7__sprint7_gamification_reports.sql`)** | Khởi tạo 3 bảng mới `eco_badges`, `user_badges` (`UNIQUE(user_id, badge_id)`), `user_green_streaks`; bổ sung 4 chỉ mục tối ưu truy vấn aggregation trên `trips` và `trip_impact_receipts`; seed idempotent **11 huy hiệu chuẩn** thuộc 4 hạng (`BRONZE`, `SILVER`, `GOLD`, `PLATINUM`) và 5 nhóm tiêu chí (`TRIPS`, `CO2`, `DISTANCE`, `STREAK`, `REDEMPTION`). | **ĐÃ HOÀN THÀNH** |
| **1.2** | **Bảng xếp hạng Redis Sorted Sets (`LeaderboardService`)** | Duy trì 6 khóa ZSET theo chu kỳ (`WEEKLY`, `MONTHLY`, `ALL_TIME`) và phân nhóm vai trò (`CUSTOMER`, `DRIVER`, `ALL`) kèm TTL tự động (14 ngày cho tuần, 45 ngày cho tháng). Tự động warmup/fallback từ PostgreSQL khi Redis trống; tính chính xác `currentUserEntry`, `nextRankGapGrams` và phân hạng 5 cấp `GreenTier`. | **ĐÃ HOÀN THÀNH** |
| **1.3** | **Chuỗi ngày Xanh, Huy hiệu & RabbitMQ Consumer (`GamificationService`, `GamificationEventConsumer`)** | Tiêu thụ queue `q.incentive.events` (`incentive.event.credited`, `incentive.event.redeemed`); cập nhật streak an toàn đa luồng bằng `INSERT ... ON CONFLICT DO NOTHING` + `SELECT ... FOR UPDATE`; mở khóa huy hiệu idempotent tôn trọng `target_role` và gửi thông báo tức thời qua STOMP `/user/queue/gamification`; cung cấp 4 API `/gamification/profile`, `/leaderboard`, `/badges`, `/sync`. | **ĐÃ HOÀN THÀNH** |
| **1.4** | **Báo cáo ESG Cá nhân (`PersonalReportService`, `PersonalReportController`)** | Endpoint `GET /reports/personal?period=WEEKLY\|MONTHLY\|YEARLY` hỗ trợ cả `ROLE_CUSTOMER` và `ROLE_DRIVER`: tổng hợp chuyến xanh, quãng đường, $\text{CO}_2$ tiết kiệm, % tăng trưởng kỳ trước, quy đổi cây xanh / đèn LED 10W (`618.70 g/kWh`) / sạc điện thoại, chuỗi thời gian GMT+7 và cơ cấu 3 loại xe điện. | **ĐÃ HOÀN THÀNH** |
| **1.5** | **Phân tích Điều hành & Xuất Báo cáo ESG Scope 3 (`AdminAnalyticsService`, `AdminAnalyticsController`)** | 7 endpoints quản trị `/admin/analytics/*` (`overview`, `carbon-trend`, `fleet-distribution`, `districts`, `leaderboard`, `badges`, `esg-export`): truy vấn SQL thuần + Redis GEO cho KPI thực, đối chiếu phát thải Baseline vs EV, phân bố theo các quận/huyện TP.HCM và xuất báo cáo CSV có UTF-8 BOM tương thích Excel tiếng Việt. | **ĐÃ HOÀN THÀNH** |
| **1.6** | **Tối ưu Định vị GPS, Map-Matching & Chống Gian lận** | Triển khai bộ lọc `GpsKalmanFilterService`, `MapMatchingService`, `GeoProjectionUtil`, chuẩn hóa `ActualDistanceCalculator`; hoàn thiện `FraudDetectionService` (GPS spoofing, teleportation, high-speed anomaly, battery-drain mismatch) và `TripDemoSimulationService`. | **ĐÃ HOÀN THÀNH** |

---

### 2. Phân hệ Cổng Quản trị Web Admin (`frontend-admin` — Next.js 14 + TailwindCSS + Recharts)

| STT | Giao diện / Tính năng | Chi tiết Kỹ thuật đã triển khai | Trạng thái |
| :---: | :--- | :--- | :---: |
| **2.1** | **Trung tâm Điều hành & Báo cáo Carbon Live (`/`)** | Thay thế 100% số liệu giả định bằng dữ liệu live từ `/admin/analytics/*`: bộ lọc 4 kỳ (`7 ngày`, `Tháng này`, `Năm nay`, `Toàn thời gian`), nút xuất ESG CSV & làm mới, 5 thẻ KPI thực, biểu đồ vùng `AreaChart` (Baseline Xe xăng vs EV vs $\text{CO}_2$ cắt giảm), biểu đồ tròn `PieChart` cơ cấu đội xe chuẩn hệ số 2024 (`48.70 / 68.48 / 98.63 g/km`), thẻ Hệ số lưới điện `618.70 g/kWh`. | **ĐÃ HOÀN THÀNH** |
| **2.2** | **Biểu đồ Phân bố Khu vực TP.HCM & Top 5 Xếp hạng (`/`)** | Biểu đồ cột ngang `BarChart` thống kê $\text{CO}_2$ cắt giảm theo quận/khu vực TP.HCM (`TP. Thủ Đức`, `Quận 1`, `Quận 7`, `Tân Bình`, `Bình Thạnh`, `Phú Nhuận`, `Quận 3`...) và bảng Top 5 Sống xanh chuyển đổi nhanh `Khách hàng` / `Tài xế`. | **ĐÃ HOÀN THÀNH** |
| **2.3** | **Trang Báo cáo ESG Scope 3 & Gamification (`/reports`)** | Trang chuyên biệt tích hợp vào `Sidebar.tsx`: 4 thẻ tổng quan ESG, nút tải xuống **CSV ESG Scope 3**, bảng xếp hạng Top 20 lọc theo kỳ & vai trò (`Khách hàng` / `Tài xế` / `Tất cả`), bảng kiểm kê theo từng khu vực TP.HCM kèm thanh tỷ trọng và lưới thống kê số lượt đạt của 11 Huy hiệu Thành tựu. | **ĐÃ HOÀN THÀNH** |
| **2.4** | **Giám sát Gian lận & Live Tracking (`/fraud-monitor`, `/trips/live-tracking`)** | Đồng bộ dữ liệu phát hiện bất thường vận tốc GPS & lệch tiêu hao pin từ `FraudDetectionService`, cải thiện bản đồ theo dõi thời gian thực và AI Admin Copilot. | **ĐÃ HOÀN THÀNH** |

---

### 3. Phân hệ Ứng dụng Di động (`mobile/` — Flutter Dark Mode + `core_model`, `core_network`, `core_ui`)

| STT | Thành phần / Màn hình | Chi tiết Kỹ thuật đã triển khai | Trạng thái |
| :---: | :--- | :--- | :---: |
| **3.1** | **Đồng bộ Core Packages (`core_model`, `core_network`)** | Thêm `gamification_models.dart` (8 models: Leaderboard, EcoBadge, GreenStreak, GamificationProfile, PersonalEsgReport, TimeSeriesPoint, VehicleBreakdown), `gamification_api.dart` và `report_api.dart` — vượt qua `flutter analyze` với **0 issues**. | **ĐÃ HOÀN THÀNH** |
| **3.2** | **Ứng dụng Khách hàng — Bảng xếp hạng & Huy hiệu (`GreenLeaderboardScreen`)** | Bổ sung tab thứ 4 **Xếp hạng** trên `BottomNavigationBar` (`customer_app`): Tab *Bảng xếp hạng* có bộ lọc kỳ, thẻ Thứ hạng cá nhân + khoảng cách lên hạng kế tiếp, Podium Top 3 Vàng/Bạc/Đồng; Tab *Huy hiệu & Chuỗi* hiển thị Danh hiệu Xanh, thanh tiến độ lên hạng, chuỗi ngày xanh 🔥, quãng đường và lưới Huy hiệu kèm tiến độ %. | **ĐÃ HOÀN THÀNH** |
| **3.3** | **Ứng dụng Khách hàng — Báo cáo ESG Cá nhân (`PersonalReportScreen`)** | Nút truy cập trực tiếp từ Trang chủ (`Báo cáo Tác động Xanh ESG`): chọn kỳ `7 ngày` / `Tháng này` / `Năm nay`, thẻ tổng $\text{CO}_2$ + huy hiệu % tăng trưởng, 3 thẻ quy đổi (Ngày cây xanh, Giờ LED 10W, Lần sạc pin), biểu đồ cột xu hướng $\text{CO}_2$ và cơ cấu 3 dòng xe điện. | **ĐÃ HOÀN THÀNH** |
| **3.4** | **Ứng dụng Tài xế — Trung tâm Báo cáo ESG & Top Tài xế Xanh (`DriverGreenHubScreen`)** | Tích hợp thẻ truy cập nhanh ngay tại `DriverCarbonScreen`: giao diện 3 tab gồm **Báo cáo ESG Tài xế** (biểu đồ cột & $\text{CO}_2$ đóng góp), **Top Tài xế Xanh** (thứ hạng tài xế theo tuần/tháng/tất cả) và **Huy hiệu** (kèm tiến độ đạt huy hiệu riêng `Tài xế Tiên phong Xanh`). | **ĐÃ HOÀN THÀNH** |

---

## III. Các Đột Phá Kỹ Thuật & Kiến Trúc Trọng Tâm

### 1. Kiến trúc Bảng xếp hạng Redis Sorted Sets Kết hợp Auto-Warmup PostgreSQL

Để đạt độ trễ truy vấn $O(\log N)$ cho bảng xếp hạng thời gian thực đồng thời đảm bảo độ bền dữ liệu sau khi khởi động lại Redis:
- **Cấu trúc khóa**: `leaderboard:carbon:{weekly|monthly|all_time}:{periodLabel}:{customer|driver|all}`.
- **Cập nhật gia tăng nguyên tử**: Khi `GamificationEventConsumer` nhận sự kiện `incentive.event.credited`, hệ thống thực hiện `ZINCRBY` đồng thời lên 6 ZSET tương ứng và gắn TTL tự động (`14 ngày` cho bảng tuần, `45 ngày` cho bảng tháng).
- **Tính khoảng cách lên hạng (`nextRankGapGrams`)**:

$$
\text{Gap}(u) = \max\Big(0,\; \text{Score}(\text{rank}(u) - 1) - \text{Score}(u)\Big)
$$

- **Phân hạng Xanh 5 cấp (`GreenTier`)**: `SEEDLING` ($< 1\text{ kg}$), `BRONZE_ECO` ($\ge 1\text{ kg}$), `SILVER_ECO` ($\ge 5\text{ kg}$), `GOLD_ECO_WARRIOR` ($\ge 20\text{ kg}$), `PLATINUM_NET_ZERO` ($\ge 50\text{ kg}$).

### 2. Đồng bộ Chuỗi ngày Xanh & Mở khóa Huy hiệu An toàn Đa luồng (Live-E2E Hardening)

Trong quá trình kiểm thử chạy thực tế (**Live E2E**), khi nhiều luồng RabbitMQ Listener (`concurrency: 3`) tiêu thụ đồng thời các sự kiện `incentive.event.credited` tồn đọng cho cùng một người dùng, thao tác `findById` rồi `save` thông thường có thể phát sinh tranh chấp chèn trùng khóa chính (`duplicate key value violates unique constraint`) trên `user_green_streaks` và `user_badges`.

Hệ thống đã xử lý triệt để ngay ở tầng SQL/JPA:
- **`user_green_streaks`**: Dùng câu lệnh nguyên tử `INSERT ... ON CONFLICT (user_id) DO NOTHING` kết hợp khóa bi quan `SELECT ... FOR UPDATE` (`findByIdWithLock`) trước khi cập nhật chuỗi ngày.
- **`user_badges`**: Dùng `INSERT ... ON CONFLICT (user_id, badge_id) DO NOTHING` và kiểm tra số dòng bị ảnh hưởng (`inserted > 0`) để đảm bảo mỗi huy hiệu chỉ được mở khóa và đẩy thông báo WebSocket **đúng 1 lần duy nhất** (idempotent tuyệt đối).

### 3. Hệ phương trình Quy đổi ESG Scope 3 & So sánh Tăng trưởng Kỳ trước

Toàn bộ báo cáo cá nhân và báo cáo quản trị thống nhất theo **Công văn 11232/BNNMT-BĐKH** ($EF_{\text{grid}} = 618.70\;\text{gCO}_2/\text{kWh}$):

$$
\text{TreeDays} = \frac{\Delta E_{\text{CO}_2}\;(\text{g})}{60.0}, \qquad
\text{LedHours}_{10\text{W}} = \frac{\Delta E_{\text{CO}_2}\;(\text{g})}{0.01 \times EF_{\text{grid}}}, \qquad
\text{Growth}(\%) = \frac{\Delta E_{\text{cur}} - \Delta E_{\text{prev}}}{\Delta E_{\text{prev}}} \times 100\%
$$

### 4. Bộ lọc GPS Kalman Filter & Polyline Map-Matching

Kết hợp lọc nhiễu tọa độ GPS bằng bộ lọc **Kalman 2D** (`GpsKalmanFilterService`) loại bỏ sai số trôi đứng yên (*stationary drift* $< 5\text{m}$ khi $v < 1.5\text{ km/h}$), lọc nhảy cóc teleportation ($> 500\text{m}$ trong $3\text{s}$), và **Polyline Map-Matching** (`MapMatchingService`, ngưỡng snap $\le 35\text{m}$) giúp quãng đường thực tế $d_{\text{actual}}$ và kết quả tính $\text{CO}_2$ đạt độ chính xác cao trong môi trường đô thị nhiều nhà cao tầng.

---

## IV. Minh chứng Giao diện Thực tế (Live E2E Screenshots)

Toàn bộ **13 ảnh chụp dưới đây** được chụp trực tiếp từ phiên chạy thực tế (**Live E2E**) bằng Chrome Headless / Puppeteer trên cụm **Backend Spring Boot (`:8080`) + Web Admin Next.js (`:3000`) + Customer Flutter Web (`:3001`) + Driver Flutter Web (`:3002`)** kết nối Docker (`PostgreSQL/PostGIS + Redis + RabbitMQ + MongoDB + MinIO`), kèm dữ liệu thực đã seed qua `scripts/seed_sprint7_demo_data.py`.

### 1. Cổng Quản trị Web Admin (`frontend-admin`)

#### 1.1. Trung tâm Điều hành & Báo cáo Carbon Live (`/`) — KPI, Xu hướng $\text{CO}_2$ & Cơ cấu Đội xe
Hiển thị trực tiếp từ PostgreSQL & Redis: **`28,74 kg CO₂`** (`+100%`), **`479,0 ngày cây`**, **`4.645 giờ đèn LED 10W`**, **`33 chuyến`** (ghép TB `17,2s`), **`4.0 tr đ` GMV**, **`28,7408 PCC`**, biểu đồ vùng đối chiếu Baseline Xe xăng vs EV vs $\text{CO}_2$ cắt giảm, biểu đồ tròn cơ cấu 3 dòng xe điện chuẩn hệ số 2024 (`48,70 / 68,48 / 98,63 g/km`) và hệ số lưới điện `618,70 g/kWh`:

![Trung tâm Điều hành & Báo cáo Carbon Live](./assets/SPRINT_7/admin_executive_dashboard.png)

#### 1.2. Phân bố $\text{CO}_2$ theo Khu vực TP.HCM & Top 5 Bảng xếp hạng Sống xanh (`/`)
Biểu đồ cột ngang kiểm kê phát thải theo các quận trọng điểm (`TP. Thủ Đức`, `Quận 1`, `Quận 7`, `Tân Bình`, `Bình Thạnh`, `Phú Nhuận`, `Quận 3`) cùng bảng Top 5 thành viên sống xanh từ Redis Sorted Set:

![Phân bố CO2 TP.HCM & Top 5 Xếp hạng](./assets/SPRINT_7/admin_executive_districts_leaderboard.png)

#### 1.3. Trang Báo cáo ESG Scope 3 & Bảng xếp hạng Top 20 (`/reports`)
Tích hợp nút **Xuất CSV ESG Scope 3** (HTTP 200, UTF-8 BOM), bộ lọc chu kỳ & vai trò (`Khách hàng` / `Tài xế` / `Tất cả`), bảng xếp hạng Top 20 và thanh tỷ trọng kiểm kê từng quận/huyện TP.HCM:

![Báo cáo ESG Scope 3 & Bảng xếp hạng Top 20](./assets/SPRINT_7/admin_esg_reports_leaderboard.png)

#### 1.4. Hệ thống 11 Huy hiệu Thành tựu (`Eco Badges`) Toàn Hệ thống (`/reports`)
Thống kê thời gian thực số lượng người dùng đã mở khóa từng huy hiệu theo ngưỡng và vai trò (`Eco Seedling: 12 đạt`, `Người Gieo Mầm CO2: 10 đạt`, `Net Zero Pioneer: 3 đạt`, `Thói quen Xanh 7 ngày: 1 đạt`...):

![Thống kê 11 Huy hiệu Thành tựu](./assets/SPRINT_7/admin_esg_badges_stats.png)

#### 1.5. Trung tâm Giám sát Gian lận & An toàn GPS (`/fraud-monitor`)
Hiển thị danh sách cảnh báo gian lận vận tốc GPS bất thường (`Risk Score: 86.5%`) và lệch tiêu hao pin xe điện so với quãng đường di chuyển (`Risk Score: 81.5%`):

![Giám sát Gian lận & An toàn GPS](./assets/SPRINT_7/admin_fraud_monitor_s7.png)

---

### 2. Ứng dụng Di động Khách hàng (`customer_app` — Dark Mode)

#### 2.1. Trang chủ Khách hàng với Truy cập nhanh Báo cáo ESG & Thanh điều hướng 5 Tab
Hiển thị tổng lượng $\text{CO}_2$ cắt giảm cá nhân (`8.96 kg CO2`), thẻ **Báo cáo Tác động Xanh ESG** nổi bật và thanh điều hướng 5 tab tích hợp tab **Xếp hạng**:

![Trang chủ Khách hàng & Thẻ Báo cáo ESG](./assets/SPRINT_7/customer_home_esg.png)

#### 2.2. Báo cáo ESG Cá nhân (`PersonalReportScreen`) — Tuần / Tháng / Năm
Hiển thị tổng tác động 7 ngày (`7.27 kg CO2`, tăng **`+657.8%`**), quy đổi **`121.1 Ngày cây xanh`**, **`1174 Giờ LED 10W`**, **`884 Lần sạc pin`**, biểu đồ cột xu hướng theo từng ngày (`17/12` – `23/12`) và cơ cấu 3 dòng xe điện đã sử dụng:

![Báo cáo ESG Cá nhân Khách hàng](./assets/SPRINT_7/customer_personal_esg_report.png)

#### 2.3. Bảng xếp hạng Sống xanh & Podium Top 3 (`GreenLeaderboardScreen`)
Hiển thị thẻ thứ hạng cá nhân (**`#2 • 3.71 kg CO2 • 3 chuyến`**, gợi ý động lực *"Cần thêm 1.27 kg CO2 để lên hạng #1"*), bục vinh danh Top 3 (Vàng / Bạc / Đồng) và danh sách Top Chiến binh Sống xanh:

![Bảng xếp hạng Sống xanh & Podium Top 3](./assets/SPRINT_7/customer_leaderboard_podium.png)

#### 2.4. Danh hiệu Xanh, Chuỗi ngày Xanh 🔥 & Bộ sưu tập Huy hiệu (`GreenLeaderboardScreen`)
Hiển thị danh hiệu **Hành khách Xanh Bạc** (`8.96 kg / 20.00 kg`), **Chuỗi 7 ngày liên tiếp 🔥**, **6/10 huy hiệu đã mở khóa**, tổng quãng đường **`120.6 km`** và lưới huy hiệu trực quan:

![Huy hiệu & Chuỗi ngày Xanh Khách hàng](./assets/SPRINT_7/customer_badges_streak.png)

---

### 3. Ứng dụng Di động Tài xế (`driver_app` — Dark Mode)

#### 3.1. Màn hình Carbon Xanh Tài xế & Lối vào Trung tâm Báo cáo ESG (`DriverCarbonScreen`)
Tích hợp thẻ **Báo cáo ESG & Top Tài xế Xanh** ngay trong tab Carbon của ứng dụng Tài xế:

![Carbon Tài xế & Lối vào Báo cáo ESG](./assets/SPRINT_7/driver_carbon_esg_entry.png)

#### 3.2. Báo cáo ESG Đóng góp của Tài xế (`DriverGreenHubScreen` — Tab Báo cáo ESG)
Thống kê **`8.65 kg CO2`** đã đóng góp giảm phát thải qua `4 chuyến hoàn thành` (`87.7 km`, `2.5950 PCC`) kèm biểu đồ cột xu hướng 7 ngày:

![Báo cáo ESG Tài xế](./assets/SPRINT_7/driver_esg_report.png)

#### 3.3. Bảng xếp hạng Top Tài xế Xanh (`DriverGreenHubScreen` — Tab Top Tài xế)
Hiển thị thứ hạng tài xế trực tiếp từ Redis Sorted Set (`Hạng của bạn: #1 — 7.15 kg CO2`, đối chiếu cùng các tài xế xe điện khác trong hệ thống):

![Top Tài xế Xanh](./assets/SPRINT_7/driver_leaderboard.png)

#### 3.4. Huy hiệu & Tiến độ Thành tựu Tài xế (`DriverGreenHubScreen` — Tab Huy hiệu)
Hiển thị hạng **Hành khách Xanh Bạc**, **Chuỗi 3 ngày 🔥**, `3/10` huy hiệu đã đạt cùng thanh tiến độ trực quan cho các mốc tiếp theo (`Carbon Crusher 87%`, `Net Zero Pioneer 88%`, `Tài xế Tiên phong Xanh 20%`):

![Huy hiệu Thành tựu Tài xế](./assets/SPRINT_7/driver_badges.png)

---

## V. Bảng Đối chiếu Tiêu chí Nghiệm thu Sprint 7 (`AC-01` đến `AC-12`)

Toàn bộ tiêu chí nghiệm thu của **Sprint 7** (đặc tả tại [SPRINT_7_SPEC.md](./SPRINT_7_SPEC.md)) đã vượt qua kiểm thử tự động (**109/109 Backend Unit Tests PASS**, gồm **9/9** `Sprint7GamificationAndReportTest`), build sạch Web Admin & Mobile và kiểm chứng thực tế trên **Live E2E**:

| Mã AC | Nghiệp vụ Kiểm thử | Bằng chứng Kiểm thử Thực tế (`Sprint7GamificationAndReportTest` / Build / Live E2E) | Đánh giá |
| :---: | :--- | :--- | :---: |
| **AC-01** | Migration `V7` tạo schema Gamification & seed 11 huy hiệu | Flyway chạy thành công `V7__sprint7_gamification_reports.sql` trên PostgreSQL 16; `/admin/analytics/badges` trả đủ 11 huy hiệu. | **PASS** |
| **AC-02** | Cập nhật 6 Redis Sorted Sets + TTL khi nhận sự kiện thưởng | `S7-01` xác nhận 6 lệnh `ZINCRBY` (`WEEKLY`/`MONTHLY`/`ALL_TIME` × `role`/`ALL`) và 4 lệnh `EXPIRE` TTL. | **PASS** |
| **AC-03** | API Leaderboard tính đúng thứ hạng, `currentUserEntry` & `nextRankGapGrams` | `S7-02` PASS; Live E2E màn hình Customer hiển thị chính xác `#2 (3.71 kg)` và khoảng cách lên `#1` là `1.27 kg CO2`. | **PASS** |
| **AC-04** | Tự động warmup/fallback PostgreSQL khi Redis trống hoặc gián đoạn | `S7-03` PASS; xóa cache `leaderboard:carbon:*` trên Redis khi seed và lần truy vấn đầu tự nạp đầy đủ thứ hạng. | **PASS** |
| **AC-05** | Chuỗi ngày xanh (`Green Streak`) & an toàn đa luồng | `S7-04` kiểm chứng cùng ngày / liên tiếp / đứt chuỗi; `INSERT ON CONFLICT` + `SELECT FOR UPDATE` loại bỏ hoàn toàn race condition đa luồng. | **PASS** |
| **AC-06** | Mở khóa Huy hiệu idempotent & phân biệt `CUSTOMER` / `DRIVER` | `S7-05` xác nhận không cấp trùng huy hiệu đã sở hữu và lọc đúng `target_role`; Live E2E Customer đạt `6/10` (streak 7 ngày), Driver đạt `3/10`. | **PASS** |
| **AC-07** | RabbitMQ Consumer xử lý `incentive.event.credited` & `redeemed` | `S7-06` PASS; Live startup tiêu thụ mượt toàn bộ message tồn trong queue `q.incentive.events`. | **PASS** |
| **AC-08** | Báo cáo ESG cá nhân (`WEEKLY`/`MONTHLY`/`YEARLY`) cho Khách & Tài xế | `S7-07` & `S7-09` PASS; quy đổi cây xanh (`60g/ngày`), LED 10W (`6.187g/giờ`), % tăng trưởng & cơ cấu 3 dòng xe khớp 100% trên Live Mobile. | **PASS** |
| **AC-09** | Executive Dashboard Web Admin `/` dùng 100% dữ liệu thực | Thay sạch dữ liệu mock; hiển thị 5 KPI thực, AreaChart Baseline vs EV, PieChart chuẩn 2024 (`618.70 g/kWh`), District BarChart & Top 5 Leaderboard. | **PASS** |
| **AC-10** | Xuất báo cáo kiểm kê khí nhà kính ESG Scope 3 dạng CSV UTF-8 BOM | `S7-08` PASS; Live `GET /admin/analytics/esg-export?period=MONTHLY` trả `HTTP 200` (`1,049 bytes`), đầy đủ BOM, CV 11232, phương tiện & quận TP.HCM. | **PASS** |
| **AC-11** | GPS Kalman Filter, Map-Matching & Fraud Detection hồi quy xanh | Toàn bộ unit tests `GpsKalmanFilterServiceTest`, `MapMatchingServiceTest`, `ActualDistanceCalculatorTest`, `FraudDetectionServiceTest` PASS trong tổng **109/109**. | **PASS** |
| **AC-12** | Build & Static Analysis sạch toàn hệ thống (Web Admin + Mobile) | Web Admin `npm run lint && npm run build && npx tsc --noEmit` xanh (**19/19 routes**); Mobile `core_model`/`core_network` **0 issues**, `customer_app` (**3/3 tests**) & `driver_app` (**1/1 test**) PASS. | **PASS** |

---

## VI. Kết luận & Sẵn sàng Chuyển tiếp Sprint 8

1. **Tổng kết Thành quả Sprint 7**:
   - Đã hoàn thành trọn vẹn hệ thống **Dashboard Báo cáo ESG & Gamification** xuyên suốt Backend (`module-gamification`, `module-analytics`), Web Admin (`/`, `/reports`) và 2 ứng dụng di động Dark Mode (`customer_app`, `driver_app`).
   - Toàn bộ dữ liệu báo cáo & bảng xếp hạng đều vận hành trên dữ liệu thực từ PostgreSQL/PostGIS & Redis Sorted Sets, chuẩn hóa theo **Công văn 11232/BNNMT-BĐKH (`618.70 gCO₂/kWh`)**, đã khắc phục triệt để bài toán đồng thời ở tầng consumer qua kiểm thử Live E2E thực tế.
   - Đạt **109/109 Backend Unit Tests PASS**, **Web Admin build sạch 19 routes**, **Mobile Apps pass `flutter analyze` & `flutter test`**, kèm **13 ảnh minh chứng Live E2E** đầy đủ cho cả 3 vai trò Quản trị viên, Khách hàng và Tài xế.

2. **Kế hoạch Chuyển tiếp Sprint 8 (Hoàn thiện Web Admin, AI Copilot & Kiểm thử Hệ thống)**:
   - Kết nối thêm các API `/admin/analytics/*` vào **AI Admin Copilot** (`/ai-copilot`) để quản trị viên hỏi đáp trực tiếp số liệu ESG, bảng xếp hạng và phân bố theo quận TP.HCM bằng ngôn ngữ tự nhiên.
   - Thực hiện **Stress Test (Apache JMeter)** mô phỏng 1.000 tài xế / 500 khách hàng cao điểm và **Security / Fraud Testing** trước khi triển khai AWS Production & tổng hợp Báo cáo Khóa luận Tốt nghiệp.
