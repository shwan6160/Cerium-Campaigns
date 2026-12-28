package com.cerium.campaigns.core.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Persistent Point of Interest (capture objective) model.
 * Volatile combat state (capture gauge, spawned garrison UUIDs, boss bars) is intentionally excluded.
 */
public final class PoI {

    public static final Pattern ID_PATTERN = Pattern.compile("[a-z0-9_-]{1,32}");

    private final String id;
    private String name;
    private BlockCoord center;
    private int radius;
    private String ownerTeamId; // nullable: null means neutral
    private final List<BlockCoord> supplyChests;
    private SupplyStock supplyStock;
    private long truceUntilEpoch;

    public PoI(
            String id,
            String name,
            BlockCoord center,
            int radius,
            String ownerTeamId,
            List<BlockCoord> supplyChests,
            SupplyStock supplyStock,
            long truceUntilEpoch
    ) {
        this.id = validateId(id);
        this.name = requireNonBlank(name, "name");
        this.center = Objects.requireNonNull(center, "center");
        if (radius <= 0) {
            throw new IllegalArgumentException("radius must be > 0");
        }
        this.radius = radius;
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

    public static PoI create(String id, String name, BlockCoord center, int radius) {
        return new PoI(id, name, center, radius, null, List.of(), SupplyStock.ZERO, 0L);
    }

    public static String validateId(String id) {
        Objects.requireNonNull(id, "poi id");
        if (!ID_PATTERN.matcher(id).matches()) {
            throw new IllegalArgumentException("Invalid PoI id (expected [a-z0-9_-]{1,32}): " + id);
        }
        return id;
    }

    private static String requireNonBlank(String value, String fieldName) {
        Objects.requireNonNull(value, fieldName);
        if (value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        return value;
    }

    public String id() {
        return id;
    }

    public String name() {
        return name;
    }

    void setName(String name) {
        this.name = requireNonBlank(name, "name");
    }

    public BlockCoord center() {
        return center;
    }

    void setCenter(BlockCoord center) {
        this.center = Objects.requireNonNull(center, "center");
    }

    public int radius() {
        return radius;
    }

    void setRadius(int radius) {
        if (radius <= 0) {
            throw new IllegalArgumentException("radius must be > 0");
        }
        this.radius = radius;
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

    public boolean isWithinHorizontalRadius(String dimension, double x, double z) {
        if (!center.dimension().equals(dimension)) {
            return false;
        }
        return center.horizontalDistanceSquared(x, z) <= (double) radius * radius;
    }

    public boolean isBlockWithinRadius(BlockCoord coord) {
        if (!center.sameDimension(coord)) {
            return false;
        }
        return center.horizontalDistanceSquared(coord.x(), coord.z()) <= (double) radius * radius;
    }
}
