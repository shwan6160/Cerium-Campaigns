package com.cerium.campaigns.storage;

import com.cerium.campaigns.core.model.BannerLayer;
import com.cerium.campaigns.core.model.BlockCoord;
import com.cerium.campaigns.core.model.Campaign;
import com.cerium.campaigns.core.model.CampaignConfig;
import com.cerium.campaigns.core.model.CampaignState;
import com.cerium.campaigns.core.model.ConquestPoint;
import com.cerium.campaigns.core.model.GameMode;
import com.cerium.campaigns.core.model.PoI;
import com.cerium.campaigns.core.model.PoIRole;
import com.cerium.campaigns.core.model.SupplyStock;
import com.cerium.campaigns.core.model.Team;
import com.cerium.campaigns.core.model.TeamColor;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Explicit DTO-based JSON codec for persistent Campaign data.
 * Avoids reflective serialization of domain internals and guarantees strict
 * separation from volatile runtime state.
 */
public final class CampaignJsonCodec {

    public static final int CURRENT_SCHEMA_VERSION = 1;

    private final Gson gson;

    public CampaignJsonCodec() {
        this.gson = new GsonBuilder()
                .setPrettyPrinting()
                .disableHtmlEscaping()
                .create();
    }

    public String toJson(Campaign campaign) {
        Objects.requireNonNull(campaign, "campaign");
        CampaignDto dto = toDto(campaign);
        return gson.toJson(dto);
    }

    public Campaign fromJson(String json) {
        Objects.requireNonNull(json, "json");
        CampaignDto dto = gson.fromJson(json, CampaignDto.class);
        if (dto == null) {
            throw new JsonParseException("Empty or null campaign JSON");
        }
        return fromDto(dto);
    }

    private CampaignDto toDto(Campaign campaign) {
        CampaignDto dto = new CampaignDto();
        dto.schemaVersion = CURRENT_SCHEMA_VERSION;
        dto.id = campaign.id();
        dto.mode = campaign.mode().id();
        dto.state = toStateDto(campaign.state());
        dto.config = toConfigDto(campaign.config());

        dto.teams = new ArrayList<>();
        for (Team team : campaign.teams().values()) {
            dto.teams.add(toTeamDto(team));
        }

        dto.pois = new ArrayList<>();
        for (PoI poi : campaign.pois().values()) {
            dto.pois.add(toPoIDto(poi));
        }
        return dto;
    }

    private Campaign fromDto(CampaignDto dto) {
        if (dto.schemaVersion > CURRENT_SCHEMA_VERSION) {
            throw new JsonParseException("Unsupported campaign schemaVersion: " + dto.schemaVersion);
        }
        GameMode mode = GameMode.fromId(dto.mode)
                .orElseThrow(() -> new JsonParseException("Unknown game mode: " + dto.mode));
        CampaignState state = fromStateDto(dto.state);
        CampaignConfig config = dto.config != null ? fromConfigDto(dto.config) : CampaignConfig.DEFAULT;

        List<Team> teams = new ArrayList<>();
        if (dto.teams != null) {
            for (TeamDto teamDto : dto.teams) {
                teams.add(fromTeamDto(teamDto));
            }
        }

        List<PoI> pois = new ArrayList<>();
        if (dto.pois != null) {
            for (PoIDto poiDto : dto.pois) {
                pois.add(fromPoIDto(poiDto));
            }
        }

        return new Campaign(dto.id, mode, state, config, teams, pois);
    }

    private static StateDto toStateDto(CampaignState state) {
        StateDto dto = new StateDto();
        switch (state) {
            case CampaignState.Idle _ -> {
                dto.type = CampaignState.Idle.ID;
                dto.timestampEpoch = 0L;
            }
            case CampaignState.Active active -> {
                dto.type = CampaignState.Active.ID;
                dto.timestampEpoch = active.startedAtEpoch();
            }
            case CampaignState.Paused paused -> {
                dto.type = CampaignState.Paused.ID;
                dto.timestampEpoch = paused.pausedAtEpoch();
            }
        }
        return dto;
    }

