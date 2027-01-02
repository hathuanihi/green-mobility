# Kịch bản Demo Tổng hợp 8 Sprints — Nền tảng Green Mobility (KLTN)

> **Dự án**: Nền tảng gọi xe điện tích hợp hệ thống đo lường, báo cáo và khuyến khích giảm phát thải carbon (**Green Mobility**)  
> **Phạm vi**: **Đầy đủ 8 Sprints (Sprint 1 → Sprint 8)** trên cả 3 phân hệ (**Backend Spring Boot**, **Web Admin Next.js 14**, **Mobile Flutter Customer & Driver App**)  
> **Sinh viên thực hiện**: Phạm Hà Anh Thư (`23521544`) & Nguyễn Minh Thiện (`23521484`) — **GVHD**: TS. Đỗ Thị Thanh Tuyền (UIT - ĐHQG TP.HCM)  
> **Thời lượng khuyến nghị**: **20 phút** (bản đầy đủ) hoặc **10 phút** (bản rút gọn hội đồng — xem bảng phân bổ ở cuối tài liệu).

---

## 0. Chuẩn bị Trước Giờ Demo (3 phút)

### 0.1. Bố trí 3 Màn hình Trình chiếu
| Vị trí | Phân hệ | URL / Thiết bị | Vai trò trình bày |
| :---: | :--- | :--- | :--- |
| **Trái** | **Customer App** (Flutter) | iPhone / iOS Simulator | Đặt xe, áp mã, live tracking, thanh toán, Ví Carbon, Eco-Store, Xếp hạng, Chuông 🔔 |
| **Giữa** | **Web Admin Portal** (Next.js 14) | `http://localhost:3000` | KYC, Pricing, Live Tracking + Heatmap, Fraud ML/XAI, Ledger Audit, ESG Reports, AI Copilot, GPS Replay, Chuông 🔔 |
| **Phải** | **Driver App** (Flutter) | iPhone / iOS Simulator | KYC/FaceID, Online GPS/Pin, Nhận cuốc, Geofence 200m, Thu nhập/Rút tiền, Driver Green Hub, Chuông 🔔 |

### 0.2. Tài khoản Demo Chuẩn (Mật khẩu chung: `Admin@123456`)
| Vai trò | Số điện thoại | Họ tên / Ghi chú |
| :--- | :--- | :--- |
| **Admin (`ROLE_ADMIN`)** | `0900000001` | Quản trị viên Hệ thống (`admin@greenmobility.vn`) |
| **Customer (`ROLE_CUSTOMER`)** | `0901234567` | Phạm Hà Anh Thư — có sẵn lịch sử chuyến xanh & ví Carbon |
| **Driver (`ROLE_DRIVER`)** | `0987654321` | Nguyễn Minh Thiện — tài xế đã duyệt KYC, xe điện VinFast |

### 0.3. Lệnh Khởi động & Làm mới Dữ liệu Nhanh
```bash
# 1. Hạ tầng Docker (PostgreSQL/PostGIS, Redis, MongoDB, RabbitMQ, MinIO)
docker compose up -d

# 2. Backend Spring Boot (:8080, Flyway V1–V9 tự động chạy)
cd backend && mvn spring-boot:run

# 3. Web Admin Next.js (:3000)
cd frontend-admin && npm run dev

# 4. (Tùy chọn) Seed idempotent dữ liệu Sprint 8 (Promo, Dispute, Replay Trace, ML Alert, Share Link)
python3 scripts/seed_sprint8_demo_data.py
```

---

## CẢNH 1 — SPRINT 1: Định danh, Duyệt KYC Tài xế & Xác thực Khuôn mặt (2 phút)

**Mục tiêu chứng minh**: Quy trình kiểm duyệt đối tác tài xế xe điện chặt chẽ (RBAC + KYC + sinh trắc học khuôn mặt) và đồng bộ thông báo thời gian thực hai chiều.

