package com.cerium.campaigns.core.model;

import java.util.Locale;
import java.util.Optional;

/**
 * Campaign game mode algebraic data type.
 */
public sealed interface GameMode permits GameMode.Conquest {

    String id();

    record Conquest() implements GameMode {
        public static final String ID = "conquest";

        @Override
        public String id() {
            return ID;
        }
    }

    static Optional<GameMode> fromId(String id) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        return switch (id.trim().toLowerCase(Locale.ROOT)) {
            case Conquest.ID -> Optional.of(new Conquest());
            default -> Optional.empty();
        };
    }
}
