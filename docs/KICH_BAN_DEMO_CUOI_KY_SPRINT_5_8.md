# Kịch bản Demo Bảo vệ Cuối kỳ — Nền tảng Green Mobility (Sprint 5 → Sprint 8)

> **Phạm vi**: **Chỉ demo các phân hệ mới hoàn thiện sau Giữa kỳ (Sprint 5, 6, 7, 8)** — **KHÔNG lặp lại** các kịch bản đã báo cáo Giữa kỳ (đăng ký/duyệt KYC, FaceID, ghép cặp 3km & case bỏ qua/hủy/pin yếu, Live Tracking 3 màn hình & geofence 200m, giấy chứng nhận xanh & hệ số phát thải cơ bản, gian lận rule-based cơ bản, AI chat bản cơ bản).  
> **Dự án**: Nền tảng gọi xe điện tích hợp hệ thống đo lường, báo cáo và khuyến khích giảm phát thải carbon (**Green Mobility**)  
> **Sinh viên thực hiện**: Phạm Hà Anh Thư (`23521544`) & Nguyễn Minh Thiện (`23521484`) — **GVHD**: TS. Đỗ Thị Thanh Tuyền (UIT - ĐHQG TP.HCM)  
> **Thời lượng chuẩn**: **15 phút** (có bản rút gọn **10 phút** ở cuối tài liệu).

---

## 0. Chuẩn bị Trước Giờ Bảo vệ (2 phút)

### 0.1. Tài khoản Demo Chuẩn (Mật khẩu chung: `Admin@123456`)
| Vai trò | Số điện thoại | Mục đích sử dụng trong buổi Demo Cuối kỳ |
| :--- | :--- | :--- |
| **Admin (`ROLE_ADMIN`)** | `0900000001` | Thanh toán/Rút tiền, Sổ cái 3 tiền tệ, ESG CSV, Pricing, Disputes, GPS Replay, ML XAI, Agentic Copilot, Chuông 🔔 |
| **Customer (`ROLE_CUSTOMER`)** | `0901234567` | Ví Xanh, Quy đổi `PCC → VNĐ`, Eco-Store + Voucher trợ giá, Bảng xếp hạng & Huy hiệu, Khiếu nại, Chia sẻ Ẩn PII, Chuông 🔔 |
| **Driver (`ROLE_DRIVER`)** | `0987654321` | Thu nhập 80/20, Gửi yêu cầu rút tiền, Quy đổi 30% PCC, Driver Green Hub, Chuông 🔔 |

### 0.2. Lệnh Khởi động & Seed Dữ liệu Demo Cuối kỳ
```bash
docker compose up -d                                # PostgreSQL/PostGIS, Redis, MongoDB, RabbitMQ, MinIO
cd backend && mvn spring-boot:run                   # Backend :8080 (Flyway V1–V9)
cd frontend-admin && npm run dev                    # Web Admin :3000
python3 scripts/seed_sprint8_demo_data.py           # Seed idempotent Promo, Dispute, Replay Trace, ML XAI, Share Link
```

### 0.3. Câu Mở đầu Chuyển mạch từ Giữa kỳ sang Cuối kỳ (30 giây)
> *"Ở đợt Giữa kỳ (Sprint 1–4), nhóm đã hoàn thiện và demo lõi vận hành gọi xe điện, ghép cặp 3km, live tracking, geofence 200m, đo lường carbon và chống gian lận theo luật. Trong giai đoạn Cuối kỳ (Sprint 5–8), nhóm tập trung giải quyết 4 bài toán ở mức hệ thống thực tế: **(1) Tài chính & Sổ cái kép đa tiền tệ Zero-Sum**, **(2) Kinh tế khuyến khích xanh PCC/Eco-Store**, **(3) Báo cáo ESG Scope 3 & Gamification Redis**, và **(4) Trí tuệ vận hành AI/ML (Isolation Forest XAI, GPS Replay, Agentic Copilot SSE, Chia sẻ Ẩn PII & Thông báo Hybrid)**."*

