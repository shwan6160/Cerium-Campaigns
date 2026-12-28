package com.cerium.campaigns.core.model;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Persistent aggregate root for a campaign.
 * All state mutations flow through this class so the dirty flag is accurately maintained.
 */
public final class Campaign {

    public static final Pattern ID_PATTERN = Pattern.compile("[a-z0-9_-]{1,48}");

    private final String id;
    private final GameMode mode;
    private CampaignState state;
    private CampaignConfig config;
    private final Map<String, Team> teams;
    private final Map<String, PoI> pois;

    private transient boolean dirty;

    public Campaign(
            String id,
            GameMode mode,
            CampaignState state,
            CampaignConfig config,
            Collection<Team> teams,
            Collection<PoI> pois
    ) {
        this.id = validateId(id);
        this.mode = Objects.requireNonNull(mode, "mode");
        this.state = Objects.requireNonNull(state, "state");
        this.config = config != null ? config : CampaignConfig.DEFAULT;
        this.teams = new LinkedHashMap<>();
        if (teams != null) {
            for (Team team : teams) {
                Objects.requireNonNull(team, "team");
                this.teams.put(team.id(), team);
            }
        }
        this.pois = new LinkedHashMap<>();
        if (pois != null) {
            for (PoI poi : pois) {
                Objects.requireNonNull(poi, "poi");
                this.pois.put(poi.id(), poi);
            }
        }
        this.dirty = false;
    }

    public static Campaign create(String id, GameMode mode) {
        Campaign campaign = new Campaign(id, mode, new CampaignState.Idle(), CampaignConfig.DEFAULT, List.of(), List.of());
        campaign.markDirty();
        return campaign;
    }

    public static String validateId(String id) {
        Objects.requireNonNull(id, "campaign id");
        if (!ID_PATTERN.matcher(id).matches()) {
            throw new IllegalArgumentException("Invalid campaign id (expected [a-z0-9_-]{1,48}): " + id);
        }
        return id;
    }

    public String id() {
        return id;
    }

    public GameMode mode() {
        return mode;
    }

    public CampaignState state() {
        return state;
    }

    public boolean isActive() {
        return state instanceof CampaignState.Active;
    }

    public CampaignConfig config() {
        return config;
    }

    public boolean isDirty() {
        return dirty;
    }

    public void markDirty() {
        this.dirty = true;
    }

    public void clearDirty() {
        this.dirty = false;
    }

    // --- Lifecycle transitions ---

    public boolean start(long nowEpoch) {
        return switch (state) {
            case CampaignState.Active _ -> false;
            case CampaignState.Idle _, CampaignState.Paused _ -> {
                this.state = new CampaignState.Active(nowEpoch);
                markDirty();
                yield true;
            }
        };
    }

    public boolean pause(long nowEpoch) {
        return switch (state) {
            case CampaignState.Active _ -> {
                this.state = new CampaignState.Paused(nowEpoch);
                markDirty();
                yield true;
            }
            case CampaignState.Idle _, CampaignState.Paused _ -> false;
        };
    }

    public boolean stop() {
        return switch (state) {
            case CampaignState.Idle _ -> false;
            case CampaignState.Active _, CampaignState.Paused _ -> {
                this.state = new CampaignState.Idle();
                markDirty();
                yield true;
            }
        };
    }

    public void updateConfig(CampaignConfig newConfig) {
        Objects.requireNonNull(newConfig, "newConfig");
        if (!this.config.equals(newConfig)) {
            this.config = newConfig;
            markDirty();
        }
    }

    // --- Team management ---

    public Map<String, Team> teams() {
        return Collections.unmodifiableMap(teams);
    }

    public Optional<Team> getTeam(String teamId) {
        return Optional.ofNullable(teams.get(teamId));
    }

    public Optional<Team> findTeamOfPlayer(UUID playerId) {
        if (playerId == null) {
            return Optional.empty();
        }
        for (Team team : teams.values()) {
            if (team.hasMember(playerId)) {
                return Optional.of(team);
            }
        }
        return Optional.empty();
    }

    public Team createTeam(String teamId, String displayName, TeamColor color) {
        Team.validateId(teamId);
        if (teams.containsKey(teamId)) {
            throw new IllegalArgumentException("Team already exists: " + teamId);
        }
        Team team = Team.create(teamId, displayName, color);
        teams.put(teamId, team);
        markDirty();
        return team;
    }

    public boolean removeTeam(String teamId) {
        Team removed = teams.remove(teamId);
        if (removed == null) {
            return false;
        }
        for (PoI poi : pois.values()) {
            poi.conquestPoint().ifPresent(cp -> {
                if (teamId.equals(cp.ownerTeamId().orElse(null))) {
                    cp.setOwnerTeamId(null);
                }
            });
        }
        markDirty();
        return true;
    }

    public boolean joinTeam(String teamId, UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");
        Team target = teams.get(teamId);
        if (target == null) {
            throw new IllegalArgumentException("Unknown team: " + teamId);
        }
        boolean changed = false;
        for (Team existing : teams.values()) {
            if (!existing.id().equals(teamId) && existing.removeMember(playerId)) {
                changed = true;
            }
        }
        if (target.addMember(playerId)) {
            changed = true;
        }
        if (changed) {
            markDirty();
        }
        return changed;
    }

