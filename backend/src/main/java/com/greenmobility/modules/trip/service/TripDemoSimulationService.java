package com.greenmobility.modules.trip.service;

import com.greenmobility.common.exception.BadRequestException;
import com.greenmobility.common.exception.ResourceNotFoundException;
import com.greenmobility.modules.matching.repository.DriverGeoRedisRepository;
import com.greenmobility.modules.trip.dto.DriverLocationBroadcastDto;
import com.greenmobility.modules.trip.dto.RoutingResultDto;
import com.greenmobility.modules.trip.dto.TripSimulationStatusDto;
import com.greenmobility.modules.trip.entity.Trip;
import com.greenmobility.modules.trip.entity.TripStatus;
import com.greenmobility.modules.trip.repository.TripRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Bộ điều khiển mô phỏng di chuyển GPS tương tác theo tỷ lệ 1 phút thực = 1 giây demo (60x).
 * - Hỗ trợ 2 chặng:
 *   + Chặng 1 (DRIVER_ARRIVING): từ tọa độ tài xế (set qua Swagger) -> điểm đón (khách đứng chờ tại điểm đón).
 *   + Chặng 2 (IN_TRIP): từ điểm đón -> điểm trả (cả tài xế và hành khách di chuyển đồng bộ cùng xe).
 * - Mặc định TẠM DỪNG (PAUSED) khi khởi tạo chặng; người dùng bấm Chạy / Tạm dừng / Tiếp tục từ Driver App,
 *   Web Admin Live Tracking hoặc Swagger.
 * - Khi tới đích, xe dừng hẳn tại tọa độ đích (ARRIVED_DESTINATION), KHÔNG tự động chuyển trạng thái chuyến
 *   để tài xế chủ động bấm "Đã đến điểm đón" hoặc "Hoàn thành chuyến đi".
 */
@Service
public class TripDemoSimulationService {

    private static final Logger log = LoggerFactory.getLogger(TripDemoSimulationService.class);
    private static final long TICK_MS = 500L; // 0.5s demo = 30s thực (mượt mà, đúng tỷ lệ 1 phút = 1 giây)