---

## PHẦN 1 — SPRINT 5: Thanh toán Đa kênh, Ví Xanh & Rút tiền Tài xế Bảo mật AES-256 (2.5 phút)

**Điểm nhấn kỹ thuật**: Sổ cái kép bất biến (`Σ Debit = Σ Credit`, chống deadlock 200 luồng), 4 phương thức thanh toán, mã hóa STK ngân hàng AES-256-GCM.

| Bước | Màn hình & Thao tác | Kết quả trực tiếp & Ý chính thuyết minh |
| :---: | :--- | :--- |
| **1.1** | **Customer App** → mở tab **Ví & Carbon** (chọn mục **Biến động VNĐ**). | Trình bày Ví Xanh (`GREEN_WALLET`) cùng 4 phương thức thanh toán đã tích hợp: **Ví Xanh** (chia nguyên tử **80% Tài xế / 20% Sàn**), **Tiền mặt** (`DRIVER_CASH_DEBT`, trần nợ `500.000đ`), **VNPay** & **MoMo** (ký HMAC hằng thời gian + Webhook IPN idempotent + Deep link `greenmobility://payment/result`). |
| **1.2** | **Driver App** → mở tab **Thu nhập** → xem thống kê Hôm nay / Tuần / Tháng → bấm **Rút tiền** về ngân hàng. | Hệ thống tự động **phong tỏa số dư** sang tài khoản ký quỹ (`DRIVER_PAYOUT_CLEARING`), mã hóa STK bằng **AES-256-GCM** (DB không lưu plaintext) và bắn thông báo `NEW_WITHDRAWAL_REQUEST` tới Admin. |
| **1.3** | **Web Admin** → bấm Chuông 🔔 (hoặc mở `/withdrawals`) → chỉ vào STK che 4 số cuối (`•••• 8888`) → bấm **Phê duyệt** (nhập mã tham chiếu `VCB-REF-2026`). | **Driver App** ngay lập tức trượt banner `WITHDRAWAL_APPROVED`. *(Nêu thêm: nếu bấm Từ chối, sổ cái tự động hoàn trả quỹ phong tỏa về ví tài xế).* |
| **1.4** | **Web Admin** → lướt nhanh `/payments` và `/finance`. | Cho Hội đồng thấy 4 KPI tài chính (GMV, Doanh thu sàn 20%), truy vết chi tiết bút toán kép của 1 giao dịch, biểu đồ dòng tiền 7 ngày và đối soát tài chính từ SQL thật (không mock). |

---

## PHẦN 2 — SPRINT 6: Kinh tế Khuyến khích Xanh (PCC, Eco-Store) & Kiểm toán Sổ cái 3 Tiền tệ (3 phút)

**Điểm nhấn kỹ thuật**: Biến $\text{CO}_2$ thực tế thành tài sản số có kiểm toán; Join-Barrier Idempotent; Voucher trợ giá không làm thiệt tài xế; Zero-Sum trên cả `VND`, `PCC`, `ECO_POINT`.

