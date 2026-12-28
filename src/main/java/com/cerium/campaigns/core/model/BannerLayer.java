package com.cerium.campaigns.core.model;

import java.util.Objects;

/**
 * Pure data representation of a single banner pattern layer.
 * patternId corresponds to a vanilla banner pattern identifier (e.g. "minecraft:cross").
 */
public record BannerLayer(String patternId, TeamColor color) {

    public BannerLayer {
        Objects.requireNonNull(patternId, "patternId");
        Objects.requireNonNull(color, "color");
        if (patternId.isBlank()) {
            throw new IllegalArgumentException("patternId must not be blank");
        }
    }
}