| Bước | Thao tác thực hiện | Kết quả hiển thị & Điểm nhấn nói với Hội đồng |
| :---: | :--- | :--- |
| **1.1** | Trên **Driver App**, mở màn hình hồ sơ tài xế (hoặc đăng ký tài xế mới + nộp ảnh CCCD/GPLX/đăng ký xe điện). | Dữ liệu tài liệu lưu an toàn trên **MinIO**, trạng thái chuyển `PENDING_REVIEW`. Đồng thời **Chuông 🔔 Web Admin** nhảy thông báo `NEW_KYC_SUBMISSION`. |
| **1.2** | Trên **Web Admin** → bấm vào thông báo (hoặc mở `/drivers`) → xem chi tiết giấy tờ xe điện + bấm **Phê duyệt KYC**. | Backend cập nhật trạng thái `APPROVED` và đẩy STOMP `/topic/user-notifications/{driverId}` (`KYC_APPROVED`). |
| **1.3** | Quan sát **Driver App** ngay lúc Admin vừa bấm duyệt. | **Banner iOS trượt xuống** báo *"Hồ sơ KYC của bạn đã được phê duyệt!"*, màn hình tự động reload sang badge **`• ĐÃ PHÊ DUYỆT`**. |
| **1.4** | Tài xế bật trạng thái trực tuyến → giới thiệu bước **Xác thực Khuôn mặt (Face Verification)** đầu ca. | Nhấn mạnh: Xác thực bằng hình ảnh trực tiếp tránh tình trạng mượn tài khoản; xử lý bất đồng bộ + cache vector giúp tối ưu độ trễ khi nhiều tài xế mở ca cùng lúc. |

---

## CẢNH 2 — SPRINT 2: Biểu giá Động, Khuyến mãi & Điều phối 1–n Nhận thức Pin EV (3 phút)

**Mục tiêu chứng minh**: Engine dự toán cước + phát thải carbon trước chuyến đi chuẩn Việt Nam, kiểm soát khuyến mãi không cộng dồn, và thuật toán ghép cặp ưu tiên xe điện theo vị trí + dung lượng pin.

| Bước | Thao tác thực hiện | Kết quả hiển thị & Điểm nhấn nói với Hội đồng |
| :---: | :--- | :--- |
| **2.1** | Trên **Web Admin** → mở `/pricing` (lướt nhanh 2 tab **Biểu giá Xe điện** & **Chiến dịch Khuyến mãi**). | Cho thấy 3 biểu giá động có versioning + cache 60s (**E-Car 4S**: `20k / 12k/km`, **E-Car 7S**: `25k / 14.5k/km`, **E-Bike**: `12k / 4.5k/km`) và 3 mã khuyến mãi live (`GREENNEW20`, `UIT2026`, `CARPOOL50K`). |
| **2.2** | Trên **Customer App** → bấm **Đặt xe điện ngay** → chọn tuyến **Chợ Bến Thành → Landmark 81**. | Hệ thống gọi định tuyến OSRM/Goong tính đồng thời **giá cước** và **lượng $\text{CO}_2$ dự kiến tiết kiệm** cho cả 3 loại xe theo **Công văn 11232/BNNMT-BĐKH** (`618.70 gCO₂/kWh`). |
| **2.3** | Thử nhập mã khuyến mãi `GREENNEW20` (hoặc chọn Voucher Eco-Store). | Giải thích quy tắc **khóa bi quan (`SELECT FOR UPDATE`)** chống vượt lượt dùng và **chặn cộng dồn** mã khuyến mãi + voucher (`400 PROMO_CANNOT_STACK`). |
| **2.4** | Trên **Driver App** (đã bật **Trực tuyến** trong bán kính `< 3km`, pin `94%`) → Khách bấm **Đặt xe**. | Giải thích thuật toán ghép cặp **Redis GEO bán kính 3km**: loại tự động tài xế **pin dưới ngưỡng an toàn**, chấm điểm ưu tiên khoảng cách + pin + đánh giá. *(Nêu nhanh 2 case biên: tài xế 1 bỏ qua → tự chuyển tài xế 2; khách bấm hủy khi đang radar → giải phóng ngay).* |
| **2.5** | **Driver App** rung + trượt **Banner `NEW_DISPATCH`** (*"Cuốc xe mới cách 0.8 km!"*) → Tài xế bấm **Nhận cuốc**. | **Customer App** lập tức trượt **Banner `TRIP_MATCHED`** và chuyển sang bản đồ đón khách. |

