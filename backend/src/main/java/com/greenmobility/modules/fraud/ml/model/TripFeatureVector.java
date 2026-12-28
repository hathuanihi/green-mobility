package com.greenmobility.modules.fraud.ml.model;

import java.util.List;

/**
 * 8-dimensional behavioral & kinematic feature vector for Isolation Forest scoring.
 */
public record TripFeatureVector(
        double avgSpeedKmh,
        double maxAccelMs2,
        double bearingVariance,
        double mockProviderFlag,
        double distanceRatioToOsrm,
        double tripDurationRatio,
        double batteryDrainRatio,
        double pairRepeatFrequency24h
) {
    public static final List<String> FEATURE_NAMES = List.of(
            "avg_speed_kmh",
            "max_accel_ms2",
            "bearing_variance",
            "mock_provider_flag",
            "distance_ratio_to_osrm",
            "trip_duration_ratio",
            "battery_drain_ratio",
            "pair_repeat_frequency_24h"
    );

    public double[] toArray() {
        return new double[]{
                avgSpeedKmh,
                maxAccelMs2,
                bearingVariance,
                mockProviderFlag,
                distanceRatioToOsrm,
                tripDurationRatio,
                batteryDrainRatio,
                pairRepeatFrequency24h
        };
    }
}
