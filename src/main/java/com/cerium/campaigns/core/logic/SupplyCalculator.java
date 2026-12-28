package com.cerium.campaigns.core.logic;

import com.cerium.campaigns.core.model.CampaignConfig;
import com.cerium.campaigns.core.model.GarrisonTier;
import com.cerium.campaigns.core.model.SupplyStock;

import java.util.Objects;

/**
 * Pure domain calculations for PoI supplies, garrison tier, progressive upkeep, and capture loot split.
 */
public final class SupplyCalculator {

    private SupplyCalculator() {
    }

    /**
     * Converts vanilla food nutrition and saturation into supply food points.
     * Vanilla saturation restoration is (nutrition * saturationModifier * 2.0), so
     * callers may pass nutrition and effective saturation directly.
     */
    public static double foodPointsForItem(int nutrition, float saturation, int count) {
        if (count <= 0 || nutrition <= 0) {
            return 0.0;
        }
        double perItem = nutrition + Math.max(0.0, saturation);
        return perItem * count;
    }

    /**
     * Determines the active garrison tier from current PoI supplies and config thresholds.
     * - TIER_0: insufficient food
     * - TIER_1: food only
     * - TIER_2: food + iron ingots (or equivalent iron blocks)
     * - TIER_3: food + iron blocks
     */
    public static GarrisonTier determineTier(SupplyStock stock, CampaignConfig config) {
        Objects.requireNonNull(stock, "stock");
        Objects.requireNonNull(config, "config");

        if (stock.foodPoints() < config.tier1FoodThreshold() || stock.foodPoints() <= 0.0) {
            return GarrisonTier.TIER_0;
        }
        if (stock.ironBlocks() >= config.tier3IronBlockThreshold()) {
            return GarrisonTier.TIER_3;
        }
        int totalIngotEquivalent = stock.ironIngots() + (stock.ironBlocks() * 9);
        if (totalIngotEquivalent >= config.tier2IronIngotThreshold()) {
            return GarrisonTier.TIER_2;
        }
        return GarrisonTier.TIER_1;
    }

    /**
     * Progressive food upkeep per PoI based on total PoIs owned by the same team.
     * Formula: baseUpkeep * (1 + multiplier * max(0, ownedPoiCount - 1))
     */
    public static double calculateFoodUpkeepPerPoi(int ownedPoiCount, CampaignConfig config) {
        Objects.requireNonNull(config, "config");
        if (ownedPoiCount <= 0) {
            return 0.0;
        }
        double factor = 1.0 + config.progressiveUpkeepMultiplier() * Math.max(0, ownedPoiCount - 1);
        return config.baseFoodUpkeepPerInterval() * factor;
    }

    /**
     * Splits a captured PoI's remaining supply stock: 50% burned, 50% looted by the victor.
     */
    public static CaptureLootSplit splitOnCapture(SupplyStock current) {
        Objects.requireNonNull(current, "current");
        double lootFood = current.foodPoints() * 0.5;
        int lootIngots = current.ironIngots() / 2;
        int lootBlocks = current.ironBlocks() / 2;

        SupplyStock looted = new SupplyStock(lootFood, lootIngots, lootBlocks);
        SupplyStock burned = new SupplyStock(
                current.foodPoints() - lootFood,
                current.ironIngots() - lootIngots,
                current.ironBlocks() - lootBlocks
        );
        return new CaptureLootSplit(looted, burned);
    }

    public record CaptureLootSplit(SupplyStock looted, SupplyStock burned) {
    }
}