---

## CẢNH 3 — SPRINT 3: Live Tracking 3 Màn hình, Geofence 200m & Chia sẻ Ẩn PII (3 phút)

**Mục tiêu chứng minh**: Theo dõi vị trí thời gian thực mượt mà trên cả 3 màn hình, chống hoàn thành chuyến gian lận qua Geofence 200m, và tính năng an toàn chia sẻ hành trình ẩn danh tính.

| Bước | Thao tác thực hiện | Kết quả hiển thị & Điểm nhấn nói với Hội đồng |
| :---: | :--- | :--- |
| **3.1** | Trên **Web Admin** → mở `/trips/live-tracking` và bật nút **`Heatmap CO₂`**. | Hiển thị đồng bộ tuyến đường + icon xe điện di chuyển mượt trên cả 3 màn hình (nhờ **Kalman Filter** + nội suy mượt trên tuyến). Lớp **`Heatmap CO₂: 8 cụm`** từ PostGIS `ST_SnapToGrid` phủ trực quan các điểm nóng giảm phát thải TP.HCM. |
| **3.2** | Tài xế di chuyển đến điểm đón → bấm **Đã đến điểm đón** → bấm **Bắt đầu chuyến đi**. | Customer nhận **Banner `DRIVER_ARRIVED`**, trạng thái chuyến chuyển `IN_TRIP` đồng bộ trên cả 3 màn hình. |
| **3.3** | **Demo tính năng Chia sẻ Hành trình Ẩn PII (Sprint 8)**: Trên Customer App bấm **Chia sẻ chuyến đi** (hoặc mở tab ẩn danh URL `/track/demo-s8-live-in-trip-2026`). | Không cần đăng nhập vẫn xem được tiến trình chuyến đi, ETA và $\text{CO}_2$ dự kiến; hiển thị badge **`Đã ẩn PII`** (tên tài xế rút gọn `Nam L.`, biển số che `51K-***22`). Link của chuyến đã xong quá 60 phút tự trả `410 SHARE_LINK_EXPIRED`. |
| **3.4** | **Demo Case Biên Geofence 200m**: Khi tài xế còn cách điểm trả `> 200m`, bấm **Hoàn thành chuyến**. | Backend tính khoảng cách **Haversine** và **từ chối ngay** với thông báo rõ khoảng cách còn lại — chặn tài xế kết thúc cuốc sớm. |
| **3.5** | Đưa vị trí tài xế vào bán kính `≤ 200m` của điểm trả → bấm **Hoàn thành chuyến**. | Chuyến đi hoàn tất hợp lệ (`COMPLETED`), tự động phát sự kiện bất đồng bộ sang **RabbitMQ** để tính Carbon (Sprint 4), Thanh toán (Sprint 5), Thưởng PCC (Sprint 6) và Gamification (Sprint 7). |

---

## CẢNH 4 — SPRINT 4: Đo lường Carbon, Giấy Chứng nhận Xanh & Chống Gian lận Realtime (2.5 phút)

**Mục tiêu chứng minh**: Hệ số phát thải khoa học theo chuẩn Việt Nam không chỉ để hiển thị mà là đầu vào kinh tế cho Tín chỉ Carbon; phát hiện và xử lý gian lận GPS ngay trong thời gian thực.