    private static CampaignState fromStateDto(StateDto dto) {
        if (dto == null || dto.type == null) {
            return new CampaignState.Idle();
        }
        return switch (dto.type) {
            case CampaignState.Idle.ID -> new CampaignState.Idle();
            case CampaignState.Active.ID -> new CampaignState.Active(dto.timestampEpoch);
            case CampaignState.Paused.ID -> new CampaignState.Paused(dto.timestampEpoch);
            default -> throw new JsonParseException("Unknown campaign state type: " + dto.type);
        };
    }

    private static ConfigDto toConfigDto(CampaignConfig config) {
        ConfigDto dto = new ConfigDto();
        dto.defaultPoiRadius = config.defaultPoiRadius();
        dto.captureDurationSeconds = config.captureDurationSeconds();
        dto.truceDurationSeconds = config.truceDurationSeconds();
        dto.baseFoodUpkeepPerInterval = config.baseFoodUpkeepPerInterval();
        dto.progressiveUpkeepMultiplier = config.progressiveUpkeepMultiplier();
        dto.supplySyncIntervalSeconds = config.supplySyncIntervalSeconds();
        dto.tier1FoodThreshold = config.tier1FoodThreshold();
        dto.tier2IronIngotThreshold = config.tier2IronIngotThreshold();
        dto.tier3IronBlockThreshold = config.tier3IronBlockThreshold();
        return dto;
    }

    private static CampaignConfig fromConfigDto(ConfigDto dto) {
        return new CampaignConfig(
                dto.defaultPoiRadius,
                dto.captureDurationSeconds,
                dto.truceDurationSeconds,
                dto.baseFoodUpkeepPerInterval,
                dto.progressiveUpkeepMultiplier,
                dto.supplySyncIntervalSeconds,
                dto.tier1FoodThreshold,
                dto.tier2IronIngotThreshold,
                dto.tier3IronBlockThreshold
        );
    }

    private static TeamDto toTeamDto(Team team) {
        TeamDto dto = new TeamDto();
        dto.id = team.id();
        dto.displayName = team.displayName();
        dto.color = team.color().id();
        dto.bannerBaseColor = team.bannerBaseColor().id();
        dto.bannerPatterns = new ArrayList<>();
        for (BannerLayer layer : team.bannerPatterns()) {
            BannerLayerDto layerDto = new BannerLayerDto();
            layerDto.patternId = layer.patternId();
            layerDto.color = layer.color().id();
            dto.bannerPatterns.add(layerDto);
        }
        dto.members = new ArrayList<>();
        for (UUID member : team.members()) {
            dto.members.add(member.toString());
        }
        return dto;
    }

    private static Team fromTeamDto(TeamDto dto) {
        TeamColor color = TeamColor.fromId(dto.color)
                .orElseThrow(() -> new JsonParseException("Unknown team color: " + dto.color));
        TeamColor bannerBase = dto.bannerBaseColor != null
                ? TeamColor.fromId(dto.bannerBaseColor).orElse(color)
                : color;

        List<BannerLayer> patterns = new ArrayList<>();
        if (dto.bannerPatterns != null) {
            for (BannerLayerDto layerDto : dto.bannerPatterns) {
                TeamColor layerColor = TeamColor.fromId(layerDto.color)
                        .orElseThrow(() -> new JsonParseException("Unknown banner layer color: " + layerDto.color));
                patterns.add(new BannerLayer(layerDto.patternId, layerColor));
            }
        }

        Set<UUID> members = new LinkedHashSet<>();
        if (dto.members != null) {
            for (String uuidStr : dto.members) {
                members.add(UUID.fromString(uuidStr));
            }
        }
        return new Team(dto.id, dto.displayName, color, bannerBase, patterns, members);
    }

    private PoIDto toPoIDto(PoI poi) {
        PoIDto dto = new PoIDto();
        dto.id = poi.id();
        dto.name = poi.name();
        dto.center = toCoordDto(poi.center());
        dto.radius = poi.radius();
        dto.roles = new ArrayList<>();
        for (PoIRole role : poi.roles()) {
            dto.roles.add(toRoleDto(role));
        }
        return dto;
    }

    private PoI fromPoIDto(PoIDto dto) {
        BlockCoord center = fromCoordDto(dto.center);
        List<PoIRole> roles = new ArrayList<>();
        if (dto.roles != null) {
            for (RoleDto roleDto : dto.roles) {
                roles.add(fromRoleDto(roleDto));
            }
        }
        return new PoI(dto.id, dto.name, center, dto.radius, roles);
    }

