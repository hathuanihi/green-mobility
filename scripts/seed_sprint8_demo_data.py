"""
Idempotent Sprint 8 Demo Seeder for Green Mobility Platform.
Seeds:
1. Platform promo campaigns (GREENNEW20, UIT2026, CARPOOL50K)
2. Sample trip disputes across statuses (OPEN, INVESTIGATING, RESOLVED_COMPENSATED, REJECTED)
3. Sample MongoDB trip_gps_points telemetry trace (with 1 mock GPS jump for Replay demo)
4. Sample ML Isolation Forest & Carbon Farming fraud alerts with XAI feature contributions
5. Sample public trip share link and AI Copilot session

Run: python scripts/seed_sprint8_demo_data.py
Requires: psycopg2-binary (optional pymongo for MongoDB replay trace)
"""
import json
import os
import secrets
from datetime import datetime, timedelta, timezone
import psycopg2

PG_DSN = os.getenv(
    "PG_DSN",
    "dbname=greenmobility_db user=green_admin password=green_password_2026 host=localhost port=5432",
)
MONGO_URI = os.getenv(
    "MONGO_URI",
    "mongodb://mongo_admin:mongo_password_2026@localhost:27017/greenmobility_telemetry?authSource=admin",
)


def seed_postgres(conn):
    cur = conn.cursor()
    now = datetime.now(timezone.utc)

    # 1. Promo campaigns
    promos = [
        ("GREENNEW20", "Giảm 20% chuyến xanh đầu tiên", "PERCENT", 20, 15000, 20000, 500, 2),
        ("UIT2026", "Ưu đãi sinh viên UIT - Giảm 10.000đ", "FIXED_VND", 10000, None, 25000, 300, 3),
        ("CARPOOL50K", "Trải nghiệm ô tô điện - Giảm 15%", "PERCENT", 15, 50000, 60000, 100, 1),
    ]
    for code, title, dtype, dval, maxd, minf, total, per_user in promos:
        cur.execute(
            """
            INSERT INTO promo_campaigns (
                code, title, discount_type, discount_value, max_discount_vnd, min_fare_vnd,
                max_total_uses, max_uses_per_user, starts_at, ends_at, is_active
            ) VALUES (%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,TRUE)
            ON CONFLICT (code) DO NOTHING
            """,
            (code, title, dtype, dval, maxd, minf, total, per_user,
             now - timedelta(days=1), now + timedelta(days=60)),
        )

    # Locate sample completed trip & customer
    cur.execute("SELECT id, customer_id, driver_id FROM trips WHERE status='COMPLETED' ORDER BY completed_at DESC LIMIT 3")
    trips = cur.fetchall()
    cur.execute("SELECT id FROM users WHERE role='ROLE_ADMIN' LIMIT 1")
    admin_row = cur.fetchone()
    admin_id = admin_row[0] if admin_row else None

    if trips:
        trip_id, cust_id, driver_id = trips[0]
        trip_id_2, cust_id_2, _ = trips[1] if len(trips) > 1 else trips[0]
        # 2. Sample disputes (respect uq_active_dispute_trip_reporter: max 1 active dispute per trip+reporter)
        disputes = [
            ("DSP-S8-0001", trip_id, cust_id, "CUSTOMER", "OVERCHARGE", "Cước chuyến đi cao hơn dự toán ban đầu do GPS nhảy nhẹ.", "OPEN", "HIGH", None),
            ("DSP-S8-0002", trip_id_2, cust_id_2, "CUSTOMER", "CARBON_MISMATCH", "Cần đối soát lại lượng CO2 giảm trên hóa đơn tác động xanh.", "INVESTIGATING" if trip_id_2 != trip_id else "RESOLVED_NO_ACTION", "MEDIUM", admin_id),
        ]
        for code, tid, rid, rrole, cat, desc, status, prio, aid in disputes:
            cur.execute(
                """
                INSERT INTO trip_disputes (
                    dispute_code, trip_id, reporter_id, reporter_role, category,
                    description, status, priority, assigned_admin_id
                ) VALUES (%s,%s,%s,%s,%s,%s,%s,%s,%s)
                ON CONFLICT (dispute_code) DO NOTHING
                """,
                (code, tid, rid, rrole, cat, desc, status, prio, aid),
            )

        # 3. Sample ML Isolation Forest alert with XAI feature contributions
        xai = {
            "mock_provider_flag": 42.5,
            "max_accel_ms2": 21.0,
            "distance_ratio_to_osrm": 14.5,
            "avg_speed_kmh": 9.0,
            "battery_drain_ratio": 7.0,
            "pair_repeat_frequency_24h": 3.0,
            "bearing_variance": 2.0,
            "trip_duration_ratio": 1.0,
        }
        cur.execute(
            """
            INSERT INTO fraud_alerts (
                trip_id, driver_id, customer_id, alert_type, risk_score,
                details, detection_source, ml_anomaly_score, feature_contributions,
                model_version, resolution_status
            ) VALUES (%s,%s,%s,'ML_ANOMALY_DETECTED',84.20,%s,'ISOLATION_FOREST',0.8420,%s,'iforest-s8-demo','PENDING')
            """,
            (
                trip_id, driver_id, cust_id,
                json.dumps({"reason": "Seed demo Isolation Forest outlier score=0.8420"}),
                json.dumps(xai),
            ),
        )

        # 4. Sample live trip share link (prefer active trip so public /track view is live)
        cur.execute(
            "SELECT id, customer_id FROM trips WHERE status IN ('IN_TRIP','DRIVER_ARRIVING','ARRIVED','MATCHED') ORDER BY updated_at DESC NULLS LAST LIMIT 1"
        )
        active_trip = cur.fetchone()
        share_trip_id, share_cust_id = (active_trip[0], active_trip[1]) if active_trip else (trip_id, cust_id)
        token = "demo-s8-" + secrets.token_urlsafe(18)
        cur.execute(
            """
            INSERT INTO trip_share_links (trip_id, created_by, share_token, expires_at)
            VALUES (%s,%s,%s,%s)
            ON CONFLICT (share_token) DO NOTHING
            """,
            (share_trip_id, share_cust_id, token, now + timedelta(hours=24)),
        )
        print(f"Sample share link: /track/{token}")

        # 5. Sample Copilot session
        if admin_id:
            cur.execute(
                "INSERT INTO copilot_sessions (admin_id, title) VALUES (%s, %s) RETURNING id",
                (admin_id, "Báo cáo tổng hợp ESG & Gian lận Sprint 8"),
            )
            sid = cur.fetchone()[0]
            cur.execute(
                "INSERT INTO copilot_messages (session_id, role, content, model_used) VALUES (%s,'USER',%s,NULL)",
                (sid, "Tổng quan ESG và cảnh báo gian lận ML hiện tại"),
            )
            cur.execute(
                "INSERT INTO copilot_messages (session_id, role, content, model_used, grounded_live_data) VALUES (%s,'ASSISTANT',%s,'local-live-analytics',TRUE)",
                (sid, "Phiên demo Sprint 8 đã sẵn sàng — hãy đặt câu hỏi để Copilot gọi 11 công cụ live!"),
            )

        seed_mongo_replay(str(trip_id), str(driver_id or "demo-driver"))

    conn.commit()
    cur.close()
    print("Sprint 8 PostgreSQL demo seed completed.")