| Bước | Thao tác thực hiện | Kết quả hiển thị & Điểm nhấn nói với Hội đồng |
| :---: | :--- | :--- |
| **4.1** | Trên **Customer App** ngay sau khi chuyến kết thúc → xem **Banner `TRIP_COMPLETED_CARBON`** và màn hình **Giấy Chứng nhận Tác động Xanh**. | Hiển thị quãng đường thực tế GPS (`ActualDistanceCalculator`), $\text{CO}_2$ tiết kiệm thực tế (gram), quy đổi cây xanh và link chứng nhận công khai (`/eco/certificate/[slug]`). |
| **4.2** | Trên **Web Admin** → mở nhanh `/emissions`. | Trình bày bảng hệ số chuẩn **CV 11232/BNNMT-BĐKH (2024)**: lưới điện VN `618.70 gCO₂/kWh` → mức giảm ròng **Xe máy điện `48.70 g/km`**, **Ô tô điện 4 chỗ `68.48 g/km`**, **Ô tô điện 7 chỗ `98.63 g/km`**, được bảo vệ bởi ràng buộc `CHECK` trực tiếp trong PostgreSQL. |
| **4.3** | **Demo Phát hiện & Xử lý Gian lận Realtime**: Mô phỏng bước nhảy tọa độ/tốc độ bất thường trên Simulator (hoặc chọn cảnh báo GPS Mocking đang chờ duyệt tại `/fraud-monitor`). | `FraudDetectionService` tự bắt lỗi và đẩy cảnh báo đỏ lên **Chuông 🔔 Admin (`FRAUD_ALERT_DETECTED`)**. |
| **4.4** | Admin vào `/fraud-monitor` → bấm **Xử lý vi phạm** (thử `Cảnh cáo` / `Buộc Offline` / `Đóng băng ví Carbon` hoặc `Khóa tài khoản` kèm lý do). | **Driver App** nhận ngay popup cưỡng chế qua STOMP `/topic/driver-enforcement/{driverId}`. Nếu khóa tài khoản, tài xế bị đá đăng xuất và khi đăng nhập lại sẽ **hiển thị rõ lý do bị khóa** lấy từ `audit_logs`. *(Nhớ mở khóa lại nếu tiếp tục demo Driver ở các cảnh sau).* |

---

## CẢNH 5 — SPRINT 5: Thanh toán Đa kênh, Ví Xanh, Thu nhập & Rút tiền Tài xế (2.5 phút)

**Mục tiêu chứng minh**: Dòng tiền thanh toán minh bạch 4 phương thức, bảo mật tài khoản ngân hàng AES-256-GCM và chia doanh thu 80/20 nguyên tử trên sổ cái kép.

| Bước | Thao tác thực hiện | Kết quả hiển thị & Điểm nhấn nói với Hội đồng |
| :---: | :--- | :--- |
| **5.1** | Trên **Customer App** → chọn thanh toán bằng **Ví Xanh (`GREEN_WALLET`)** (hoặc giới thiệu 4 phương thức: Ví Xanh, Tiền mặt có trần nợ 500k, VNPay/MoMo ký HMAC + IPN Idempotent). | Trừ ví khách hàng tức thì, tự động chia **80% vào ví thu nhập tài xế** và **20% doanh thu sàn** trong 1 giao dịch nguyên tử (chống deadlock theo thứ tự khóa UUID). |
| **5.2** | Trên **Driver App** → mở tab **Thu nhập** → xem doanh thu ngày/tuần/tháng → gửi một **Yêu cầu rút tiền** về tài khoản ngân hàng. | Hệ thống phong tỏa số dư khả dụng sang tài khoản ký quỹ (`DRIVER_PAYOUT_CLEARING`), mã hóa STK bằng **AES-256-GCM** và bắn thông báo `NEW_WITHDRAWAL_REQUEST` tới Admin. |
| **5.3** | Trên **Web Admin** → mở `/withdrawals` → chỉ vào STK đã che 4 số cuối (`•••• 8888`) → bấm **Phê duyệt** (nhập mã tham chiếu ngân hàng `VCB-REF-2026`). | **Driver App** lập tức trượt **Banner `WITHDRAWAL_APPROVED`**. |
| **5.4** | Trên **Web Admin** → lướt nhanh `/payments` và `/finance`. | Xem KPI GMV, Doanh thu sàn 20%, biểu đồ dòng tiền 7 ngày và cơ cấu 4 phương thức thanh toán từ dữ liệu SQL thật. |

---

