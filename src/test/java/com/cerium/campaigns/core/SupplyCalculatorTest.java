package com.cerium.campaigns.core;

import com.cerium.campaigns.core.logic.SupplyCalculator;
import com.cerium.campaigns.core.model.CampaignConfig;
import com.cerium.campaigns.core.model.GarrisonTier;
import com.cerium.campaigns.core.model.SupplyStock;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SupplyCalculatorTest {

    @Test
    void determinesGarrisonTierFromSupplies() {
        CampaignConfig cfg = CampaignConfig.DEFAULT;

        assertEquals(GarrisonTier.TIER_0, SupplyCalculator.determineTier(new SupplyStock(10.0, 64, 10), cfg));
        assertEquals(GarrisonTier.TIER_1, SupplyCalculator.determineTier(new SupplyStock(25.0, 4, 0), cfg));
        assertEquals(GarrisonTier.TIER_2, SupplyCalculator.determineTier(new SupplyStock(25.0, 16, 0), cfg));
        assertEquals(GarrisonTier.TIER_2, SupplyCalculator.determineTier(new SupplyStock(25.0, 0, 2), cfg));
        assertEquals(GarrisonTier.TIER_3, SupplyCalculator.determineTier(new SupplyStock(25.0, 0, 4), cfg));
    }

    @Test
    void progressiveUpkeepScalesWithOwnedPoiCount() {
        CampaignConfig cfg = CampaignConfig.DEFAULT; // base 20.0, multiplier 0.25

        assertEquals(0.0, SupplyCalculator.calculateFoodUpkeepPerPoi(0, cfg), 1e-6);
        assertEquals(20.0, SupplyCalculator.calculateFoodUpkeepPerPoi(1, cfg), 1e-6);
        assertEquals(25.0, SupplyCalculator.calculateFoodUpkeepPerPoi(2, cfg), 1e-6);
        assertEquals(30.0, SupplyCalculator.calculateFoodUpkeepPerPoi(3, cfg), 1e-6);
    }

    @Test
    void captureSplitsSuppliesFiftyFifty() {
        SupplyStock stock = new SupplyStock(100.0, 15, 5);
        SupplyCalculator.CaptureLootSplit split = SupplyCalculator.splitOnCapture(stock);

        assertEquals(new SupplyStock(50.0, 7, 2), split.looted());
        assertEquals(new SupplyStock(50.0, 8, 3), split.burned());
    }

    @Test
    void foodPointsCalculation() {
        assertEquals(20.8 * 3, SupplyCalculator.foodPointsForItem(8, 12.8f, 3), 1e-5);
        assertEquals(0.0, SupplyCalculator.foodPointsForItem(0, 0f, 10), 1e-6);
    }
}