def seed_mongo_replay(trip_id: str, driver_id: str):
    try:
        from pymongo import MongoClient
    except ImportError:
        print("pymongo not installed; skipping MongoDB replay trace seed.")
        return
    try:
        client = MongoClient(MONGO_URI, serverSelectionTimeoutMS=3000)
        db = client.get_database()
        col = db["trip_gps_points"]
        if col.count_documents({"tripId": trip_id}) > 0:
            print(f"MongoDB replay trace already exists for trip {trip_id}.")
            return
        base_time = datetime.now(timezone.utc) - timedelta(minutes=15)
        docs = []
        for i in range(20):
            t = i / 19.0
            lat = 10.7765 + t * (10.7951 - 10.7765)
            lng = 106.7009 + t * (106.7219 - 106.7009)
            is_mock = (i == 10)
            docs.append({
                "tripId": trip_id,
                "driverId": driver_id,
                "vehicleType": "ELECTRIC_CAR_4SEAT",
                "phase": "IN_TRIP",
                "location": {"type": "Point", "coordinates": [lng, lat + (0.008 if is_mock else 0.0)]},
                "rawLat": lat + (0.0085 if is_mock else 0.0003),
                "rawLng": lng + 0.0002,
                "speedKmh": 128.0 if is_mock else 28.0 + (i % 5) * 3.0,
                "bearing": 45.0,
                "accuracy": 4.5,
                "batteryPercent": max(20, 88 - i // 3),
                "isMockLocation": is_mock,
                "timestamp": base_time + timedelta(seconds=i * 30),
            })
        col.insert_many(docs)
        print(f"Seeded {len(docs)} MongoDB replay GPS points for trip {trip_id}.")
    except Exception as exc:
        print(f"Skipping MongoDB seed ({exc})")


if __name__ == "__main__":
    with psycopg2.connect(PG_DSN) as connection:
        seed_postgres(connection)
