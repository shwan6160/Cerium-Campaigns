package com.cerium.campaigns.minecraft;

import com.cerium.campaigns.core.CampaignManager;
import com.cerium.campaigns.core.logic.SupplyCalculator;
import com.cerium.campaigns.core.model.BlockCoord;
import com.cerium.campaigns.core.model.Campaign;
import com.cerium.campaigns.core.model.ConquestPoint;
import com.cerium.campaigns.core.model.PoI;
import com.cerium.campaigns.core.model.SupplyStock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.Collections;

/**
 * Reads and deducts food and iron from linked vanilla containers (chests/barrels)
 * without modifying any block NBT. Coordinates are stored purely in campaign JSON.
 */
public final class SupplyChestService {

    public record AbsorptionResult(double foodAdded, int ironIngotsAdded, int ironBlocksAdded, int chestsScanned) {
        public static final AbsorptionResult EMPTY = new AbsorptionResult(0.0, 0, 0, 0);

        public boolean absorbedAnything() {
            return foodAdded > 0.0 || ironIngotsAdded > 0 || ironBlocksAdded > 0;
        }
    }

    private final Map<String, Long> lastSyncSecondByCampaign = new HashMap<>();

    public boolean isValidSupplyContainer(ServerLevel level, BlockPos pos) {
        if (level == null || !level.isLoaded(pos)) {
            return false;
        }
        return resolveContainer(level, pos) != null;
    }

    public AbsorptionResult absorbFromPoI(MinecraftServer server, Campaign campaign, PoI poi) {
        ConquestPoint cp = poi.conquestPoint().orElse(null);
        if (cp == null || cp.supplyChests().isEmpty()) {
            return AbsorptionResult.EMPTY;
        }

        double totalFood = 0.0;
        int totalIngots = 0;
        int totalBlocks = 0;
        int scanned = 0;

        Set<Container> visitedContainers = Collections.newSetFromMap(new IdentityHashMap<>());

        for (BlockCoord coord : cp.supplyChests()) {
            ServerLevel level = resolveLevel(server, coord.dimension());
            if (level == null) {
                continue;
            }
            BlockPos pos = new BlockPos(coord.x(), coord.y(), coord.z());
            if (!level.isLoaded(pos)) {
                continue;
            }
            Container container = resolveContainer(level, pos);
            if (container == null || !markVisited(visitedContainers, container)) {
                continue;
            }

            scanned++;
            boolean modified = false;
            int size = container.getContainerSize();
            for (int slot = 0; slot < size; slot++) {
                ItemStack stack = container.getItem(slot);
                if (stack.isEmpty()) {
                    continue;
                }
                if (stack.is(Items.IRON_INGOT)) {
                    totalIngots += stack.getCount();
                    container.setItem(slot, ItemStack.EMPTY);
                    modified = true;
                } else if (stack.is(Items.IRON_BLOCK)) {
                    totalBlocks += stack.getCount();
                    container.setItem(slot, ItemStack.EMPTY);
                    modified = true;
                } else {
                    FoodProperties food = stack.get(DataComponents.FOOD);
                    if (food != null && food.nutrition() > 0) {
                        double pts = SupplyCalculator.foodPointsForItem(food.nutrition(), food.saturation(), stack.getCount());
                        if (pts > 0.0) {
                            totalFood += pts;
                            container.setItem(slot, ItemStack.EMPTY);
                            modified = true;
                        }
                    }
                }
            }
            if (modified) {
                container.setChanged();
            }
        }

        if (totalFood > 0.0 || totalIngots > 0 || totalBlocks > 0) {
            SupplyStock updated = cp.supplyStock().add(totalFood, totalIngots, totalBlocks);
            campaign.setPoISupplyStock(poi.id(), updated);
        }

        return new AbsorptionResult(totalFood, totalIngots, totalBlocks, scanned);
    }

    /**
     * Periodically called (e.g. once per second) to run supply absorption and progressive upkeep
     * whenever a campaign's configured supplySyncIntervalSeconds elapses.
     */
    public void tickPeriodicSync(MinecraftServer server, CampaignManager manager, long nowEpochSecond) {
        for (Campaign campaign : manager.campaigns()) {
            if (!campaign.isActive()) {
                continue;
            }
            long lastSync = lastSyncSecondByCampaign.getOrDefault(campaign.id(), 0L);
            if (nowEpochSecond - lastSync < campaign.config().supplySyncIntervalSeconds()) {
                continue;
            }
            lastSyncSecondByCampaign.put(campaign.id(), nowEpochSecond);
            runSupplyCycleForCampaign(server, campaign);
        }
    }

    public void runSupplyCycleForCampaign(MinecraftServer server, Campaign campaign) {
        for (PoI poi : campaign.pois().values()) {
            ConquestPoint cp = poi.conquestPoint().orElse(null);
            if (cp == null) {
                continue;
            }
            absorbFromPoI(server, campaign, poi);
            cp.ownerTeamId().ifPresent(ownerId -> {
                int ownedCount = campaign.countPoIsOwnedBy(ownerId);
                double upkeep = SupplyCalculator.calculateFoodUpkeepPerPoi(ownedCount, campaign.config());
                if (upkeep > 0.0 && cp.supplyStock().foodPoints() > 0.0) {
                    campaign.setPoISupplyStock(poi.id(), cp.supplyStock().consumeFood(upkeep));
                }
            });
        }
    }

    /**
     * Absorbs remaining chest items and applies the 50% burned / 50% looted rule on capture.
     */
    public SupplyCalculator.CaptureLootSplit applyCaptureLootSplit(MinecraftServer server, Campaign campaign, PoI poi) {
        ConquestPoint cp = poi.conquestPoint().orElse(null);
        if (cp == null) {
            return new SupplyCalculator.CaptureLootSplit(SupplyStock.ZERO, SupplyStock.ZERO);
        }
        absorbFromPoI(server, campaign, poi);
        SupplyCalculator.CaptureLootSplit split = SupplyCalculator.splitOnCapture(cp.supplyStock());
        campaign.setPoISupplyStock(poi.id(), split.looted());
        return split;
    }

    private static boolean markVisited(Set<Container> visited, Container container) {
        if (container instanceof CompoundContainer compound) {
            // Avoid double-scanning if both halves of a double chest were linked
            boolean added = visited.add(container);
            // CompoundContainer wraps two halves; check if already covered by checking identity of itself
            return added;
        }
        return visited.add(container);
    }

    private static Container resolveContainer(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof ChestBlock chestBlock) {
            return ChestBlock.getContainer(chestBlock, state, level, pos, true);
        }
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof Container container) {
            return container;
        }
        return null;
    }

    private static ServerLevel resolveLevel(MinecraftServer server, String dimensionId) {
        Identifier id = Identifier.tryParse(dimensionId);
        if (id == null) {
            return null;
        }
        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, id);
        return server.getLevel(key);
    }
}