    private final TripRepository tripRepository;
    private final RoutingService routingService;
    private final GpsTelemetryService gpsTelemetryService;
    private final TripTrackingRedisService tripTrackingRedisService;
    private final DriverGeoRedisRepository driverGeoRepository;
    private final SimpMessagingTemplate messagingTemplate;

    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2, r -> {
        Thread t = new Thread(r, "trip-demo-sim");
        t.setDaemon(true);
        return t;
    });

    private final Map<UUID, SimulationSession> sessions = new ConcurrentHashMap<>();

    public TripDemoSimulationService(TripRepository tripRepository,
                                     RoutingService routingService,
                                     GpsTelemetryService gpsTelemetryService,
                                     TripTrackingRedisService tripTrackingRedisService,
                                     DriverGeoRedisRepository driverGeoRepository,
                                     SimpMessagingTemplate messagingTemplate) {
        this.tripRepository = tripRepository;
        this.routingService = routingService;
        this.gpsTelemetryService = gpsTelemetryService;
        this.tripTrackingRedisService = tripTrackingRedisService;
        this.driverGeoRepository = driverGeoRepository;
        this.messagingTemplate = messagingTemplate;
    }

    private static class SimulationSession {
        final UUID tripId;
        final UUID driverId;
        final String vehicleType;
        final String phase; // DRIVER_ARRIVING | IN_TRIP
        final double pickupLat;
        final double pickupLng;
        final double targetLat;
        final double targetLng;
        final String encodedPolyline;
        final List<double[]> polylinePoints;
        final double[] cumulativeDistancesM;
        final double polylineTotalLenM;
        final int totalDistanceM;
        final int totalRealDurationS;
        final long totalDemoMs;

        volatile String status = "PAUSED"; // PAUSED | RUNNING | ARRIVED_DESTINATION
        volatile long elapsedDemoMs = 0L;
        volatile double currentLat;
        volatile double currentLng;
        volatile double bearing;
        volatile ScheduledFuture<?> future;

        SimulationSession(UUID tripId, UUID driverId, String vehicleType, String phase,
                          double startLat, double startLng,
                          double pickupLat, double pickupLng,
                          double targetLat, double targetLng,
                          String encodedPolyline,
                          List<double[]> polylinePoints, double[] cumulativeDistancesM,
                          int totalDistanceM, int totalRealDurationS, long totalDemoMs) {
            this.tripId = tripId;
            this.driverId = driverId;
            this.vehicleType = vehicleType;
            this.phase = phase;
            this.pickupLat = pickupLat;
            this.pickupLng = pickupLng;
            this.targetLat = targetLat;
            this.targetLng = targetLng;
            this.encodedPolyline = encodedPolyline;
            this.polylinePoints = polylinePoints;
            this.cumulativeDistancesM = cumulativeDistancesM;
            this.polylineTotalLenM = cumulativeDistancesM[cumulativeDistancesM.length - 1];
            this.totalDistanceM = totalDistanceM;
            this.totalRealDurationS = totalRealDurationS;
            this.totalDemoMs = totalDemoMs;
            this.currentLat = startLat;
            this.currentLng = startLng;
            this.bearing = calculateBearingStatic(startLat, startLng, targetLat, targetLng);
        }
    }

    public boolean isSimulating(UUID tripId) {
        SimulationSession s = sessions.get(tripId);
        return s != null && "RUNNING".equals(s.status);
    }

    public void stopSimulation(UUID tripId) {
        if (tripId == null) return;
        SimulationSession removed = sessions.remove(tripId);
        if (removed != null) {
            cancelFuture(removed);
            log.info("Cleared demo simulation session for trip {}", tripId);
        }
    }

    /**
     * Đồng bộ ngay tọa độ tài xế vừa được cập nhật thủ công (qua Swagger POST /driver/location/ping)
     * tới toàn bộ hệ thống (Redis tracking, Web Admin, iPhone Simulator Customer App và iPhone thật Driver App).
     */
    public void syncManualDriverLocation(UUID driverId,
                                         double lat,
                                         double lng,
                                         double bearing,
                                         double speedKmh,
                                         int batteryPercent) {
        if (driverId == null) return;
        Instant now = Instant.now();

        List<TripStatus> activeStatuses = List.of(
                TripStatus.MATCHED,
                TripStatus.DRIVER_ARRIVING,
                TripStatus.ARRIVED,
                TripStatus.IN_TRIP
        );
        Trip activeTrip = tripRepository
                .findFirstByDriverIdAndStatusInOrderByRequestedAtDesc(driverId, activeStatuses)
                .orElse(null);

        if (activeTrip == null) {
            DriverLocationBroadcastDto locDto = new DriverLocationBroadcastDto(
                    driverId, lat, lng, bearing, speedKmh, batteryPercent, null, null, "IDLE", now
            );
            messagingTemplate.convertAndSend("/topic/driver-location/" + driverId, locDto);
            return;
        }

        UUID tripId = activeTrip.getId();
        String expectedPhase = resolveExpectedPhase(activeTrip.getStatus());

        if (expectedPhase != null) {
            // Hủy session cũ để khởi tạo lại chặng từ đúng tọa độ Swagger mới (PAUSED)
            SimulationSession old = sessions.remove(tripId);
            if (old != null) {
                cancelFuture(old);
            }

            double targetLat = "IN_TRIP".equals(expectedPhase) ? activeTrip.getDropoffLat() : activeTrip.getPickupLat();
            double targetLng = "IN_TRIP".equals(expectedPhase) ? activeTrip.getDropoffLng() : activeTrip.getPickupLng();

            RoutingResultDto route = routingService.getRoute(
                    lat, lng, targetLat, targetLng, activeTrip.getVehicleType().name()
            );
            if (route.getPolyline() != null && !route.getPolyline().isEmpty()) {
                tripTrackingRedisService.saveRoutePolyline(tripId, route.getPolyline());
            }
            tripTrackingRedisService.createTracking(
                    tripId, driverId, lat, lng, expectedPhase, route.getDurationS(), route.getDistanceM()
            );
            if ("IN_TRIP".equals(expectedPhase) && activeTrip.getCustomerId() != null) {
                tripTrackingRedisService.saveCustomerLatestLocation(activeTrip.getCustomerId(), lat, lng);
            }

            prepareLegPaused(
                    tripId,
                    driverId,
                    activeTrip.getVehicleType().name(),
                    expectedPhase,
                    lat,
                    lng,
                    activeTrip.getPickupLat(),
                    activeTrip.getPickupLng(),
                    targetLat,
                    targetLng,
                    route.getPolyline(),
                    route.getDistanceM(),
                    route.getDurationS()
            );
            log.info("Synced manual Swagger driver location ({}, {}) into active trip {} [phase={}]",
                    lat, lng, tripId, expectedPhase);
        } else {
            // Trạng thái ARRIVED: vẫn cập nhật Redis + broadcast để cả 2 thiết bị thấy tọa độ mới ngay lập tức
            tripTrackingRedisService.updateDriverLocation(
                    tripId, driverId, lat, lng, bearing, speedKmh, batteryPercent, 0, 0
            );
            DriverLocationBroadcastDto locDto = new DriverLocationBroadcastDto(
                    driverId, lat, lng, bearing, speedKmh, batteryPercent, 0, 0, activeTrip.getStatus().name(), now
            );
            messagingTemplate.convertAndSend("/topic/driver-location/" + driverId, locDto);
        }
    }

    /**
     * Khởi tạo sẵn chặng mô phỏng ở trạng thái TẠM DỪNG (PAUSED) — chưa tự chạy.
     */
    public TripSimulationStatusDto prepareLegPaused(UUID tripId,
                                                    UUID driverId,
                                                    String vehicleType,
                                                    String phase,
                                                    double startLat,
                                                    double startLng,
                                                    double pickupLat,
                                                    double pickupLng,
                                                    double targetLat,
                                                    double targetLng,
                                                    String encodedPolyline,
                                                    Integer routeDistanceM,
                                                    Integer routeDurationS) {
        double straightDistM = haversineMeters(startLat, startLng, targetLat, targetLng);
        int effectiveDistanceM = (routeDistanceM != null && routeDistanceM > 0)
                ? routeDistanceM
                : (int) Math.round(straightDistM * 1.25);

        SimulationSession existing = sessions.get(tripId);
        if (existing != null) {
            // Giữ nguyên tiến độ nếu đã khởi tạo đúng chặng này và có lộ trình hợp lệ (>0s)
            if (phase.equals(existing.phase) && (existing.totalDemoMs > 0 || effectiveDistanceM <= 30)) {
                return toDto(existing);
            }
            cancelFuture(existing);
        }

        List<double[]> path = buildPathPoints(startLat, startLng, targetLat, targetLng, encodedPolyline);
        double[] cumDist = buildCumulativeDistances(path);

        int effectiveRealDurationS;
        if (effectiveDistanceM <= 30) {
            effectiveRealDurationS = 0;
        } else if (routeDurationS != null && routeDurationS > 0) {
            effectiveRealDurationS = Math.max(routeDurationS, 60);
        } else {
            effectiveRealDurationS = Math.max((int) Math.round(effectiveDistanceM / 8.33), 60);
        }

        // Quy tắc 1 phút thực = 1 giây demo (60x)
        long totalDemoMs = effectiveRealDurationS == 0
                ? 0L
                : Math.max(1000L, Math.round((effectiveRealDurationS / 60.0) * 1000.0));

        SimulationSession session = new SimulationSession(
                tripId, driverId, vehicleType, phase,
                startLat, startLng, pickupLat, pickupLng, targetLat, targetLng,
                encodedPolyline,
                path, cumDist, effectiveDistanceM, effectiveRealDurationS, totalDemoMs
        );

        if (totalDemoMs == 0L) {
            session.status = "ARRIVED_DESTINATION";
            session.currentLat = targetLat;
            session.currentLng = targetLng;
        } else {
            session.status = "PAUSED";
        }

        sessions.put(tripId, session);
        publishSnapshot(session, false);
        log.info("Prepared PAUSED simulation for trip {} [phase={}, dist={}m, realDur={}s, demoDur={}s]",
                tripId, phase, effectiveDistanceM, effectiveRealDurationS, totalDemoMs / 1000.0);
        return toDto(session);
    }

    /**
     * Lấy trạng thái mô phỏng hiện tại của chuyến đi (tự chuẩn bị ở trạng thái PAUSED nếu chuyến đang active mà chưa có session).
     */
    public TripSimulationStatusDto getStatus(UUID tripId) {
        SimulationSession session = ensureSessionForActiveTrip(tripId, false);
        if (session == null) {
            TripSimulationStatusDto idle = new TripSimulationStatusDto();
            idle.setTripId(tripId);
            idle.setPhase("NONE");
            idle.setStatus("IDLE");
            return idle;
        }
        return toDto(session);
    }

    /**
     * Bật/Tắt (Play <-> Pause) mô phỏng cho chuyến đi.
     */
    public TripSimulationStatusDto toggle(UUID tripId) {
        SimulationSession session = ensureSessionForActiveTrip(tripId, true);
        synchronized (session) {
            if ("RUNNING".equals(session.status)) {
                return pauseLocked(session);
            }
            if ("ARRIVED_DESTINATION".equals(session.status)) {
                return toDto(session);
            }
            return startOrResumeLocked(session);
        }
    }

    public TripSimulationStatusDto startOrResume(UUID tripId) {
        SimulationSession session = ensureSessionForActiveTrip(tripId, true);
        synchronized (session) {
            if ("RUNNING".equals(session.status) || "ARRIVED_DESTINATION".equals(session.status)) {
                return toDto(session);
            }
            return startOrResumeLocked(session);
        }
    }

    public TripSimulationStatusDto pause(UUID tripId) {
        SimulationSession session = ensureSessionForActiveTrip(tripId, true);
        synchronized (session) {
            if (!"RUNNING".equals(session.status)) {
                return toDto(session);
            }
            return pauseLocked(session);
        }
    }

    private TripSimulationStatusDto startOrResumeLocked(SimulationSession session) {
        cancelFuture(session);
        session.status = "RUNNING";
        publishSnapshot(session, true);

        session.future = scheduler.scheduleAtFixedRate(() -> tickSession(session), TICK_MS, TICK_MS, TimeUnit.MILLISECONDS);
        log.info("Simulation RUNNING for trip {} [phase={}, elapsed={}s / {}s]",
                session.tripId, session.phase, session.elapsedDemoMs / 1000.0, session.totalDemoMs / 1000.0);
        return toDto(session);
    }

    private TripSimulationStatusDto pauseLocked(SimulationSession session) {
        cancelFuture(session);
        session.status = "PAUSED";
        publishSnapshot(session, false);
        log.info("Simulation PAUSED for trip {} [phase={}, elapsed={}s / {}s]",
                session.tripId, session.phase, session.elapsedDemoMs / 1000.0, session.totalDemoMs / 1000.0);
        return toDto(session);
    }

    private void tickSession(SimulationSession session) {
        synchronized (session) {
            if (!"RUNNING".equals(session.status)) {
                cancelFuture(session);
                return;
            }
            try {
                Trip trip = tripRepository.findById(session.tripId).orElse(null);
                if (trip == null || !isTripValidForPhase(trip.getStatus(), session.phase)) {
                    cancelFuture(session);
                    sessions.remove(session.tripId);
                    return;
                }

                double prevLat = session.currentLat;
                double prevLng = session.currentLng;

                session.elapsedDemoMs = Math.min(session.totalDemoMs, session.elapsedDemoMs + TICK_MS);
                double progress = session.totalDemoMs > 0
                        ? Math.min(1.0, (double) session.elapsedDemoMs / session.totalDemoMs)
                        : 1.0;

                double[] nextPos = interpolateAlongPath(session, progress);
                session.currentLat = nextPos[0];
                session.currentLng = nextPos[1];
                if (haversineMeters(prevLat, prevLng, nextPos[0], nextPos[1]) > 0.5) {
                    session.bearing = calculateBearingStatic(prevLat, prevLng, nextPos[0], nextPos[1]);
                }

                boolean reached = session.elapsedDemoMs >= session.totalDemoMs;
                if (reached) {
                    session.currentLat = session.targetLat;
                    session.currentLng = session.targetLng;
                    session.status = "ARRIVED_DESTINATION";
                    cancelFuture(session);
                }

                publishSnapshot(session, true);

                if (reached) {
                    log.info("Simulation reached destination for trip {} [phase={}] — waiting for manual driver action",
                            session.tripId, session.phase);
                }
            } catch (Exception e) {
                log.warn("Error ticking simulation for trip {}: {}", session.tripId, e.getMessage());
            }
        }
    }

    private SimulationSession ensureSessionForActiveTrip(UUID tripId, boolean throwIfNotEligible) {
        Trip trip = tripRepository.findById(tripId).orElse(null);
        if (trip == null) {
            if (throwIfNotEligible) {
                throw new ResourceNotFoundException("Không tìm thấy chuyến đi với ID: " + tripId);
            }
            return null;
        }

        String expectedPhase = resolveExpectedPhase(trip.getStatus());
        if (expectedPhase == null) {
            stopSimulation(tripId);
            if (throwIfNotEligible) {
                throw new BadRequestException("Chỉ có thể mô phỏng di chuyển khi tài xế đang đến điểm đón (MATCHED/DRIVER_ARRIVING) hoặc đang chở khách (IN_TRIP). Trạng thái hiện tại: " + trip.getStatus());
            }
            return null;
        }

        SimulationSession existing = sessions.get(tripId);
        if (existing != null && expectedPhase.equals(existing.phase)) {
            return existing;
        }

        // Lazy prepare session from current DB + Redis state
        double startLat;
        double startLng;
        double targetLat;
        double targetLng;
        if ("DRIVER_ARRIVING".equals(expectedPhase)) {
            Map<String, String> driverLoc = trip.getDriverId() != null
                    ? tripTrackingRedisService.getDriverLatestLocation(trip.getDriverId())
                    : Map.of();
            if (driverLoc.containsKey("lat") && driverLoc.containsKey("lng")) {
                startLat = Double.parseDouble(driverLoc.get("lat"));
                startLng = Double.parseDouble(driverLoc.get("lng"));
            } else {
                double[] metaLoc = trip.getDriverId() != null
                        ? driverGeoRepository.getDriverMetaLocation(trip.getDriverId())
                        : null;
                if (metaLoc != null) {
                    startLat = metaLoc[0];
                    startLng = metaLoc[1];
                } else {
                    startLat = trip.getPickupLat();
                    startLng = trip.getPickupLng();
                }
            }
            targetLat = trip.getPickupLat();
            targetLng = trip.getPickupLng();
        } else {
            startLat = trip.getPickupLat();
            startLng = trip.getPickupLng();
            targetLat = trip.getDropoffLat();
            targetLng = trip.getDropoffLng();
        }

        RoutingResultDto route = routingService.getRoute(
                startLat, startLng, targetLat, targetLng, trip.getVehicleType().name()
        );
        if (route.getPolyline() != null && !route.getPolyline().isEmpty()) {
            tripTrackingRedisService.saveRoutePolyline(tripId, route.getPolyline());
        }
        tripTrackingRedisService.createTracking(
                tripId,
                trip.getDriverId(),
                startLat,
                startLng,
                expectedPhase,
                route.getDurationS(),
                route.getDistanceM()
        );

        prepareLegPaused(
                tripId,
                trip.getDriverId(),
                trip.getVehicleType().name(),
                expectedPhase,
                startLat,
                startLng,
                trip.getPickupLat(),
                trip.getPickupLng(),
                targetLat,
                targetLng,
                route.getPolyline(),
                route.getDistanceM(),
                route.getDurationS()
        );
        return sessions.get(tripId);
    }

    private void publishSnapshot(SimulationSession session, boolean persistMongoPoint) {
        Instant now = Instant.now();
        double progress = session.totalDemoMs > 0
                ? Math.min(1.0, (double) session.elapsedDemoMs / session.totalDemoMs)
                : 1.0;
        boolean moving = "RUNNING".equals(session.status);
        boolean arrived = "ARRIVED_DESTINATION".equals(session.status);

        int remainingDistanceM = arrived ? 0 : Math.max((int) Math.round(session.totalDistanceM * (1.0 - progress)), 0);
        int remainingEtaSeconds = arrived ? 0 : Math.max((int) Math.round(session.totalRealDurationS * (1.0 - progress)), 0);
        double speedKmh = moving ? computeRealisticSpeedKmh(session) : 0.0;

        double roundedLat = Math.round(session.currentLat * 1_000_000.0) / 1_000_000.0;
        double roundedLng = Math.round(session.currentLng * 1_000_000.0) / 1_000_000.0;
        double roundedBearing = Math.round(session.bearing * 10.0) / 10.0;
        double roundedSpeed = Math.round(speedKmh * 10.0) / 10.0;

        if (persistMongoPoint) {
            try {
                gpsTelemetryService.saveGpsPoint(
                        session.tripId.toString(),
                        session.driverId != null ? session.driverId.toString() : "",
                        session.vehicleType,
                        session.phase,
                        roundedLat,
                        roundedLng,
                        roundedSpeed,
                        roundedBearing,
                        12.0,
                        5.0,
                        92,
                        false,
                        now
                );
            } catch (Exception e) {
                log.debug("Failed to persist simulated GPS point: {}", e.getMessage());
            }
        }

        try {
            tripTrackingRedisService.updateDriverLocation(
                    session.tripId,
                    session.driverId,
                    roundedLat,
                    roundedLng,
                    roundedBearing,
                    roundedSpeed,
                    92,
                    remainingEtaSeconds,
                    remainingDistanceM
            );
            tripTrackingRedisService.updatePhase(session.tripId, session.phase);
            if ("IN_TRIP".equals(session.phase)) {
                Trip t = tripRepository.findById(session.tripId).orElse(null);
                if (t != null && t.getCustomerId() != null) {
                    tripTrackingRedisService.saveCustomerLatestLocation(t.getCustomerId(), roundedLat, roundedLng);
                }
            }
        } catch (Exception e) {
            log.debug("Failed to update Redis tracking: {}", e.getMessage());
        }

        if (session.driverId != null) {
            DriverLocationBroadcastDto locDto = new DriverLocationBroadcastDto(
                    session.driverId,
                    roundedLat,
                    roundedLng,
                    roundedBearing,
                    roundedSpeed,
                    92,
                    remainingEtaSeconds,
                    remainingDistanceM,
                    session.phase,
                    now
            );
            messagingTemplate.convertAndSend("/topic/driver-location/" + session.driverId, locDto);
        }

        messagingTemplate.convertAndSend("/topic/trip/" + session.tripId + "/simulation", toDto(session));
    }

    private TripSimulationStatusDto toDto(SimulationSession session) {
        double progress = session.totalDemoMs > 0
                ? Math.min(1.0, (double) session.elapsedDemoMs / session.totalDemoMs)
                : 1.0;
        boolean arrived = "ARRIVED_DESTINATION".equals(session.status);

        double roundedLat = Math.round(session.currentLat * 1_000_000.0) / 1_000_000.0;
        double roundedLng = Math.round(session.currentLng * 1_000_000.0) / 1_000_000.0;

        TripSimulationStatusDto dto = new TripSimulationStatusDto();
        dto.setTripId(session.tripId);
        dto.setPhase(session.phase);
        dto.setStatus(session.status);
        dto.setProgress(Math.round(progress * 1000.0) / 1000.0);
        dto.setElapsedDemoSeconds(Math.round((session.elapsedDemoMs / 1000.0) * 10.0) / 10.0);
        dto.setTotalDemoSeconds(Math.round((session.totalDemoMs / 1000.0) * 10.0) / 10.0);
        dto.setTotalRealDurationSeconds(session.totalRealDurationS);
        dto.setRemainingEtaSeconds(arrived ? 0 : Math.max((int) Math.round(session.totalRealDurationS * (1.0 - progress)), 0));
        dto.setRemainingDistanceM(arrived ? 0 : Math.max((int) Math.round(session.totalDistanceM * (1.0 - progress)), 0));
        dto.setDriverLat(roundedLat);
        dto.setDriverLng(roundedLng);

        // Khách hàng đứng tại điểm đón ở chặng 1, và đi cùng xe với tài xế ở chặng 2 (IN_TRIP)
        if ("IN_TRIP".equals(session.phase)) {
            dto.setCustomerLat(roundedLat);
            dto.setCustomerLng(roundedLng);
        } else {
            dto.setCustomerLat(session.pickupLat);
            dto.setCustomerLng(session.pickupLng);
        }

        dto.setTargetLat(session.targetLat);
        dto.setTargetLng(session.targetLng);
        dto.setRoutePolyline(session.encodedPolyline);
        return dto;
    }

    private double computeRealisticSpeedKmh(SimulationSession session) {
        if (session.totalRealDurationS <= 0 || session.totalDistanceM <= 0) {
            return 30.0;
        }
        double kmh = (session.totalDistanceM / 1000.0) / (session.totalRealDurationS / 3600.0);
        return Math.max(18.0, Math.min(55.0, kmh));
    }

    private String resolveExpectedPhase(TripStatus status) {
        if (status == TripStatus.MATCHED || status == TripStatus.DRIVER_ARRIVING) {
            return "DRIVER_ARRIVING";
        }
        if (status == TripStatus.IN_TRIP) {
            return "IN_TRIP";
        }
        return null;
    }

    private boolean isTripValidForPhase(TripStatus status, String phase) {
        if ("DRIVER_ARRIVING".equals(phase)) {
            return status == TripStatus.MATCHED || status == TripStatus.DRIVER_ARRIVING;
        }
        if ("IN_TRIP".equals(phase)) {
            return status == TripStatus.IN_TRIP;
        }
        return false;
    }

    private void cancelFuture(SimulationSession session) {
        ScheduledFuture<?> f = session.future;
        if (f != null) {
            f.cancel(false);
            session.future = null;
        }
    }

    private double[] interpolateAlongPath(SimulationSession session, double progress) {
        if (progress <= 0.0) {
            return session.polylinePoints.get(0);
        }
        if (progress >= 1.0) {
            return session.polylinePoints.get(session.polylinePoints.size() - 1);
        }
        double targetDist = session.polylineTotalLenM * progress;
        double[] cum = session.cumulativeDistancesM;
        int seg = 1;
        while (seg < cum.length - 1 && cum[seg] < targetDist) {
            seg++;
        }
        double segStart = cum[seg - 1];
        double segEnd = cum[seg];
        double segLen = Math.max(segEnd - segStart, 1e-6);
        double localT = Math.max(0.0, Math.min(1.0, (targetDist - segStart) / segLen));
        double[] a = session.polylinePoints.get(seg - 1);
        double[] b = session.polylinePoints.get(seg);
        return new double[]{
                a[0] + (b[0] - a[0]) * localT,
                a[1] + (b[1] - a[1]) * localT
        };
    }

    private List<double[]> buildPathPoints(double startLat, double startLng,
                                           double endLat, double endLng,
                                           String encodedPolyline) {
        List<double[]> decoded = decodePolyline(encodedPolyline);
        if (decoded.size() >= 2) {
            // Neo điểm đầu và cuối đúng tọa độ thực tế
            List<double[]> path = new ArrayList<>(decoded.size() + 2);
            path.add(new double[]{startLat, startLng});
            path.addAll(decoded);
            path.add(new double[]{endLat, endLng});
            return path;
        }
        List<double[]> linear = new ArrayList<>(2);
        linear.add(new double[]{startLat, startLng});
        linear.add(new double[]{endLat, endLng});
        return linear;
    }

    private double[] buildCumulativeDistances(List<double[]> path) {
        double[] cum = new double[path.size()];
        cum[0] = 0.0;
        for (int i = 1; i < path.size(); i++) {
            cum[i] = cum[i - 1] + haversineMeters(
                    path.get(i - 1)[0], path.get(i - 1)[1],
                    path.get(i)[0], path.get(i)[1]
            );
        }
        return cum;
    }

    private List<double[]> decodePolyline(String encoded) {
        List<double[]> path = new ArrayList<>();
        if (encoded == null || encoded.isBlank()) return path;

        int index = 0;
        int len = encoded.length();
        int lat = 0;
        int lng = 0;
        try {
            while (index < len) {
                int b;
                int shift = 0;
                int result = 0;
                do {
                    b = encoded.charAt(index++) - 63;
                    result |= (b & 0x1f) << shift;
                    shift += 5;
                } while (b >= 0x20 && index < len);
                lat += ((result & 1) != 0 ? ~(result >> 1) : (result >> 1));

                shift = 0;
                result = 0;
                do {
                    if (index >= len) break;
                    b = encoded.charAt(index++) - 63;
                    result |= (b & 0x1f) << shift;
                    shift += 5;
                } while (b >= 0x20 && index < len);
                lng += ((result & 1) != 0 ? ~(result >> 1) : (result >> 1));

                path.add(new double[]{lat / 1E5, lng / 1E5});
            }
        } catch (Exception ignored) {
            return new ArrayList<>();
        }
        return path;
    }

    private static double haversineMeters(double lat1, double lng1, double lat2, double lng2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 6371000.0 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    private static double calculateBearingStatic(double lat1, double lng1, double lat2, double lng2) {
        double y = Math.sin(Math.toRadians(lng2 - lng1)) * Math.cos(Math.toRadians(lat2));
        double x = Math.cos(Math.toRadians(lat1)) * Math.sin(Math.toRadians(lat2))
                - Math.sin(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.cos(Math.toRadians(lng2 - lng1));
        return (Math.toDegrees(Math.atan2(y, x)) + 360.0) % 360.0;
    }

    @PreDestroy
    public void shutdown() {
        sessions.values().forEach(this::cancelFuture);
        sessions.clear();
        scheduler.shutdownNow();
    }
}
