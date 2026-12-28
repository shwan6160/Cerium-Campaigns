package com.cerium.campaigns.core.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * CONQUEST game mode role data for a PoI: ownership, linked supply chests,
 * accumulated supply stock, and post-capture truce expiration.
 */
public final class ConquestPoint implements PoIRole {

    public static final String TYPE_ID = "conquest_point";

    private String ownerTeamId; // nullable: null means neutral
    private final List<BlockCoord> supplyChests;
    private SupplyStock supplyStock;
    private long truceUntilEpoch;

    public ConquestPoint(
            String ownerTeamId,
            List<BlockCoord> supplyChests,
            SupplyStock supplyStock,
            long truceUntilEpoch
    ) {
        this.ownerTeamId = ownerTeamId;
        this.supplyChests = new ArrayList<>();
        if (supplyChests != null) {
            for (BlockCoord chest : supplyChests) {
                if (chest != null && !this.supplyChests.contains(chest)) {
                    this.supplyChests.add(chest);
                }
            }
        }
        this.supplyStock = supplyStock != null ? supplyStock : SupplyStock.ZERO;
        this.truceUntilEpoch = Math.max(0L, truceUntilEpoch);
    }

    public static ConquestPoint createNeutral() {
        return new ConquestPoint(null, List.of(), SupplyStock.ZERO, 0L);
    }

    @Override
    public String roleType() {
        return TYPE_ID;
    }

    public Optional<String> ownerTeamId() {
        return Optional.ofNullable(ownerTeamId);
    }

    void setOwnerTeamId(String ownerTeamId) {
        this.ownerTeamId = ownerTeamId;
    }

    public List<BlockCoord> supplyChests() {
        return Collections.unmodifiableList(supplyChests);
    }

    boolean addSupplyChest(BlockCoord coord) {
        Objects.requireNonNull(coord, "coord");
        if (supplyChests.contains(coord)) {
            return false;
        }
        return supplyChests.add(coord);
    }

    boolean removeSupplyChest(BlockCoord coord) {
        return coord != null && supplyChests.remove(coord);
    }

    public SupplyStock supplyStock() {
        return supplyStock;
    }

    void setSupplyStock(SupplyStock supplyStock) {
        this.supplyStock = Objects.requireNonNull(supplyStock, "supplyStock");
    }

    public long truceUntilEpoch() {
        return truceUntilEpoch;
    }

    void setTruceUntilEpoch(long truceUntilEpoch) {
        this.truceUntilEpoch = Math.max(0L, truceUntilEpoch);
    }

    public boolean isInTruce(long nowEpoch) {
        return nowEpoch < truceUntilEpoch;
    }
}
