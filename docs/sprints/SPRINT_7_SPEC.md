# Đặc tả Kỹ thuật Sprint 7 — Dashboard Báo cáo ESG & Gamification

> **Dự án**: Green Mobility Platform  
> **Giai đoạn**: **Sprint 7 — Dashboard Báo cáo & Gamification**  
> **Thời gian kế hoạch (Đề cương KLTN)**: 07/12/2026 – 13/12/2026  
> **Tham chiếu**: [01_MASTER_ARCHITECTURE.md](../01_MASTER_ARCHITECTURE.md), [02_BACKEND_SPEC.md](../02_BACKEND_SPEC.md), [03_MOBILE_SPEC.md](../03_MOBILE_SPEC.md), [04_ADMIN_SPEC.md](../04_ADMIN_SPEC.md), [05_AGENT_PLAYBOOK.md](../05_AGENT_PLAYBOOK.md)

---

## 1. Mục tiêu Sprint 7

Hoàn thiện trụ cột **Báo cáo Tác động Môi trường (Green Reporting / ESG Scope 3)** và **Gamification (Bảng xếp hạng, Huy hiệu, Chuỗi ngày xanh)** đồng bộ xuyên suốt Backend, Web Admin và 2 ứng dụng Mobile (Customer & Driver):

1. **Gamification Engine (`module-gamification`)**:
   - Bảng xếp hạng Sống xanh (Tuần / Tháng / Toàn thời gian; lọc Khách hàng / Tài xế / Tất cả) sử dụng **Redis Sorted Sets (`ZINCRBY` / `ZREVRANGE WITHSCORES` / `ZREVRANK`)** kèm cơ chế tự động warmup & fallback từ PostgreSQL.
   - Hệ thống **11 Huy hiệu Thành tựu (`eco_badges`, `user_badges`)** và **Chuỗi ngày Sống xanh (`user_green_streaks`)**.
   - Consumer lắng nghe RabbitMQ queue `q.incentive.events` (`incentive.event.credited`, `incentive.event.redeemed`) để cập nhật bảng xếp hạng, streak, tự động mở khóa huy hiệu và gửi thông báo real-time qua STOMP `/user/queue/gamification`.
2. **Báo cáo ESG Cá nhân (`module-analytics` — `PersonalReportService`)**:
   - Tổng hợp dữ liệu tuần (`WEEKLY`), tháng (`MONTHLY`), năm (`YEARLY`) cho cả Khách hàng và Tài xế: tổng CO2 giảm, % tăng trưởng so với kỳ trước, quy đổi cây xanh / đèn LED 10W (chuẩn CV 11232/BNNMT-BĐKH `618.70 gCO₂/kWh`) / số lần sạc điện thoại, chuỗi thời gian và cơ cấu loại xe điện.
3. **Executive Green Dashboard & Báo cáo ESG Toàn hệ thống (Web Admin)**:
   - Thay thế 100% số liệu tĩnh trên trang chủ `/` bằng KPI và biểu đồ dữ liệu thật (Carbon Offset Trend Baseline vs EV, Fleet Distribution chuẩn 2024, Phân bố theo Quận/Huyện TP.HCM, Top 5 Leaderboard).
   - Bổ sung trang chuyên biệt `/reports` cho Báo cáo ESG Scope 3, Bảng xếp hạng Top 20, thống kê mở khóa Huy hiệu và chức năng xuất CSV UTF-8 BOM.
4. **Ứng dụng Di động (`customer_app` & `driver_app`)**:
   - Customer App: Tab **Xếp hạng** (`GreenLeaderboardScreen`: Podium Top 3, Hạng cá nhân + khoảng cách lên hạng, Green Tier, Streak, lưới Huy hiệu) và màn hình **Báo cáo ESG Cá nhân** (`PersonalReportScreen`).
   - Driver App: Màn hình **Báo cáo ESG & Top Tài xế Xanh** (`DriverGreenHubScreen`: Báo cáo đóng góp CO2, Bảng xếp hạng Tài xế, Huy hiệu tài xế).

---

## 2. Thiết kế Cơ sở Dữ liệu (`V7__sprint7_gamification_reports.sql`)

