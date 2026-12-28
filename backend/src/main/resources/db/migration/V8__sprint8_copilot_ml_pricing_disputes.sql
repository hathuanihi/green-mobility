-- ==============================================================================
-- Migration V8: Sprint 8 - AI Copilot, ML Isolation Forest Fraud Detection,
-- Dynamic Pricing & Promo Campaigns, Trip Disputes, Live Trip Sharing
-- ==============================================================================

-- 1. Bảng Cấu hình Giá cước Động có Phiên bản (fare_configs)
CREATE TABLE IF NOT EXISTS fare_configs (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    vehicle_type VARCHAR(30) NOT NULL,                 -- ELECTRIC_MOTORBIKE, ELECTRIC_CAR_4SEAT, ELECTRIC_CAR_7SEAT
    base_fare_vnd NUMERIC(12, 0) NOT NULL CHECK (base_fare_vnd >= 0),
    base_distance_km NUMERIC(6, 2) NOT NULL DEFAULT 2.00 CHECK (base_distance_km >= 0),
    rate_per_km_vnd NUMERIC(12, 0) NOT NULL CHECK (rate_per_km_vnd >= 0),
    rate_per_minute_vnd NUMERIC(12, 0) NOT NULL DEFAULT 0 CHECK (rate_per_minute_vnd >= 0),
    night_surcharge_vnd NUMERIC(12, 0) NOT NULL DEFAULT 0 CHECK (night_surcharge_vnd >= 0),
    night_start_hour INT NOT NULL DEFAULT 22 CHECK (night_start_hour BETWEEN 0 AND 23),
    night_end_hour INT NOT NULL DEFAULT 6 CHECK (night_end_hour BETWEEN 0 AND 23),
    peak_multiplier NUMERIC(4, 2) NOT NULL DEFAULT 1.00 CHECK (peak_multiplier BETWEEN 1.00 AND 3.00),
    peak_windows_json JSONB NOT NULL DEFAULT '[{"startHour":7,"endHour":9},{"startHour":17,"endHour":19}]'::jsonb,
    min_fare_vnd NUMERIC(12, 0) NOT NULL DEFAULT 0 CHECK (min_fare_vnd >= 0),
    cancel_fee_vnd NUMERIC(12, 0) NOT NULL DEFAULT 0 CHECK (cancel_fee_vnd >= 0),
    effective_from TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    effective_to TIMESTAMP WITH TIME ZONE,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    change_reason TEXT NOT NULL,
    created_by UUID REFERENCES users(id),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Đảm bảo mỗi vehicle_type chỉ có tối đa 1 cấu hình active tại một thời điểm
CREATE UNIQUE INDEX IF NOT EXISTS uq_fare_configs_active_vehicle
    ON fare_configs(vehicle_type) WHERE is_active = TRUE;
CREATE INDEX IF NOT EXISTS idx_fare_configs_history
    ON fare_configs(vehicle_type, effective_from DESC);

-- Seed mặc định khớp 100% hằng số hiện tại trong FareCalculationService.java
INSERT INTO fare_configs (
    id, vehicle_type, base_fare_vnd, base_distance_km, rate_per_km_vnd,
    rate_per_minute_vnd, night_surcharge_vnd, peak_multiplier, min_fare_vnd,
    cancel_fee_vnd, is_active, change_reason
) VALUES
    ('f8000001-1111-4444-8888-000000000001', 'ELECTRIC_MOTORBIKE', 12000, 2.00, 4500, 0, 5000, 1.00, 12000, 5000, TRUE, 'Khởi tạo biểu giá chuẩn mặc định từ Sprint 2 (E-Bike)'),
    ('f8000002-1111-4444-8888-000000000002', 'ELECTRIC_CAR_4SEAT', 20000, 2.00, 12000, 0, 15000, 1.00, 20000, 10000, TRUE, 'Khởi tạo biểu giá chuẩn mặc định từ Sprint 2 (E-Car 4S)'),
    ('f8000003-1111-4444-8888-000000000003', 'ELECTRIC_CAR_7SEAT', 25000, 2.00, 14500, 0, 20000, 1.00, 25000, 15000, TRUE, 'Khởi tạo biểu giá chuẩn mặc định từ Sprint 2 (E-Car 7S)')
ON CONFLICT (id) DO NOTHING;

-- 2. Bảng Chiến dịch Khuyến mãi Nền tảng (promo_campaigns & promo_usages)
CREATE TABLE IF NOT EXISTS promo_campaigns (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    code VARCHAR(40) UNIQUE NOT NULL,
    title VARCHAR(150) NOT NULL,
    description TEXT,
    discount_type VARCHAR(20) NOT NULL CHECK (discount_type IN ('PERCENT', 'FIXED_VND')),
    discount_value NUMERIC(12, 2) NOT NULL CHECK (discount_value > 0),
    max_discount_vnd NUMERIC(12, 0),
    min_fare_vnd NUMERIC(12, 0) NOT NULL DEFAULT 0 CHECK (min_fare_vnd >= 0),
    applicable_vehicle_types JSONB NOT NULL DEFAULT '["ELECTRIC_MOTORBIKE","ELECTRIC_CAR_4SEAT","ELECTRIC_CAR_7SEAT"]'::jsonb,
    max_total_uses INT NOT NULL CHECK (max_total_uses > 0),
    used_count INT NOT NULL DEFAULT 0 CHECK (used_count >= 0 AND used_count <= max_total_uses),
    max_uses_per_user INT NOT NULL DEFAULT 1 CHECK (max_uses_per_user > 0),
    starts_at TIMESTAMP WITH TIME ZONE NOT NULL,
    ends_at TIMESTAMP WITH TIME ZONE NOT NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by UUID REFERENCES users(id),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_promo_date_range CHECK (ends_at > starts_at)
);

CREATE TABLE IF NOT EXISTS promo_usages (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    campaign_id UUID NOT NULL REFERENCES promo_campaigns(id),
    user_id UUID NOT NULL REFERENCES users(id),
    trip_id UUID NOT NULL REFERENCES trips(id) ON DELETE CASCADE,
    discount_vnd NUMERIC(12, 0) NOT NULL CHECK (discount_vnd >= 0),
    status VARCHAR(20) NOT NULL DEFAULT 'RESERVED' CHECK (status IN ('RESERVED', 'USED', 'RELEASED')),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_promo_usage_trip UNIQUE (trip_id)
);

CREATE INDEX IF NOT EXISTS idx_promo_usages_campaign_user
    ON promo_usages(campaign_id, user_id) WHERE status IN ('RESERVED', 'USED');

-- Mở rộng bảng trips (additive) để lưu vết mã khuyến mãi nền tảng
ALTER TABLE trips
    ADD COLUMN IF NOT EXISTS promo_campaign_id UUID REFERENCES promo_campaigns(id),
    ADD COLUMN IF NOT EXISTS promo_code VARCHAR(40);

-- 3. Bảng Khiếu nại & Tranh chấp Chuyến đi (trip_disputes)
CREATE TABLE IF NOT EXISTS trip_disputes (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    dispute_code VARCHAR(32) UNIQUE NOT NULL,          -- VD: DSP-20261215-001
    trip_id UUID NOT NULL REFERENCES trips(id) ON DELETE CASCADE,
    reporter_id UUID NOT NULL REFERENCES users(id),
    reporter_role VARCHAR(20) NOT NULL CHECK (reporter_role IN ('CUSTOMER', 'DRIVER')),
    category VARCHAR(40) NOT NULL CHECK (category IN (
        'OVERCHARGE', 'LONG_ROUTE', 'DRIVER_BEHAVIOR', 'LOST_ITEM',
        'PAYMENT_ISSUE', 'SAFETY', 'CARBON_MISMATCH', 'OTHER'
    )),
    description TEXT NOT NULL,
    evidence_urls JSONB NOT NULL DEFAULT '[]'::jsonb,
    status VARCHAR(30) NOT NULL DEFAULT 'OPEN' CHECK (status IN (
        'OPEN', 'INVESTIGATING', 'RESOLVED_REFUNDED',
        'RESOLVED_COMPENSATED', 'RESOLVED_NO_ACTION', 'REJECTED'
    )),
    priority VARCHAR(20) NOT NULL DEFAULT 'MEDIUM' CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH', 'URGENT')),
    assigned_admin_id UUID REFERENCES users(id),
    resolution_action VARCHAR(40),
    resolution_note TEXT,
    refund_amount_vnd NUMERIC(12, 0) NOT NULL DEFAULT 0,
    compensation_eco_points INT NOT NULL DEFAULT 0,
    refund_payment_id UUID,
    compensation_ledger_tx_id UUID,
    resolved_by UUID REFERENCES users(id),
    resolved_at TIMESTAMP WITH TIME ZONE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Chặn mở trùng 2 khiếu nại chưa đóng bởi cùng 1 người trên cùng 1 chuyến
CREATE UNIQUE INDEX IF NOT EXISTS uq_active_dispute_trip_reporter
    ON trip_disputes(trip_id, reporter_id) WHERE status IN ('OPEN', 'INVESTIGATING');
CREATE INDEX IF NOT EXISTS idx_disputes_status_priority
    ON trip_disputes(status, priority, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_disputes_reporter
    ON trip_disputes(reporter_id, created_at DESC);

-- 4. Bảng Liên kết Chia sẻ Hành trình Trực tiếp (trip_share_links)
CREATE TABLE IF NOT EXISTS trip_share_links (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    trip_id UUID NOT NULL REFERENCES trips(id) ON DELETE CASCADE,
    created_by UUID NOT NULL REFERENCES users(id),
    share_token VARCHAR(64) UNIQUE NOT NULL,           -- 256-bit SecureRandom Base64URL
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    revoked_at TIMESTAMP WITH TIME ZONE,
    access_count INT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_trip_share_trip_active
    ON trip_share_links(trip_id) WHERE revoked_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_trip_share_expires
    ON trip_share_links(expires_at) WHERE revoked_at IS NULL;

-- 5. Mở rộng fraud_alerts cho Machine Learning Isolation Forest & XAI
ALTER TABLE fraud_alerts
    ADD COLUMN IF NOT EXISTS detection_source VARCHAR(30) NOT NULL DEFAULT 'RULE_ENGINE',
    ADD COLUMN IF NOT EXISTS ml_anomaly_score NUMERIC(6, 4),
    ADD COLUMN IF NOT EXISTS feature_contributions JSONB,
    ADD COLUMN IF NOT EXISTS model_version VARCHAR(40);

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_fraud_detection_source'
    ) THEN
        ALTER TABLE fraud_alerts
            ADD CONSTRAINT chk_fraud_detection_source
            CHECK (detection_source IN ('RULE_ENGINE', 'ISOLATION_FOREST', 'HYBRID'));
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_fraud_alerts_trip_created
    ON fraud_alerts(trip_id, created_at DESC);

-- 6. Bảng Lịch sử Mô hình Isolation Forest (ml_fraud_models)
CREATE TABLE IF NOT EXISTS ml_fraud_models (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    model_version VARCHAR(40) UNIQUE NOT NULL,         -- VD: iforest-20261215-v1
    algorithm VARCHAR(40) NOT NULL DEFAULT 'ISOLATION_FOREST_JAVA',
    num_trees INT NOT NULL DEFAULT 100,
    subsample_size INT NOT NULL DEFAULT 256,
    training_sample_count INT NOT NULL,
    contamination_threshold NUMERIC(5, 4) NOT NULL DEFAULT 0.6500,
    feature_names JSONB NOT NULL,
    metrics_json JSONB NOT NULL,
    is_active BOOLEAN NOT NULL DEFAULT FALSE,
    trained_by UUID REFERENCES users(id),
    trained_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_ml_fraud_models_active
    ON ml_fraud_models(is_active) WHERE is_active = TRUE;

-- 7. Bảng Phiên Hội thoại AI Copilot (copilot_sessions & copilot_messages)
CREATE TABLE IF NOT EXISTS copilot_sessions (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    admin_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    title VARCHAR(160) NOT NULL DEFAULT 'Phiên phân tích mới',
    last_message_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_copilot_sessions_admin
    ON copilot_sessions(admin_id, last_message_at DESC);

CREATE TABLE IF NOT EXISTS copilot_messages (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    session_id UUID NOT NULL REFERENCES copilot_sessions(id) ON DELETE CASCADE,
    role VARCHAR(16) NOT NULL CHECK (role IN ('USER', 'ASSISTANT')),
    content TEXT NOT NULL,
    model_used VARCHAR(60),
    tool_calls_json JSONB,
    chart_payload_json JSONB,
    grounded_live_data BOOLEAN NOT NULL DEFAULT TRUE,
    latency_ms INT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_copilot_messages_session
    ON copilot_messages(session_id, created_at ASC);
