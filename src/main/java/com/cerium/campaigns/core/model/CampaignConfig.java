package com.cerium.campaigns.core.model;

/**
 * Tunable campaign gameplay parameters.
 */
public record CampaignConfig(
        int defaultPoiRadius,
        int captureDurationSeconds,
        long truceDurationSeconds,
        double baseFoodUpkeepPerInterval,
        double progressiveUpkeepMultiplier,
        int supplySyncIntervalSeconds,
        double tier1FoodThreshold,
        int tier2IronIngotThreshold,
        int tier3IronBlockThreshold
) {
    public static final CampaignConfig DEFAULT = new CampaignConfig(
            24,
            90,
            60L * 60L * 6L, // 6 hours
            20.0,
            0.25,
            300, // 5 minutes
            20.0,
            16,
            4
    );

    public CampaignConfig {
        if (defaultPoiRadius <= 0) {
            throw new IllegalArgumentException("defaultPoiRadius must be > 0");
        }
        if (captureDurationSeconds <= 0) {
            throw new IllegalArgumentException("captureDurationSeconds must be > 0");
        }
        if (truceDurationSeconds < 0) {
            throw new IllegalArgumentException("truceDurationSeconds must be >= 0");
        }
        if (!Double.isFinite(baseFoodUpkeepPerInterval) || baseFoodUpkeepPerInterval < 0.0) {
            throw new IllegalArgumentException("baseFoodUpkeepPerInterval must be >= 0");
        }
        if (!Double.isFinite(progressiveUpkeepMultiplier) || progressiveUpkeepMultiplier < 0.0) {
            throw new IllegalArgumentException("progressiveUpkeepMultiplier must be >= 0");
        }
        if (supplySyncIntervalSeconds <= 0) {
            throw new IllegalArgumentException("supplySyncIntervalSeconds must be > 0");
        }
        if (!Double.isFinite(tier1FoodThreshold) || tier1FoodThreshold < 0.0) {
            throw new IllegalArgumentException("tier1FoodThreshold must be >= 0");
        }
        if (tier2IronIngotThreshold < 0) {
            throw new IllegalArgumentException("tier2IronIngotThreshold must be >= 0");
        }
        if (tier3IronBlockThreshold < 0) {
            throw new IllegalArgumentException("tier3IronBlockThreshold must be >= 0");
        }
    }
}
