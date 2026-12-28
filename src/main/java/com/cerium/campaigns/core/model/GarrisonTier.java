package com.cerium.campaigns.core.model;

/**
 * Garrison equipment and wave tier derived from a PoI's available supplies.
 */
public enum GarrisonTier {
    TIER_0(0),
    TIER_1(1),
    TIER_2(2),
    TIER_3(3);

    private final int level;

    GarrisonTier(int level) {
        this.level = level;
    }

    public int level() {
        return level;
    }
}
