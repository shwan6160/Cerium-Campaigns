package com.cerium.campaigns.virtual;

import com.cerium.campaigns.core.CampaignManager;
import com.cerium.campaigns.core.logic.SupplyCalculator;
import com.cerium.campaigns.core.model.BlockCoord;
import com.cerium.campaigns.core.model.Campaign;
import com.cerium.campaigns.core.model.ConquestPoint;
import com.cerium.campaigns.core.model.GarrisonTier;
import com.cerium.campaigns.core.model.PoI;
import com.cerium.campaigns.core.model.Team;
import com.cerium.campaigns.core.model.TeamColor;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Synchronizes VirtualBeaconDisplay instances with all PoIs managed by CampaignManager.
 */
public final class PoIBeaconRenderer {

    public record PoiKey(String campaignId, String poiId) {
        public PoiKey {
            Objects.requireNonNull(campaignId, "campaignId");
            Objects.requireNonNull(poiId, "poiId");
        }
    }

    public record CaptureOverlay(TeamColor attackerColor, double captureProgress, boolean contested) {
    }

    private final VirtualEntityManager entityManager;
    private final Map<PoiKey, VirtualBeaconDisplay> beacons = new LinkedHashMap<>();
    private final Map<PoiKey, CaptureOverlay> captureOverlays = new LinkedHashMap<>();

    private boolean blinkPhase = false;

    public PoIBeaconRenderer(VirtualEntityManager entityManager) {
        this.entityManager = Objects.requireNonNull(entityManager, "entityManager");
    }

    public void setCaptureOverlay(String campaignId, String poiId, CaptureOverlay overlay) {
        PoiKey key = new PoiKey(campaignId, poiId);
        if (overlay == null) {
            captureOverlays.remove(key);
        } else {
            captureOverlays.put(key, overlay);
        }
    }

    public void clearCaptureOverlay(String campaignId, String poiId) {
        captureOverlays.remove(new PoiKey(campaignId, poiId));
    }

    public void toggleBlinkPhase() {
        this.blinkPhase = !this.blinkPhase;
    }

    public void sync(MinecraftServer server, CampaignManager campaignManager) {
        long nowEpoch = Instant.now().getEpochSecond();
        Set<PoiKey> activeKeys = new HashSet<>();

        for (Campaign campaign : campaignManager.campaigns()) {
            for (PoI poi : campaign.pois().values()) {
                PoiKey key = new PoiKey(campaign.id(), poi.id());
                activeKeys.add(key);

                VirtualBeaconDisplay existing = beacons.get(key);
                if (existing != null && !existing.center().equals(poi.center())) {
                    existing.destroy(entityManager, server);
                    beacons.remove(key);
                    existing = null;
                }

                if (existing == null) {
                    ServerLevel level = resolveLevel(server, poi.center());
                    if (level == null) {
                        continue;
                    }
                    existing = VirtualBeaconDisplay.create(level, poi.center(), entityManager);
                    beacons.put(key, existing);
                }

                BeaconVisualState visualState = buildVisualState(campaign, poi, captureOverlays.get(key), nowEpoch);
                existing.applyState(visualState, blinkPhase);
            }
        }

        // Remove beacons for deleted PoIs or campaigns
        beacons.entrySet().removeIf(entry -> {
            if (!activeKeys.contains(entry.getKey())) {
                entry.getValue().destroy(entityManager, server);
                captureOverlays.remove(entry.getKey());
                return true;
            }
            return false;
        });
    }

    public void clear(MinecraftServer server) {
        for (VirtualBeaconDisplay display : beacons.values()) {
            display.destroy(entityManager, server);
        }
        beacons.clear();
        captureOverlays.clear();
    }

    private static BeaconVisualState buildVisualState(
            Campaign campaign,
            PoI poi,
            CaptureOverlay overlay,
            long nowEpoch
    ) {
        ConquestPoint cp = poi.conquestPoint().orElse(null);
        Team owner = cp != null ? cp.ownerTeamId().flatMap(campaign::getTeam).orElse(null) : null;
        TeamColor ownerColor = owner != null ? owner.color() : null;
        String ownerName = owner != null ? owner.displayName() : null;

        boolean lowSupply = cp != null && owner != null
                && SupplyCalculator.determineTier(cp.supplyStock(), campaign.config()) == GarrisonTier.TIER_0;
        boolean inTruce = cp != null && cp.isInTruce(nowEpoch);

        TeamColor attackerColor = overlay != null ? overlay.attackerColor() : null;
        double captureProgress = overlay != null ? overlay.captureProgress() : 0.0;
        boolean contested = overlay != null && overlay.contested();

        return new BeaconVisualState(
                poi.name(),
                ownerName,
                ownerColor,
                attackerColor,
                captureProgress,
                contested,
                lowSupply,
                inTruce
        );
    }

    private static ServerLevel resolveLevel(MinecraftServer server, BlockCoord coord) {
        Identifier id = Identifier.tryParse(coord.dimension());
        if (id == null) {
            return null;
        }
        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, id);
        return server.getLevel(key);
    }
}