| Bước | Màn hình & Thao tác | Kết quả trực tiếp & Ý chính thuyết minh |
| :---: | :--- | :--- |
| **2.1** | **Customer App** → tab **Ví & Carbon** → chuyển sang **Sổ cái PCC & Điểm Xanh** → bấm **Quy đổi `PCC → VNĐ`**. | Giải thích **Join-Barrier Idempotent**: chỉ giải ngân thưởng khi đồng thời đủ `carbon_ready = true` VÀ `payment_ready = true` và không có `FraudAlert` (nếu có sẽ giữ ở `HELD_FOR_FRAUD`), chia **70% Khách hàng / 30% Tài xế**. Quy đổi tỷ giá `500 đ/PCC`, có **trần `100.0000 PCC/tháng`** khóa `FOR UPDATE` chống race condition. |
| **2.2** | **Customer App** → mở tab **Eco-Store** → đổi 1 **Voucher di chuyển xanh** hoặc **Đóng góp trồng cây** → xem mục **Ưu đãi của tôi**. | Giải thích `decrementStockAtomic` chống oversell dưới tải 200 luồng. Khi khách áp voucher đặt xe, **tài xế vẫn nhận đủ 80% trên cước gốc (`fare_amount`)**, còn nền tảng tự hạch toán trợ giá từ tài khoản **`SYS:PROMO_EXPENSE:VND`** (`VOUCHER_SUBSIDY`, chạy được cả cuốc `CASH` và cuốc giảm 100%). |
| **2.3** | **Driver App** → mở tab **Carbon**. | Cho thấy tài xế cũng được hưởng **30% lượng PCC** từ các chuyến xe điện và có thể quy đổi trực tiếp sang `DRIVER_EARNINGS`. |
| **2.4** | **Web Admin** → mở `/incentives/catalog` (cấu hình live tỷ lệ 70/30, tỷ giá, trần tháng) → chuyển sang **`/incentives/ledger-audit`**. | **Điểm nhấn chốt hạ Sprint 6**: Chỉ thẳng 3 thẻ bất biến Zero-Sum — **`VND = 0.0000`**, **`PCC = 0.0000`**, **`ECO_POINT = 0.0000`**, `isBalanced = true` (bảo vệ bằng DB triggers `trg_ledger_immutable` & `trg_check_tx_single_currency`). Giới thiệu nhanh nút **Circuit-Breaker** (đóng băng khẩn cấp `409`), duyệt `HELD_FOR_FRAUD`, **Đảo bút toán `ADMIN_REVERSAL`** (`Idempotency-Key`), **Outbox Re-drive** và phân quyền **RBAC 3 vai trò** (`ADMIN`/`FINANCE` vs `OPERATOR` chỉ xem). |

---

## PHẦN 3 — SPRINT 7: Dashboard ESG Scope 3, Xuất CSV & Gamification Redis ZSET (2.5 phút)

**Điểm nhấn kỹ thuật**: Báo cáo kiểm kê chuẩn doanh nghiệp theo CV 11232/BNNMT-BĐKH (`618.70 gCO₂/kWh`) và Gamification thời gian thực $O(\log N)$ bằng Redis Sorted Sets.

| Bước | Màn hình & Thao tác | Kết quả trực tiếp & Ý chính thuyết minh |
| :---: | :--- | :--- |
| **3.1** | **Web Admin** → mở Trang chủ **`/`** (chọn bộ lọc `Toàn thời gian`). | 100% số liệu live từ PostgreSQL + Redis GEO: 5 thẻ KPI (Tổng $\text{CO}_2$, Ngày cây xanh / Giờ đèn LED 10W, Tỷ lệ ghép cuốc, Đội xe online), **AreaChart đối chiếu Baseline Xe xăng vs Phát thải EV**, **PieChart 3 dòng xe điện** và **BarChart phân bố theo Quận TP.HCM**. |
| **3.2** | **Web Admin** → mở **`/reports`** → bấm nút **Xuất ESG CSV** → lướt bảng Top 20 & lưới 11 Huy hiệu. | Tải ngay file **CSV ESG Scope 3 (UTF-8 BOM)** mở trực tiếp bằng Excel không lỗi font tiếng Việt — sẵn sàng phục vụ kiểm kê phát thải doanh nghiệp/đô thị. |
| **3.3** | **Customer App** → mở tab **Xếp hạng** (Podium Top 3, tab *Huy hiệu & Chuỗi*) và bấm thẻ **Báo cáo Tác động Xanh ESG** ở Trang chủ. | Trình bày kiến trúc **RabbitMQ (`q.incentive.events`) → Redis Sorted Sets (`ZINCRBY`/`ZREVRANK`)** tự động warmup từ PostgreSQL, tính chính xác khoảng cách lên hạng (`nextRankGapGrams`), **5 cấp Green Tier**, **Chuỗi ngày Xanh 🔥** (xử lý an toàn đa luồng `INSERT ON CONFLICT + SELECT FOR UPDATE`) và **11 Huy hiệu**. |
| **3.4** | **Driver App** → tab **Carbon** → mở **Driver Green Hub**. | Cho thấy tài xế cũng có Báo cáo ESG riêng, bảng **Top Tài xế Xanh** và huy hiệu dành riêng cho tài xế (`Tài xế Tiên phong Xanh`). |