## CẢNH 6 — SPRINT 6: Tín chỉ Carbon (PCC), Eco-Store & Kiểm toán Sổ cái 3 Tiền tệ (2.5 phút)

**Mục tiêu chứng minh**: Vòng khép kín kinh tế xanh — $\text{CO}_2$ thực tế chuyển thành tài sản số (`PCC` & `ECO_POINT`), đổi quà chống oversell và bảo toàn sổ cái kép đa tiền tệ tuyệt đối ($\Delta = 0.0000$).

| Bước | Thao tác thực hiện | Kết quả hiển thị & Điểm nhấn nói với Hội đồng |
| :---: | :--- | :--- |
| **6.1** | Trên **Customer App** → mở tab **Ví & Carbon** → chuyển qua lại 2 tab **Biến động VNĐ** và **Sổ cái PCC & Điểm Xanh**. | Giải thích cơ chế **Join-Barrier Idempotent**: chỉ giải ngân thưởng khi đồng thời đủ `carbon_ready = true` VÀ `payment_ready = true` và sạch gian lận (`HELD_FOR_FRAUD` nếu có cảnh báo), chia **70% Khách hàng / 30% Tài xế**. |
| **6.2** | Bấm **Quy đổi `PCC → VNĐ`** (tỷ giá `500 đ/PCC`, trần `100 PCC/tháng`) và mở tab **Eco-Store** để đổi 1 voucher di chuyển xanh / đóng góp trồng cây. | Trừ PCC nguyên tử (`decrementStockAtomic` chống oversell 200 luồng), sinh mã voucher dùng cho chuyến sau (nền tảng trợ giá từ tài khoản `SYS:PROMO_EXPENSE:VND`, tài xế vẫn nhận đủ 80% cước gốc). |
| **6.3** | Trên **Web Admin** → mở `/incentives/catalog` và `/incentives/ledger-audit`. | **Điểm ăn tiền lớn nhất phần tài chính**: chỉ thẳng 3 thẻ kiểm toán bất biến Zero-Sum — **`VND = 0.0000`**, **`PCC = 0.0000`**, **`ECO_POINT = 0.0000`**, `isBalanced = true` (bảo vệ bằng DB trigger `trg_ledger_immutable` & `trg_check_tx_single_currency`), cùng bảng điều khiển `Circuit-Breaker`, duyệt `HELD_FOR_FRAUD` và `Outbox Re-drive`. |

---

## CẢNH 7 — SPRINT 7: Dashboard ESG Scope 3, Xuất CSV & Gamification (2 phút)

**Mục tiêu chứng minh**: Báo cáo kiểm kê phát thải chuyên nghiệp chuẩn doanh nghiệp ESG Scope 3 kết hợp cơ chế giữ chân người dùng (Gamification) thời gian thực bằng Redis Sorted Sets.

| Bước | Thao tác thực hiện | Kết quả hiển thị & Điểm nhấn nói với Hội đồng |
| :---: | :--- | :--- |
| **7.1** | Trên **Web Admin** → mở Trang chủ `/` (chuyển bộ lọc `Toàn thời gian`). | Chỉ vào 5 KPI live 100%: **Tổng $\text{CO}_2$ đã giảm**, quy đổi **Ngày cây xanh / Giờ đèn LED 10W**, **Biểu đồ vùng đối chiếu Baseline Xe xăng vs Phát thải EV**, **Biểu đồ tròn 3 dòng xe** và **Biểu đồ cột theo quận TP.HCM**. |
| **7.2** | Mở `/reports` → bấm **Xuất ESG CSV** và lướt bảng xếp hạng Top 20 + lưới 11 Huy hiệu. | Tải ngay file **CSV ESG Scope 3** chuẩn UTF-8 BOM mở trực tiếp bằng Excel không lỗi font tiếng Việt. |
| **7.3** | Trên **Customer App** → mở tab **Xếp hạng** (Podium Top 3 Vàng/Bạc/Đồng, thanh khoảng cách lên hạng, Chuỗi ngày Xanh 🔥, Huy hiệu) và **Báo cáo Tác động Xanh ESG** (`7 ngày / Tháng / Năm`). | Trên **Driver App**, lướt nhanh tab **Carbon → Driver Green Hub** (Báo cáo ESG tài xế + Top Tài xế Xanh + Huy hiệu riêng tài xế). Nhấn mạnh độ trễ truy vấn $O(\log N)$ nhờ **Redis ZSET** + tự động warmup từ PostgreSQL. |