    private RoleDto toRoleDto(PoIRole role) {
        RoleDto dto = new RoleDto();
        dto.type = role.roleType();
        dto.data = switch (role) {
            case ConquestPoint cp -> {
                ConquestPointDto cpDto = new ConquestPointDto();
                cpDto.ownerTeamId = cp.ownerTeamId().orElse(null);
                cpDto.supplyChests = new ArrayList<>();
                for (BlockCoord chest : cp.supplyChests()) {
                    cpDto.supplyChests.add(toCoordDto(chest));
                }
                cpDto.supplyStock = toSupplyDto(cp.supplyStock());
                cpDto.truceUntilEpoch = cp.truceUntilEpoch();
                yield gson.toJsonTree(cpDto);
            }
        };
        return dto;
    }

    private PoIRole fromRoleDto(RoleDto dto) {
        if (dto == null || dto.type == null) {
            throw new JsonParseException("Missing PoI role type");
        }
        return switch (dto.type) {
            case ConquestPoint.TYPE_ID -> {
                ConquestPointDto cpDto = dto.data != null
                        ? gson.fromJson(dto.data, ConquestPointDto.class)
                        : new ConquestPointDto();
                List<BlockCoord> chests = new ArrayList<>();
                if (cpDto.supplyChests != null) {
                    for (CoordDto chestDto : cpDto.supplyChests) {
                        chests.add(fromCoordDto(chestDto));
                    }
                }
                SupplyStock stock = cpDto.supplyStock != null
                        ? new SupplyStock(cpDto.supplyStock.foodPoints, cpDto.supplyStock.ironIngots, cpDto.supplyStock.ironBlocks)
                        : SupplyStock.ZERO;
                yield new ConquestPoint(cpDto.ownerTeamId, chests, stock, cpDto.truceUntilEpoch);
            }
            default -> throw new JsonParseException("Unknown PoI role type: " + dto.type);
        };
    }

    private static CoordDto toCoordDto(BlockCoord coord) {
        CoordDto dto = new CoordDto();
        dto.dimension = coord.dimension();
        dto.x = coord.x();
        dto.y = coord.y();
        dto.z = coord.z();
        return dto;
    }

    private static BlockCoord fromCoordDto(CoordDto dto) {
        if (dto == null) {
            throw new JsonParseException("Missing coordinate");
        }
        return new BlockCoord(dto.dimension, dto.x, dto.y, dto.z);
    }

    private static SupplyDto toSupplyDto(SupplyStock stock) {
        SupplyDto dto = new SupplyDto();
        dto.foodPoints = stock.foodPoints();
        dto.ironIngots = stock.ironIngots();
        dto.ironBlocks = stock.ironBlocks();
        return dto;
    }

    // --- Internal JSON DTOs ---

    private static final class CampaignDto {
        int schemaVersion;
        String id;
        String mode;
        StateDto state;
        ConfigDto config;
        List<TeamDto> teams;
        List<PoIDto> pois;
    }

    private static final class StateDto {
        String type;
        long timestampEpoch;
    }

    private static final class ConfigDto {
        int defaultPoiRadius;
        int captureDurationSeconds;
        long truceDurationSeconds;
        double baseFoodUpkeepPerInterval;
        double progressiveUpkeepMultiplier;
        int supplySyncIntervalSeconds;
        double tier1FoodThreshold;
        int tier2IronIngotThreshold;
        int tier3IronBlockThreshold;
    }

    private static final class TeamDto {
        String id;
        String displayName;
        String color;
        String bannerBaseColor;
        List<BannerLayerDto> bannerPatterns;
        List<String> members;
    }

    private static final class BannerLayerDto {
        String patternId;
        String color;
    }

    private static final class PoIDto {
        String id;
        String name;
        CoordDto center;
        int radius;
        List<RoleDto> roles;
    }

    private static final class RoleDto {
        String type;
        JsonElement data;
    }

    private static final class ConquestPointDto {
        String ownerTeamId;
        List<CoordDto> supplyChests;
        SupplyDto supplyStock;
        long truceUntilEpoch;
    }

    private static final class CoordDto {
        String dimension;
        int x;
        int y;
        int z;
    }

    private static final class SupplyDto {
        double foodPoints;
        int ironIngots;
        int ironBlocks;
    }
}