---

## PHẦN 4 — SPRINT 8 (1/3): Định giá Động, Khuyến mãi Chống Cộng dồn, Khiếu nại & GPS Replay (2.5 phút)

**Điểm nhấn kỹ thuật**: Phiên bản hóa bảng giá + audit reason, xử lý tranh chấp 1-click đối chiếu vệt GPS MongoDB (Kalman vs Raw vs Mock).

| Bước | Màn hình & Thao tác | Kết quả trực tiếp & Ý chính thuyết minh |
| :---: | :--- | :--- |
| **4.1** | **Web Admin** → mở **`/pricing`** (xem cả 2 tab **Biểu giá Xe điện** và **Chiến dịch Khuyến mãi**). | Hiển thị 3 biểu giá active có cache 60s + bảng lịch sử phiên bản (`changeReason`) và 3 chiến dịch khuyến mãi live (`GREENNEW20`, `UIT2026`, `CARPOOL50K`) có khóa bi quan quota và **chặn cộng dồn với Voucher Eco-Store (`400 PROMO_CANNOT_STACK`)**. |
| **4.2** | **Web Admin** → mở **`/disputes`** → chọn khiếu nại **`DSP-S8-0001`** (`GM-S6-DEMO02`, `OVERCHARGE`). | Chỉ ra hệ thống tự động gom các cảnh báo gian lận gắn với chuyến đi đó (`RULE_ENGINE` + `ISOLATION_FOREST`) và cho phép khách theo dõi khiếu nại trên Mobile (`MyDisputesScreen`, chống IDOR & chống trùng `uq_active_dispute_trip_reporter`). |
| **4.3** | Trong drawer khiếu nại → bấm **1-click `Mở GPS Replay đối chiếu`** (`/trips/66666666-1111-4444-8888-000000000002/replay`) → bấm **Play (`2x / 5x`)**. | Tua lại trực quan **20 điểm GPS từ MongoDB**: đối chiếu đường **Kalman (xanh liền nét)** vs **Raw GPS (cam đứt nét)** vs **chấm đỏ Mock GPS**, đồng bộ biểu đồ `ComposedChart` tốc độ & pin làm lộ rõ đỉnh **128 km/h**. |
| **4.4** | Quay lại `/disputes` → chọn giải quyết **Đền bù EcoPoints** (hoặc **Hoàn tiền**). | Bắt buộc có `Idempotency-Key`, hạch toán cân bằng kép `DISPUTE_COMPENSATION` (không làm lệch sổ cái $\Delta = 0$) và đẩy thông báo tức thời tới khách hàng. |

---

## PHẦN 5 — SPRINT 8 (2/3): Nâng cấp Gian lận ML (Isolation Forest + XAI), Bản đồ Nhiệt Carbon & Chia sẻ Ẩn PII (2.5 phút)

**Điểm nhấn kỹ thuật**: Tách bạch rõ với phần gian lận rule-based giữa kỳ — tập trung vào mô hình học máy **Pure-Java Isolation Forest + XAI minh bạch**, **PostGIS Heatmap** và **Chia sẻ công khai ẩn PII**.