---

## CẢNH 8 — SPRINT 8: AI Copilot (SSE), ML Isolation Forest + XAI, GPS Replay, Khiếu nại & Thông báo Hybrid (3.5 phút)

**Mục tiêu chứng minh**: Lớp trí tuệ vận hành AI/ML hiện đại, giải thích minh bạch XAI, công cụ điều tra hành trình GPS Replay và hoàn thiện sẵn sàng vận hành thực tế.

| Bước | Thao tác thực hiện | Kết quả hiển thị & Điểm nhấn nói với Hội đồng |
| :---: | :--- | :--- |
| **8.1** | **AI Operations Copilot**: Mở `/ai-copilot` (hoặc bấm nút nổi **AI Copilot** ở góc dưới phải mọi trang) → gõ *"Thống kê lượng CO₂ cắt giảm theo quận TP.HCM"* hoặc *"Kiểm toán sổ cái 3 tiền tệ hôm nay"*. | Streaming **SSE** hiện trực tiếp trace gọi công cụ chỉ đọc (`get_district_breakdown` / `get_ledger_audit_status` trong vài ms) và vẽ **biểu đồ Recharts ngay trong khung chat**. Nhấn mạnh: chỉ dùng **11 công cụ whitelist chỉ đọc** (tuyệt đối không sinh raw SQL chống SQL Injection/Hallucination) và tự fallback sang `local-live-analytics` khi hết quota Gemini. |
| **8.2** | **Phát hiện Gian lận ML & XAI**: Mở `/fraud-monitor` → chỉ vào thẻ mô hình **Isolation Forest** (`iforest-20261228-9821`, $T=100$ cây, $\psi=256$, huấn luyện 240 mẫu trong `25 ms`) → bấm xem **Bằng chứng XAI** của cảnh báo `ML_ANOMALY_DETECTED`. | Modal hiển thị biểu đồ thanh **8 đặc trưng XAI cộng đúng `100.0%`** (`mock_provider_flag 42.5%`, `max_accel_ms2 21.0%`, `distance_ratio_to_osrm 14.5%`...) giúp vận hành viên hiểu rõ *vì sao AI gắn cờ* thay vì hộp đen. |
| **8.3** | **Khiếu nại & GPS Replay 1-Click**: Mở `/disputes` → chọn khiếu nại `DSP-S8-0001` → bấm nút **Mở GPS Replay đối chiếu** (`/trips/66666666-1111-4444-8888-000000000002/replay`). | Bấm **Play (`2x / 5x`)** tua lại 20 điểm GPS từ MongoDB: đối chiếu rõ **đường Kalman (xanh)** vs **Raw GPS (cam đứt nét)** vs **chấm đỏ Mock GPS**, biểu đồ telemetry lộ đỉnh **128 km/h**. Quay lại drawer khiếu nại xử lý **Đền bù EcoPoints** (`Idempotency-Key`, hạch toán cân bằng kép `DISPUTE_COMPENSATION`). |
| **8.4** | **Hệ thống Thông báo Hybrid & FCM-Ready (`V9`)**: Bấm mở **Chuông 🔔** trên Web Admin (`Hybrid • FCM Ready`, nút **Bật ngay** Chrome/macOS OS Popup) và mở **Chuông 🔔** trên Customer/Driver App. | Nhấn mạnh kiến trúc Adapter `FcmPushAdapter`: chạy hoàn toàn local không cần tài khoản Apple Developer \$99/năm nhưng sẵn sàng bảng `user_device_tokens` + 15 điểm kích hoạt nghiệp vụ để bật FCM Production ngay khi deploy. |
| **8.5** | **Chốt hạ Sẵn sàng Sản xuất**: Mở nhanh tab `/api/v1/actuator/prometheus` (hoặc nêu kết quả tổng hợp). | Tổng kết con số kiểm chứng thực tế: **`162/162` Backend tests PASS**, **`23/23` Web Admin routes**, **sổ cái 3 tiền tệ `Δ = 0.0000`**, **Redis Lua Rate Limiter**, **JMeter Stress Test Plan (1.000 tài xế / 500 khách hàng)** và **GitHub Actions CI 3 job song song**. |

