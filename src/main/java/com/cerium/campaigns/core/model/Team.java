package com.cerium.campaigns.core.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Persistent faction/team model belonging to a Campaign.
 */
public final class Team {

    public static final Pattern ID_PATTERN = Pattern.compile("[a-z0-9_-]{1,32}");

    private final String id;
    private String displayName;
    private TeamColor color;
    private TeamColor bannerBaseColor;
    private final List<BannerLayer> bannerPatterns;
    private final Set<UUID> members;

    public Team(
            String id,
            String displayName,
            TeamColor color,
            TeamColor bannerBaseColor,
            List<BannerLayer> bannerPatterns,
            Set<UUID> members
    ) {
        this.id = validateId(id);
        this.displayName = requireNonBlank(displayName, "displayName");
        this.color = Objects.requireNonNull(color, "color");
        this.bannerBaseColor = bannerBaseColor != null ? bannerBaseColor : color;
        this.bannerPatterns = new ArrayList<>(bannerPatterns != null ? bannerPatterns : List.of());
        this.members = new LinkedHashSet<>(members != null ? members : Set.of());
    }

    public static Team create(String id, String displayName, TeamColor color) {
        return new Team(id, displayName, color, color, List.of(), Set.of());
    }

    public static String validateId(String id) {
        Objects.requireNonNull(id, "team id");
        if (!ID_PATTERN.matcher(id).matches()) {
            throw new IllegalArgumentException("Invalid team id (expected [a-z0-9_-]{1,32}): " + id);
        }
        return id;
    }

    private static String requireNonBlank(String value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    void setDisplayName(String displayName) {
        this.displayName = requireNonBlank(displayName, "displayName");
    }

    public TeamColor color() {
        return color;
    }

    void setColor(TeamColor color) {
        this.color = Objects.requireNonNull(color, "color");
    }

    public TeamColor bannerBaseColor() {
        return bannerBaseColor;
    }

    public List<BannerLayer> bannerPatterns() {
        return Collections.unmodifiableList(bannerPatterns);
    }

    void setBanner(TeamColor baseColor, List<BannerLayer> patterns) {
        this.bannerBaseColor = Objects.requireNonNull(baseColor, "baseColor");
        this.bannerPatterns.clear();
        if (patterns != null) {
            this.bannerPatterns.addAll(patterns);
        }
    }

    public Set<UUID> members() {
        return Collections.unmodifiableSet(members);
    }

    public boolean hasMember(UUID playerId) {
        return playerId != null && members.contains(playerId);
    }

    boolean addMember(UUID playerId) {
        return members.add(Objects.requireNonNull(playerId, "playerId"));
    }

    boolean removeMember(UUID playerId) {
        return playerId != null && members.remove(playerId);
    }
}
