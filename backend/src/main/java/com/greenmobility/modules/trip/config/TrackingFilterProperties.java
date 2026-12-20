package com.greenmobility.modules.trip.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Type-safe configuration properties for GPS pre-filtering, Kalman smoothing,
 * and internal polyline map-matching under {@code green-mobility.tracking}.
 */
@Component
@ConfigurationProperties(prefix = "green-mobility.tracking")
public class TrackingFilterProperties {

    private double rerouteDeviationM = 100.0;
    private PreFilter preFilter = new PreFilter();
    private Kalman kalman = new Kalman();
    private MapMatching mapMatching = new MapMatching();

    public static class PreFilter {
        private boolean enabled = true;
        private double maxAccuracyM = 50.0;
        private double maxTeleportDistanceM = 500.0;
        private double maxTeleportWindowS = 3.0;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }

        public double getMaxAccuracyM() { return maxAccuracyM; }
        public void setMaxAccuracyM(double maxAccuracyM) { this.maxAccuracyM = maxAccuracyM; }

        public double getMaxTeleportDistanceM() { return maxTeleportDistanceM; }
        public void setMaxTeleportDistanceM(double maxTeleportDistanceM) { this.maxTeleportDistanceM = maxTeleportDistanceM; }

        public double getMaxTeleportWindowS() { return maxTeleportWindowS; }
        public void setMaxTeleportWindowS(double maxTeleportWindowS) { this.maxTeleportWindowS = maxTeleportWindowS; }
    }

    public static class Kalman {
        private boolean enabled = true;
        private double processNoiseQ = 3.0;
        private double defaultAccuracyM = 15.0;
        private double minAccuracyM = 1.0;
        private double stationarySpeedKmh = 1.5;
        private double stationaryDriftM = 5.0;
        private double maxTimeGapS = 60.0;
        private long stateTtlHours = 2;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }

        public double getProcessNoiseQ() { return processNoiseQ; }
        public void setProcessNoiseQ(double processNoiseQ) { this.processNoiseQ = processNoiseQ; }

        public double getDefaultAccuracyM() { return defaultAccuracyM; }
        public void setDefaultAccuracyM(double defaultAccuracyM) { this.defaultAccuracyM = defaultAccuracyM; }

        public double getMinAccuracyM() { return minAccuracyM; }
        public void setMinAccuracyM(double minAccuracyM) { this.minAccuracyM = minAccuracyM; }

        public double getStationarySpeedKmh() { return stationarySpeedKmh; }
        public void setStationarySpeedKmh(double stationarySpeedKmh) { this.stationarySpeedKmh = stationarySpeedKmh; }

        public double getStationaryDriftM() { return stationaryDriftM; }
        public void setStationaryDriftM(double stationaryDriftM) { this.stationaryDriftM = stationaryDriftM; }

        public double getMaxTimeGapS() { return maxTimeGapS; }
        public void setMaxTimeGapS(double maxTimeGapS) { this.maxTimeGapS = maxTimeGapS; }

        public long getStateTtlHours() { return stateTtlHours; }
        public void setStateTtlHours(long stateTtlHours) { this.stateTtlHours = stateTtlHours; }
    }

    public static class MapMatching {
        private boolean enabled = true;
        private double maxSnapDistanceM = 35.0;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }

        public double getMaxSnapDistanceM() { return maxSnapDistanceM; }
        public void setMaxSnapDistanceM(double maxSnapDistanceM) { this.maxSnapDistanceM = maxSnapDistanceM; }
    }

    public double getRerouteDeviationM() { return rerouteDeviationM; }
    public void setRerouteDeviationM(double rerouteDeviationM) { this.rerouteDeviationM = rerouteDeviationM; }

    public PreFilter getPreFilter() { return preFilter; }
    public void setPreFilter(PreFilter preFilter) { this.preFilter = preFilter; }

    public Kalman getKalman() { return kalman; }
    public void setKalman(Kalman kalman) { this.kalman = kalman; }

    public MapMatching getMapMatching() { return mapMatching; }
    public void setMapMatching(MapMatching mapMatching) { this.mapMatching = mapMatching; }
}