| Bước | Màn hình & Thao tác | Kết quả trực tiếp & Ý chính thuyết minh |
| :---: | :--- | :--- |
| **5.1** | **Web Admin** → mở **`/fraud-monitor`** → chỉ vào thẻ mô hình **Isolation Forest** (`iforest-20261228-9821`) → bấm **Xem bằng chứng XAI** trên cảnh báo `ML_ANOMALY_DETECTED` (`84.2%`). | Nhấn mạnh khác biệt so với Giữa kỳ: thay vì chỉ dựa vào ngưỡng cứng, Sprint 8 tích hợp **Pure-Java Isolation Forest** ($T=100$ cây, $\psi=256$, huấn luyện 240 mẫu trong `25 ms`, consumer bất đồng bộ `q.trip.completed.fraud`, có nút *Huấn luyện lại ML* & CircuitBreaker tới Python sidecar). Modal hiển thị **8 đặc trưng XAI cộng đúng `100.0%`** (`mock_provider_flag 42.5%`, `max_accel_ms2 21.0%`, `distance_ratio_to_osrm 14.5%`...) cùng luật phát hiện thông đồng **`CARBON_FARMING`** & **`WALLET_ANOMALY`**. |
| **5.2** | **Web Admin** → mở `/trips/live-tracking` → bật nút **`Heatmap CO₂`**. | Hiển thị lớp **`Heatmap CO₂: 8 cụm`** gom cụm trực tiếp bằng **PostGIS `ST_SnapToGrid(pickup_geom, 0.005)`** xuất GeoJSON. |
| **5.3** | Mở tab trình duyệt ẩn danh (chưa đăng nhập) → truy cập **`http://localhost:3000/track/demo-s8-live-in-trip-2026`**. | Chế độ mobile-first công khai bằng token 256-bit `SecureRandom`: hiển thị chuyến `IN_TRIP`, ETA, $\text{CO}_2$ dự kiến và badge **`Đã ẩn PII`** (tên tài xế `Nam L.`, biển số `51K-***22`). *(Mở thêm link hết hạn để chứng minh tự động khóa sau 60 phút hoàn thành chuyến trả `410 SHARE_LINK_EXPIRED`)*. |

---

## PHẦN 6 — SPRINT 8 (3/3): Nâng cấp Agentic Copilot (SSE + Inline Charts), Thông báo Hybrid (`V9`) & Sẵn sàng Sản xuất (2 phút)

**Điểm nhấn kỹ thuật**: Nâng cấp Copilot lên kiến trúc Agentic Function Calling chống ảo giác; Thông báo thời gian thực đa nền tảng; Hardening & Kiểm thử tự động toàn hệ thống.

| Bước | Màn hình & Thao tác | Kết quả trực tiếp & Ý chính thuyết minh |
| :---: | :--- | :--- |
| **6.1** | **Web Admin** → bấm nút nổi **AI Copilot** (hoặc mở `/ai-copilot`) → gõ *"Thống kê CO₂ cắt giảm theo quận TP.HCM"* hoặc *"Kiểm toán sổ cái 3 tiền tệ"*. | Nhấn mạnh **điểm nâng cấp so với Giữa kỳ**: sử dụng **Function Calling với 11 công cụ chỉ đọc (whitelist)** (tuyệt đối không sinh raw SQL chống SQL Injection/Hallucination), streaming **SSE** hiển thị rõ `tool_start → tool_result (3–13 ms)` và **vẽ biểu đồ Recharts ngay trong bong bóng chat**, lưu lịch sử phiên và tự fallback `local-live-analytics` khi hết quota Gemini. |
| **6.2** | Mở **Chuông 🔔** trên **Web Admin** (`Hybrid • FCM Ready`, nút **Bật ngay** Chrome/macOS OS Popup) và mở **Chuông 🔔** trên **Customer App & Driver App**. | Trình bày **Hệ thống Thông báo Hybrid & FCM-Ready (`V9`, 15 event hooks trên 7 service)**: dùng **Adapter Pattern (`FcmPushAdapter`)** + WebSocket STOMP + `IosPushNotificationBanner` nên chạy thực tế 100% local không cần Apple Developer \$99/năm, nhưng đã có sẵn bảng `user_device_tokens` để cắm chạy FCM ngay khi lên Production. |
| **6.3** | Mở nhanh `http://localhost:8080/api/v1/actuator/prometheus` (hoặc chiếu slide tổng kết kiểm thử). | Chốt các con số bảo chứng chất lượng sản phẩm: **Redis Lua Sliding-Window Rate Limiter**, **Prometheus Metrics**, **`162/162` Backend tests PASS** (`150` unit + `12` Docker integration), **`23/23` Web Admin routes**, **Sổ cái 3 tiền tệ `Δ = 0.0000`**, **Apache JMeter Stress Test Plan (`1.000 tài xế / 500 khách`)** và **GitHub Actions CI 3 job song song**. |

