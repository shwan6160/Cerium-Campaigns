package com.cerium.campaigns.core.model;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Mode-independent geographic Point of Interest (identity + spatial bounds).
 * Mode-specific data is attached as PoIRole components (e.g. ConquestPoint).
 * Volatile combat state (capture gauge, spawned garrison UUIDs, boss bars) is excluded.
 */
public final class PoI {

    public static final Pattern ID_PATTERN = Pattern.compile("[a-z0-9_-]{1,32}");

    private final String id;
    private String name;
    private BlockCoord center;
    private int radius;
    private final Map<Class<? extends PoIRole>, PoIRole> roles;

    public PoI(
            String id,
            String name,
            BlockCoord center,
            int radius,
            Collection<? extends PoIRole> roles
    ) {
        this.id = validateId(id);
        this.name = requireNonBlank(name, "name");
        this.center = Objects.requireNonNull(center, "center");
        if (radius <= 0) {
            throw new IllegalArgumentException("radius must be > 0");
        }
        this.radius = radius;
        this.roles = new LinkedHashMap<>();
        if (roles != null) {
            for (PoIRole role : roles) {
                Objects.requireNonNull(role, "role");
                this.roles.put(role.getClass(), role);
            }
        }
    }

    public static PoI create(String id, String name, BlockCoord center, int radius, PoIRole... roles) {
        return new PoI(id, name, center, radius, roles != null ? List.of(roles) : List.of());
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

    public Collection<PoIRole> roles() {
        return Collections.unmodifiableCollection(roles.values());
    }

    public <T extends PoIRole> Optional<T> getRole(Class<T> roleClass) {
        Objects.requireNonNull(roleClass, "roleClass");
        PoIRole role = roles.get(roleClass);
        return roleClass.isInstance(role) ? Optional.of(roleClass.cast(role)) : Optional.empty();
    }

    public boolean hasRole(Class<? extends PoIRole> roleClass) {
        return roles.containsKey(Objects.requireNonNull(roleClass, "roleClass"));
    }

    void putRole(PoIRole role) {
        Objects.requireNonNull(role, "role");
        roles.put(role.getClass(), role);
    }

    boolean removeRole(Class<? extends PoIRole> roleClass) {
        return roles.remove(Objects.requireNonNull(roleClass, "roleClass")) != null;
    }

    public Optional<ConquestPoint> conquestPoint() {
        return getRole(ConquestPoint.class);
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