    public boolean leaveTeam(UUID playerId) {
        if (playerId == null) {
            return false;
        }
        boolean changed = false;
        for (Team team : teams.values()) {
            if (team.removeMember(playerId)) {
                changed = true;
            }
        }
        if (changed) {
            markDirty();
        }
        return changed;
    }

    public void setTeamColor(String teamId, TeamColor color) {
        Team team = requireTeam(teamId);
        if (team.color() != color) {
            team.setColor(color);
            markDirty();
        }
    }

    public void setTeamBanner(String teamId, TeamColor baseColor, List<BannerLayer> patterns) {
        Team team = requireTeam(teamId);
        team.setBanner(baseColor, patterns);
        markDirty();
    }

    // --- PoI management ---

    public Map<String, PoI> pois() {
        return Collections.unmodifiableMap(pois);
    }

    public Optional<PoI> getPoI(String poiId) {
        return Optional.ofNullable(pois.get(poiId));
    }

    public PoI addPoI(String poiId, String name, BlockCoord center, int radius) {
        PoIRole defaultRole = switch (mode) {
            case GameMode.Conquest _ -> ConquestPoint.createNeutral();
        };
        return addPoI(poiId, name, center, radius, List.of(defaultRole));
    }

    public PoI addPoI(String poiId, String name, BlockCoord center, int radius, Collection<? extends PoIRole> roles) {
        PoI.validateId(poiId);
        if (pois.containsKey(poiId)) {
            throw new IllegalArgumentException("PoI already exists: " + poiId);
        }
        PoI poi = new PoI(poiId, name, center, radius, roles);
        pois.put(poiId, poi);
        markDirty();
        return poi;
    }

    public boolean removePoI(String poiId) {
        if (pois.remove(poiId) != null) {
            markDirty();
            return true;
        }
        return false;
    }

    public void attachPoIRole(String poiId, PoIRole role) {
        PoI poi = requirePoI(poiId);
        poi.putRole(role);
        markDirty();
    }

    public boolean removePoIRole(String poiId, Class<? extends PoIRole> roleClass) {
        PoI poi = requirePoI(poiId);
        if (poi.removeRole(roleClass)) {
            markDirty();
            return true;
        }
        return false;
    }

    // --- ConquestPoint role mutations ---

    public void setPoIOwner(String poiId, String teamId) {
        ConquestPoint cp = requireConquestPoint(poiId);
        if (teamId != null && !teams.containsKey(teamId)) {
            throw new IllegalArgumentException("Unknown team: " + teamId);
        }
        if (!Objects.equals(cp.ownerTeamId().orElse(null), teamId)) {
            cp.setOwnerTeamId(teamId);
            markDirty();
        }
    }

    public boolean addSupplyChest(String poiId, BlockCoord chestCoord) {
        PoI poi = requirePoI(poiId);
        ConquestPoint cp = requireConquestPoint(poi);
        if (!poi.isBlockWithinRadius(chestCoord)) {
            throw new IllegalArgumentException("Supply chest is outside PoI radius: " + chestCoord);
        }
        if (cp.addSupplyChest(chestCoord)) {
            markDirty();
            return true;
        }
        return false;
    }

    public boolean removeSupplyChest(String poiId, BlockCoord chestCoord) {
        ConquestPoint cp = requireConquestPoint(poiId);
        if (cp.removeSupplyChest(chestCoord)) {
            markDirty();
            return true;
        }
        return false;
    }

    public void setPoISupplyStock(String poiId, SupplyStock stock) {
        ConquestPoint cp = requireConquestPoint(poiId);
        if (!cp.supplyStock().equals(stock)) {
            cp.setSupplyStock(stock);
            markDirty();
        }
    }

    public void setPoITruce(String poiId, long truceUntilEpoch) {
        ConquestPoint cp = requireConquestPoint(poiId);
        long clamped = Math.max(0L, truceUntilEpoch);
        if (cp.truceUntilEpoch() != clamped) {
            cp.setTruceUntilEpoch(clamped);
            markDirty();
        }
    }

    public int countPoIsOwnedBy(String teamId) {
        if (teamId == null) {
            return 0;
        }
        int count = 0;
        for (PoI poi : pois.values()) {
            Optional<ConquestPoint> cp = poi.conquestPoint();
            if (cp.isPresent() && teamId.equals(cp.get().ownerTeamId().orElse(null))) {
                count++;
            }
        }
        return count;
    }

    private Team requireTeam(String teamId) {
        Team team = teams.get(teamId);
        if (team == null) {
            throw new IllegalArgumentException("Unknown team: " + teamId);
        }
        return team;
    }

    private PoI requirePoI(String poiId) {
        PoI poi = pois.get(poiId);
        if (poi == null) {
            throw new IllegalArgumentException("Unknown PoI: " + poiId);
        }
        return poi;
    }

    private ConquestPoint requireConquestPoint(String poiId) {
        return requireConquestPoint(requirePoI(poiId));
    }

    private static ConquestPoint requireConquestPoint(PoI poi) {
        return poi.conquestPoint()
                .orElseThrow(() -> new IllegalStateException("PoI '" + poi.id() + "' does not have a ConquestPoint role"));
    }
}