---

## Bảng Tóm tắt Phân bổ Thời gian (Bản 15 Phút Chuẩn vs Bản 10 Phút Nhanh)

| Phần | Sprint | Hạng mục Demo MỚI sau Giữa kỳ | Bản 15 phút | Bản 10 phút |
| :---: | :---: | :--- | :---: | :---: |
| **0** | — | Mở đầu kết nối Giữa kỳ → Cuối kỳ | 0.5 phút | 0.5 phút |
| **1** | Sprint 5 | Ví Xanh 80/20 + Rút tiền tài xế AES-256 + `/payments`, `/finance` | 2.5 phút | 1.5 phút |
| **2** | Sprint 6 | Quy đổi `PCC → VNĐ`, Eco-Store trợ giá + **`/incentives/ledger-audit` (`Δ=0`)** | 3.0 phút | 2.0 phút |
| **3** | Sprint 7 | Dashboard ESG Live `/`, Xuất CSV `/reports` + Bảng xếp hạng Redis ZSET | 2.5 phút | 1.5 phút |
| **4** | Sprint 8 | `/pricing` + `/disputes` → **1-click GPS Replay (`128 km/h`)** | 2.5 phút | 1.5 phút |
| **5** | Sprint 8 | **ML Isolation Forest + XAI 8 đặc trưng** + **Heatmap PostGIS** + **Share Ẩn PII** | 2.5 phút | 1.5 phút |
| **6** | Sprint 8 | **Agentic Copilot SSE + Chart** + **Chuông 🔔 Hybrid (`V9`)** + **Metrics/CI** | 2.0 phút | 1.5 phút |
| | | **TỔNG CỘNG** | **15.5 phút** | **10.0 phút** |

---

## Mẹo Trình bày Ăn điểm Trước Hội đồng

1. **Tập trung 3 "khoảnh khắc wow" không thể bỏ qua**:
   - **`/incentives/ledger-audit`**: 3 sổ cái `VND / PCC / ECO_POINT` đều cân bằng tuyệt đối **`Δ = 0.0000`** kèm nút Circuit-Breaker.
   - **`/disputes` → 1-click GPS Replay + Modal XAI Isolation Forest**: Hội đồng nhìn thấy trực tiếp AI giải thích *vì sao gian lận* (8 thanh XAI cộng 100%) và tua lại bằng chứng GPS thực tế trên bản đồ.
   - **Link công khai `/track/demo-s8-live-in-trip-2026` & Agentic Copilot vẽ biểu đồ trực tiếp**: thể hiện rõ độ chín về bảo mật PII và kiến trúc AI chống Hallucination.
2. **Nếu Hội đồng hỏi sâu phần giữa kỳ** (ví dụ: *"Hệ số 618.70 lấy ở đâu?"* hay *"Ghép cặp thế nào?"*): chỉ cần trả lời ngắn gọn trong 20 giây theo bộ câu hỏi phản biện đã chuẩn bị ở `docs/BO_CAU_HOI_PHAN_BIEN_BCGK_KLTN.md`, rồi quay ngay về luồng demo Cuối kỳ.
