-- ==============================================================================
-- Migration V7: Sprint 7 - Gamification (Eco Badges, Green Streaks, Leaderboard)
-- and Analytics Indexes for Personal & Executive ESG Reports
-- ==============================================================================

-- 1. Bảng Danh mục Huy hiệu Sống xanh (Eco Badges)
CREATE TABLE IF NOT EXISTS eco_badges (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    code VARCHAR(50) UNIQUE NOT NULL,
    name VARCHAR(120) NOT NULL,
    description TEXT NOT NULL,
    icon_key VARCHAR(60) NOT NULL,
    category VARCHAR(40) NOT NULL,           -- TRIPS, CO2, DISTANCE, STREAK, REDEMPTION
    target_role VARCHAR(30) NOT NULL DEFAULT 'ALL', -- ALL, CUSTOMER, DRIVER
    metric_type VARCHAR(40) NOT NULL,        -- TOTAL_TRIPS, TOTAL_CO2_GRAMS, TOTAL_DISTANCE_KM, STREAK_DAYS, TREE_REDEMPTIONS
    threshold_value NUMERIC(14, 2) NOT NULL,
    tier VARCHAR(30) NOT NULL DEFAULT 'BRONZE', -- BRONZE, SILVER, GOLD, PLATINUM
    display_order INT NOT NULL DEFAULT 0,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 2. Bảng Huy hiệu Người dùng đã mở khóa
CREATE TABLE IF NOT EXISTS user_badges (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    badge_id UUID NOT NULL REFERENCES eco_badges(id) ON DELETE CASCADE,
    unlocked_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    progress_value NUMERIC(14, 2) NOT NULL DEFAULT 0.00,
    notified BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT uq_user_badge UNIQUE (user_id, badge_id)
);

CREATE INDEX IF NOT EXISTS idx_user_badges_user ON user_badges(user_id, unlocked_at DESC);
CREATE INDEX IF NOT EXISTS idx_user_badges_badge ON user_badges(badge_id);

-- 3. Bảng Chuỗi ngày sống xanh (Green Streaks)
CREATE TABLE IF NOT EXISTS user_green_streaks (
    user_id UUID PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    current_streak_days INT NOT NULL DEFAULT 0,
    longest_streak_days INT NOT NULL DEFAULT 0,
    last_green_trip_date DATE,
    total_active_days INT NOT NULL DEFAULT 0,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 4. Chỉ mục tối ưu truy vấn Aggregation Báo cáo ESG & Bảng xếp hạng
CREATE INDEX IF NOT EXISTS idx_trips_status_completed_at ON trips(status, completed_at DESC);
CREATE INDEX IF NOT EXISTS idx_trips_driver_status_completed ON trips(driver_id, status, completed_at DESC);
CREATE INDEX IF NOT EXISTS idx_trips_customer_status_completed ON trips(customer_id, status, completed_at DESC);
CREATE INDEX IF NOT EXISTS idx_trip_impact_receipts_created_at ON trip_impact_receipts(created_at DESC);

-- 5. Seed Danh mục Huy hiệu Thành tựu Mặc định (Idempotent)
INSERT INTO eco_badges (
    code, name, description, icon_key, category, target_role, metric_type, threshold_value, tier, display_order, is_active
) VALUES
    ('ECO_SEEDLING', 'Eco Seedling', 'Hoàn thành chuyến xe điện xanh đầu tiên cùng Green Mobility.', 'eco_seedling', 'TRIPS', 'ALL', 'TOTAL_TRIPS', 1.00, 'BRONZE', 1, TRUE),
    ('CARBON_SAVER_1KG', 'Người Gieo Mầm CO2', 'Cắt giảm tích lũy ít nhất 1 kg CO2 so với phương tiện xăng.', 'carbon_leaf', 'CO2', 'ALL', 'TOTAL_CO2_GRAMS', 1000.00, 'BRONZE', 2, TRUE),
    ('GREEN_STREAK_3D', 'Khởi động Sống xanh', 'Duy trì chuỗi 3 ngày liên tiếp di chuyển bằng phương tiện điện.', 'streak_fire', 'STREAK', 'ALL', 'STREAK_DAYS', 3.00, 'BRONZE', 3, TRUE),
    ('GREEN_COMMUTER_10', 'Hành khách Xanh', 'Hoàn thành 10 chuyến xe điện giảm phát thải thành công.', 'green_commuter', 'TRIPS', 'ALL', 'TOTAL_TRIPS', 10.00, 'SILVER', 4, TRUE),
    ('CARBON_CRUSHER_10KG', 'Carbon Crusher', 'Cắt giảm tích lũy ít nhất 10 kg CO2 ra khí quyển.', 'carbon_crusher', 'CO2', 'ALL', 'TOTAL_CO2_GRAMS', 10000.00, 'SILVER', 5, TRUE),
    ('GREEN_STREAK_7D', 'Thói quen Xanh 7 ngày', 'Duy trì chuỗi 7 ngày liên tiếp di chuyển xanh không gián đoạn.', 'streak_crown', 'STREAK', 'ALL', 'STREAK_DAYS', 7.00, 'GOLD', 6, TRUE),
    ('NET_ZERO_PIONEER_100KM', 'Net Zero Pioneer', 'Chinh phục tổng quãng đường trên 100 km bằng xe điện.', 'net_zero_pioneer', 'DISTANCE', 'ALL', 'TOTAL_DISTANCE_KM', 100.00, 'GOLD', 7, TRUE),
    ('TREE_GUARDIAN', 'Người Trồng Rừng', 'Quy đổi điểm xanh đóng góp ít nhất 1 cây xanh trên Eco-Store.', 'tree_guardian', 'REDEMPTION', 'CUSTOMER', 'TREE_REDEMPTIONS', 1.00, 'GOLD', 8, TRUE),
    ('EV_DRIVER_HERO', 'Tài xế Tiên phong Xanh', 'Hoàn thành 20 chuyến xe điện an toàn cho cộng đồng.', 'ev_driver_hero', 'TRIPS', 'DRIVER', 'TOTAL_TRIPS', 20.00, 'GOLD', 9, TRUE),
    ('ECO_CHAMPION_50', 'Chiến binh Xanh', 'Hoàn thành 50 chuyến di chuyển thuần điện cùng hệ thống.', 'eco_champion', 'TRIPS', 'ALL', 'TOTAL_TRIPS', 50.00, 'GOLD', 10, TRUE),
    ('CARBON_MASTER_50KG', 'Bậc thầy Net Zero', 'Cắt giảm tích lũy từ 50 kg CO2 trở lên — đóng góp lớn cho mục tiêu Net Zero 2050.', 'carbon_master', 'CO2', 'ALL', 'TOTAL_CO2_GRAMS', 50000.00, 'PLATINUM', 11, TRUE)
ON CONFLICT (code) DO NOTHING;
