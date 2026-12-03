package com.greenmobility.modules.trip.dto;

import java.util.UUID;

/**
 * Trạng thái mô phỏng di chuyển thời gian thực (tỷ lệ 1 phút thực = 1 giây demo).
 * Dùng chung giữa Backend, Driver App, Customer App và Web Admin Live Tracking.
 */
public class TripSimulationStatusDto {

    private UUID tripId;
    /** DRIVER_ARRIVING | IN_TRIP | NONE */
    private String phase;
    /** IDLE | PAUSED | RUNNING | ARRIVED_DESTINATION */
    private String status;
    /** 0.0 -> 1.0 */
    private double progress;
    private double elapsedDemoSeconds;
    private double totalDemoSeconds;
    private int totalRealDurationSeconds;
    private int remainingEtaSeconds;
    private int remainingDistanceM;
    private Double driverLat;
    private Double driverLng;
    private Double customerLat;
    private Double customerLng;
    private Double targetLat;
    private Double targetLng;
    private String routePolyline;

    public TripSimulationStatusDto() {}

    public UUID getTripId() { return tripId; }
    public void setTripId(UUID tripId) { this.tripId = tripId; }

    public String getPhase() { return phase; }
    public void setPhase(String phase) { this.phase = phase; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public double getProgress() { return progress; }
    public void setProgress(double progress) { this.progress = progress; }

    public double getElapsedDemoSeconds() { return elapsedDemoSeconds; }
    public void setElapsedDemoSeconds(double elapsedDemoSeconds) { this.elapsedDemoSeconds = elapsedDemoSeconds; }

    public double getTotalDemoSeconds() { return totalDemoSeconds; }
    public void setTotalDemoSeconds(double totalDemoSeconds) { this.totalDemoSeconds = totalDemoSeconds; }

    public int getTotalRealDurationSeconds() { return totalRealDurationSeconds; }
    public void setTotalRealDurationSeconds(int totalRealDurationSeconds) { this.totalRealDurationSeconds = totalRealDurationSeconds; }

    public int getRemainingEtaSeconds() { return remainingEtaSeconds; }
    public void setRemainingEtaSeconds(int remainingEtaSeconds) { this.remainingEtaSeconds = remainingEtaSeconds; }

    public int getRemainingDistanceM() { return remainingDistanceM; }
    public void setRemainingDistanceM(int remainingDistanceM) { this.remainingDistanceM = remainingDistanceM; }

    public Double getDriverLat() { return driverLat; }
    public void setDriverLat(Double driverLat) { this.driverLat = driverLat; }

    public Double getDriverLng() { return driverLng; }
    public void setDriverLng(Double driverLng) { this.driverLng = driverLng; }

    public Double getCustomerLat() { return customerLat; }
    public void setCustomerLat(Double customerLat) { this.customerLat = customerLat; }

    public Double getCustomerLng() { return customerLng; }
    public void setCustomerLng(Double customerLng) { this.customerLng = customerLng; }

    public Double getTargetLat() { return targetLat; }
    public void setTargetLat(Double targetLat) { this.targetLat = targetLat; }

    public Double getTargetLng() { return targetLng; }
    public void setTargetLng(Double targetLng) { this.targetLng = targetLng; }

    public String getRoutePolyline() { return routePolyline; }
    public void setRoutePolyline(String routePolyline) { this.routePolyline = routePolyline; }
}