---

## Phân bổ Thời gian: Bản 20 Phút vs Bản 10 Phút Rút gọn

| Cảnh | Sprint | Nội dung trọng tâm | Bản Đầy đủ (20 phút) | Bản Rút gọn Hội đồng (10 phút) |
| :---: | :---: | :--- | :---: | :---: |
| **1** | Sprint 1 | KYC Tài xế + Duyệt Admin + Thông báo + FaceID | 2.0 phút | 1.0 phút *(chỉ duyệt KYC & nêu FaceID)* |
| **2** | Sprint 2 | Biểu giá động + Dự toán CO₂ + Ghép cặp Pin EV | 3.0 phút | 1.5 phút *(đặt 1 chuyến hoàn chỉnh)* |
| **3** | Sprint 3 | Live Tracking 3 màn + Heatmap + Geofence 200m + Share PII | 3.0 phút | 1.5 phút *(Live Tracking + Geofence + Share)* |
| **4** | Sprint 4 | Giấy chứng nhận Xanh + Hệ số 618.70 + Xử phạt Gian lận | 2.5 phút | 1.0 phút *(Impact Receipt + Fraud Enforce)* |
| **5** | Sprint 5 | Ví Xanh 80/20 + Rút tiền AES-256 + `/finance` | 2.5 phút | 1.0 phút *(Thanh toán Ví + Duyệt rút tiền)* |
| **6** | Sprint 6 | PCC/Eco-Store + Kiểm toán Sổ cái 3 tiền tệ (`Δ=0`) | 2.5 phút | 1.0 phút *(Đổi quà + mở `/ledger-audit`)* |
| **7** | Sprint 7 | Dashboard ESG + Xuất CSV + Bảng xếp hạng ZSET | 2.0 phút | 1.0 phút *(Dashboard `/` + Xếp hạng Mobile)* |
| **8** | Sprint 8 | AI Copilot SSE + ML XAI + GPS Replay + Chuông 🔔 Hybrid | 3.5 phút | 2.0 phút *(Copilot + XAI + Replay 1-click)* |
| | | **TỔNG CỘNG** | **21 phút** | **10 phút** |

---

## Kịch bản Dự phòng Sự cố (Plan B tại Phòng Bảo vệ)

1. **Mất mạng Internet hoặc Google Gemini quá tải**:
   - **AI Copilot** vẫn hoạt động 100% nhờ `LocalCopilotFallbackService` (`local-live-analytics`), vẫn gọi trực tiếp 11 công cụ live PostgreSQL/Redis và vẽ biểu đồ Recharts bình thường trong `< 20ms`.
   - **Thông báo thời gian thực** chạy hoàn toàn local qua WebSocket STOMP + PostgreSQL (`HYBRID_STOMP_LOCAL`), không phụ thuộc Firebase/APNs ngoài Internet.
2. **Tài xế lỡ bị khóa ở Cảnh 4 cần chạy tiếp Cảnh 5**:
   - Tại `/fraud-monitor` bấm ngay **Mở khóa tài khoản** (`UNLOCK_ACCOUNT`) là tài xế đăng nhập lại ngay trong 3 giây.
3. **Không kịp chạy mô phỏng GPS trực tiếp cho Cảnh 8**:
   - Dùng trực tiếp chuyến mẫu đã seed sẵn: **Khiếu nại `DSP-S8-0001`** → **GPS Replay `/trips/66666666-1111-4444-8888-000000000002/replay`** và **Share Link `/track/demo-s8-live-in-trip-2026`** — tất cả có sẵn dữ liệu MongoDB & PostGIS thật.
