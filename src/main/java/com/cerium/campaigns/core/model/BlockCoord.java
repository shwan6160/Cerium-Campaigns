package com.cerium.campaigns.core.model;

import java.util.Objects;

/**
 * Platform-independent block coordinate including dimension identifier (e.g. "minecraft:overworld").
 */
public record BlockCoord(String dimension, int x, int y, int z) {

    public BlockCoord {
        Objects.requireNonNull(dimension, "dimension");
        if (dimension.isBlank()) {
            throw new IllegalArgumentException("dimension must not be blank");
        }
    }

    public boolean sameDimension(BlockCoord other) {
        return other != null && this.dimension.equals(other.dimension);
    }

    public double horizontalDistanceSquared(int otherX, int otherZ) {
        double dx = this.x - otherX;
        double dz = this.z - otherZ;
        return dx * dx + dz * dz;
    }

    public double horizontalDistanceSquared(double otherX, double otherZ) {
        double dx = (this.x + 0.5) - otherX;
        double dz = (this.z + 0.5) - otherZ;
        return dx * dx + dz * dz;
    }

    public double distanceSquared(BlockCoord other) {
        if (!sameDimension(other)) {
            return Double.POSITIVE_INFINITY;
        }
        double dx = this.x - other.x;
        double dy = this.y - other.y;
        double dz = this.z - other.z;
        return dx * dx + dy * dy + dz * dz;
    }
}