- `eco_badges`: Danh mục 11 huy hiệu mặc định (`ECO_SEEDLING`, `CARBON_SAVER_1KG`, `GREEN_STREAK_3D`, `GREEN_COMMUTER_10`, `CARBON_CRUSHER_10KG`, `GREEN_STREAK_7D`, `NET_ZERO_PIONEER_100KM`, `TREE_GUARDIAN`, `EV_DRIVER_HERO`, `ECO_CHAMPION_50`, `CARBON_MASTER_50KG`).
- `user_badges`: Lưu huy hiệu đã mở khóa với ràng buộc `UNIQUE(user_id, badge_id)`.
- `user_green_streaks`: Lưu chuỗi ngày hiện tại, chuỗi kỷ lục, tổng số ngày hoạt động xanh và ngày chuyến xanh gần nhất.
- Chỉ mục truy vấn Aggregation trên `trips(status, completed_at DESC)`, `trips(driver_id, status, completed_at DESC)`, `trips(customer_id, status, completed_at DESC)` và `trip_impact_receipts(created_at DESC)`.

---

## 3. Đặc tả REST API Sprint 7

| Endpoint | Quyền | Mô tả |
| :--- | :--- | :--- |
| `GET /gamification/profile` | Authenticated | Hồ sơ Gamification (Green Tier, tiến độ lên hạng, Streak, thứ hạng tuần/tháng, huy hiệu gần nhất). |
| `GET /gamification/leaderboard` | Authenticated | Bảng xếp hạng (`period=WEEKLY\|MONTHLY\|ALL_TIME`, `role=CUSTOMER\|DRIVER\|ALL`, `limit=20`) + `currentUserEntry` + `nextRankGapGrams`. |
| `GET /gamification/badges` | Authenticated | Toàn bộ huy hiệu áp dụng theo vai trò kèm `currentValue`, `progressPercent`, `unlocked`, `unlockedAt`. |
| `POST /gamification/sync` | Authenticated | Đồng bộ lại streak và kiểm tra mở khóa huy hiệu từ lịch sử chuyến đi. |
| `GET /reports/personal` | Authenticated | Báo cáo ESG cá nhân (`period=WEEKLY\|MONTHLY\|YEARLY`) cho Khách hàng & Tài xế. |
| `GET /admin/analytics/overview` | Admin/Finance/Operator | KPI tổng quan toàn hệ thống, tỷ lệ ghép, thời gian ghép TB, đội xe online, GMV, PCC, hệ số lưới điện 2024. |
| `GET /admin/analytics/carbon-trend` | Admin/Finance/Operator | Chuỗi thời gian phát thải Baseline Xe xăng vs EV vs CO2 cắt giảm ròng. |
| `GET /admin/analytics/fleet-distribution` | Admin/Finance/Operator | Cơ cấu 3 dòng xe điện kèm số xe, số chuyến, quãng đường, CO2 giảm và hệ số giảm/km. |
| `GET /admin/analytics/districts` | Admin/Finance/Operator | Phân bố chuyến xe & CO2 giảm theo các quận/khu vực TP.HCM. |
| `GET /admin/analytics/leaderboard` | Admin/Finance/Operator | Bảng xếp hạng Top Khách hàng & Tài xế cho trang quản trị. |
| `GET /admin/analytics/badges` | Admin/Finance/Operator | Thống kê số lượng người dùng đã mở khóa từng huy hiệu. |
| `GET /admin/analytics/esg-export` | Admin/Finance/Operator | Xuất file CSV UTF-8 BOM báo cáo kiểm kê khí nhà kính ESG Scope 3. |

---

## 4. Tiêu chí Nghiệm thu (`S7-01` – `S7-09`)

- **S7-01**: Sự kiện cộng thưởng cập nhật đồng thời 6 Redis Sorted Sets (`WEEKLY`/`MONTHLY`/`ALL_TIME` × `role`/`ALL`) kèm TTL tự động.
- **S7-02**: API Leaderboard trả đúng thứ hạng, `currentUserEntry`, `nextRankGapGrams` và phân loại `greenTier`.
- **S7-03**: Tự động warmup/fallback từ PostgreSQL khi Redis trống hoặc không khả dụng.
- **S7-04**: Chuỗi ngày xanh xử lý chính xác trường hợp cùng ngày, ngày liên tiếp và đứt chuỗi.
- **S7-05**: Mở khóa huy hiệu idempotent và tôn trọng phân quyền `target_role` (`CUSTOMER`, `DRIVER`, `ALL`).
- **S7-06**: `GamificationEventConsumer` định tuyến đúng cả `incentive.event.credited` và `incentive.event.redeemed`.
- **S7-07**: Báo cáo ESG cá nhân tính đúng quy đổi cây xanh, đèn LED 10W (`618.70 g/kWh`), % tăng trưởng và đủ chuỗi thời gian.
- **S7-08**: Xuất CSV ESG Scope 3 có UTF-8 BOM, thông số CV 11232/BNNMT-BĐKH, phân bổ phương tiện & khu vực TP.HCM.
- **S7-09**: Web Admin (`next build` + `tsc`) và Mobile (`flutter analyze` + `flutter test`) build sạch, không lỗi.
