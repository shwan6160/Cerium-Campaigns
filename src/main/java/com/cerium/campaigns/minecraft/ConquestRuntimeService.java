package com.cerium.campaigns.minecraft;

import com.cerium.campaigns.core.CampaignManager;
import com.cerium.campaigns.core.logic.ConquestCaptureEngine;
import com.cerium.campaigns.core.logic.ConquestCaptureEngine.Event;
import com.cerium.campaigns.core.logic.ConquestCaptureEngine.PoiCaptureState;
import com.cerium.campaigns.core.logic.ConquestCaptureEngine.TickInput;
import com.cerium.campaigns.core.logic.SupplyCalculator;
import com.cerium.campaigns.core.model.Campaign;
import com.cerium.campaigns.core.model.ConquestPoint;
import com.cerium.campaigns.core.model.GameMode;
import com.cerium.campaigns.core.model.PoI;
import com.cerium.campaigns.core.model.Team;
import com.cerium.campaigns.core.model.TeamColor;
import com.cerium.campaigns.virtual.PoIBeaconRenderer;
import com.cerium.campaigns.virtual.PoIBeaconRenderer.CaptureOverlay;
import com.cerium.campaigns.virtual.PoIBeaconRenderer.PoiKey;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import net.minecraft.world.level.Level;

import java.io.IOException;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Volatile runtime coordinator for CONQUEST campaigns:
 * evaluates PoI capture progression, spawns/despawns garrison waves,
 * drives participant BossBars, broadcasts alerts, and updates beacon overlays.
 */
public final class ConquestRuntimeService {

    private static final double BOSSBAR_EXTRA_RANGE = 24.0;

    private final SupplyChestService supplyChestService;
    private final PoIBeaconRenderer beaconRenderer;
    private final GarrisonSpawner garrisonSpawner;

    private final Map<PoiKey, PoiCaptureState> captureStates = new HashMap<>();
    private final Map<PoiKey, ServerBossEvent> bossBars = new HashMap<>();

    public ConquestRuntimeService(
            SupplyChestService supplyChestService,
            PoIBeaconRenderer beaconRenderer,
            GarrisonSpawner garrisonSpawner
    ) {
        this.supplyChestService = Objects.requireNonNull(supplyChestService, "supplyChestService");
        this.beaconRenderer = Objects.requireNonNull(beaconRenderer, "beaconRenderer");
        this.garrisonSpawner = Objects.requireNonNull(garrisonSpawner, "garrisonSpawner");
    }

    public GarrisonSpawner garrisonSpawner() {
        return garrisonSpawner;
    }

    /**
     * Advances all active CONQUEST campaigns by deltaSeconds (typically 1.0s).
     */
    public void tick(MinecraftServer server, CampaignManager manager, double deltaSeconds) {
        long nowEpoch = Instant.now().getEpochSecond();
        Set<PoiKey> activeKeys = new HashSet<>();

        for (Campaign campaign : manager.campaigns()) {
            if (!campaign.isActive() || !(campaign.mode() instanceof GameMode.Conquest)) {
                continue;
            }
            for (PoI poi : campaign.pois().values()) {
                ConquestPoint cp = poi.conquestPoint().orElse(null);
                if (cp == null) {
                    continue;
                }
                PoiKey key = new PoiKey(campaign.id(), poi.id());
                activeKeys.add(key);

                ServerLevel level = resolveLevel(server, poi.center().dimension());
                if (level == null) {
                    continue;
                }

                tickPoi(server, level, manager, campaign, poi, cp, key, nowEpoch, deltaSeconds);
            }
        }

        // Clean up volatile runtime state for stopped/deleted campaigns or removed PoIs
        for (PoiKey staleKey : Set.copyOf(captureStates.keySet())) {
            if (!activeKeys.contains(staleKey)) {
                cleanupPoiRuntime(server, staleKey);
            }
        }
    }

    private void tickPoi(
            MinecraftServer server,
            ServerLevel level,
            CampaignManager manager,
            Campaign campaign,
            PoI poi,
            ConquestPoint cp,
            PoiKey key,
            long nowEpoch,
            double deltaSeconds
    ) {
        Map<String, Integer> presentTeams = collectPresentTeamCounts(level, campaign, poi);
        int aliveGarrison = garrisonSpawner.countAliveInRadius(level, key, poi);

        PoiCaptureState state = captureStates.computeIfAbsent(key, _ -> new PoiCaptureState());
        TickInput input = new TickInput(
                cp.ownerTeamId().orElse(null),
                cp.isInTruce(nowEpoch),
                presentTeams,
                aliveGarrison,
                deltaSeconds,
                campaign.config().captureDurationSeconds()
        );

        List<Event> events = ConquestCaptureEngine.step(state, input);
        for (Event event : events) {
            switch (event) {
                case Event.EngagementStarted started ->
                        handleEngagementStarted(server, level, campaign, poi, cp, started.attackerTeamId());
                case Event.EngagementEnded _ ->
                        handleEngagementEnded(server, key);
                case Event.Captured captured ->
                        handleCaptured(server, manager, campaign, poi, key, captured.previousOwnerTeamId(), captured.newOwnerTeamId(), nowEpoch);
            }
        }

        // Re-check alive garrison count in case a wave just spawned
        int currentGarrison = garrisonSpawner.countAliveInRadius(level, key, poi);
        updateBeaconOverlay(campaign, key, state);
        updateBossBar(level, campaign, poi, key, state, currentGarrison);
    }

    private void handleEngagementStarted(
            MinecraftServer server,
            ServerLevel level,
            Campaign campaign,
            PoI poi,
            ConquestPoint cp,
            String attackerTeamId
    ) {
        supplyChestService.absorbFromPoI(server, campaign, poi);
        int spawned = garrisonSpawner.spawnWave(level, campaign, poi);

        String attackerName = campaign.getTeam(attackerTeamId).map(Team::displayName).orElse(attackerTeamId);
        Optional<Team> ownerTeam = cp.ownerTeamId().flatMap(campaign::getTeam);

        // Broadcast to all online players
        Component globalAlert = Component.literal("[캠페인] ")
                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                .append(Component.literal(attackerName + " 진영이 거점 '" + poi.name() + "' 점령을 시도합니다!")
                        .withStyle(ChatFormatting.YELLOW));
        server.getPlayerList().broadcastSystemMessage(globalAlert, false);

        // Direct urgent alert to defending team members
        ownerTeam.ifPresent(owner -> {
            String garrisonMsg = spawned > 0
                    ? " (수비대 " + spawned + "명 출동!)"
                    : " (경고: 보급 부족으로 수비대 미출동!)";
            Component defenderAlert = Component.literal("[방어 경보] ")
                    .withStyle(ChatFormatting.RED, ChatFormatting.BOLD)
                    .append(Component.literal("거점 '" + poi.name() + "'이(가) 공격받고 있습니다!" + garrisonMsg)
                            .withStyle(ChatFormatting.WHITE));
            for (UUID memberId : owner.members()) {
                ServerPlayer member = server.getPlayerList().getPlayer(memberId);
                if (member != null) {
                    member.sendSystemMessage(defenderAlert);
                }
            }
        });
    }

    private void handleEngagementEnded(MinecraftServer server, PoiKey key) {
        garrisonSpawner.despawnForPoI(server, key);
        removeBossBar(key);
        beaconRenderer.clearCaptureOverlay(key.campaignId(), key.poiId());
    }

    private void handleCaptured(
            MinecraftServer server,
            CampaignManager manager,
            Campaign campaign,
            PoI poi,
            PoiKey key,
            String previousOwnerTeamId,
            String newOwnerTeamId,
            long nowEpoch
    ) {
        garrisonSpawner.despawnForPoI(server, key);
        removeBossBar(key);
        beaconRenderer.clearCaptureOverlay(key.campaignId(), key.poiId());

        SupplyCalculator.CaptureLootSplit split = supplyChestService.applyCaptureLootSplit(server, campaign, poi);
        campaign.setPoIOwner(poi.id(), newOwnerTeamId);
        long truceSeconds = campaign.config().truceDurationSeconds();
        campaign.setPoITruce(poi.id(), nowEpoch + truceSeconds);

        try {
            manager.saveAllDirty();
        } catch (IOException e) {
            CeriumCampaignsMod.LOGGER.error("Failed to save campaign after PoI capture", e);
        }

        Team victor = campaign.getTeam(newOwnerTeamId).orElse(null);
        String victorName = victor != null ? victor.displayName() : newOwnerTeamId;
        int victorRgb = victor != null ? victor.color().rgb() : 0xFFFFFF;
        String prevName = previousOwnerTeamId != null
                ? campaign.getTeam(previousOwnerTeamId).map(Team::displayName).orElse(previousOwnerTeamId)
                : "중립";

        Component announcement = Component.literal("[거점 함락] ")
                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                .append(Component.literal(victorName).withStyle(style -> style.withColor(victorRgb).withBold(true)))
                .append(Component.literal(" 진영이 '" + poi.name() + "' (" + prevName + ")을(를) 점령했습니다! ")
                        .withStyle(ChatFormatting.WHITE))
                .append(Component.literal(String.format(
                        "(노획: 식량 %.0f / 철 %d / 철블록 %d, 휴전 %d분)",
                        split.looted().foodPoints(), split.looted().ironIngots(), split.looted().ironBlocks(),
                        truceSeconds / 60L
                )).withStyle(ChatFormatting.AQUA));

        server.getPlayerList().broadcastSystemMessage(announcement, false);
    }

    private void updateBeaconOverlay(Campaign campaign, PoiKey key, PoiCaptureState state) {
        if (!state.engagementActive() && state.progress() <= 0.0) {
            beaconRenderer.clearCaptureOverlay(key.campaignId(), key.poiId());
            return;
        }
        TeamColor attackerColor = state.attackingTeamId() != null
                ? campaign.getTeam(state.attackingTeamId()).map(Team::color).orElse(null)
                : null;
        beaconRenderer.setCaptureOverlay(
                key.campaignId(),
                key.poiId(),
                new CaptureOverlay(attackerColor, state.progress(), state.contested())
        );
    }

    private void updateBossBar(
            ServerLevel level,
            Campaign campaign,
            PoI poi,
            PoiKey key,
            PoiCaptureState state,
            int aliveGarrison
    ) {
        if (!state.engagementActive() && state.progress() <= 0.0) {
            removeBossBar(key);
            return;
        }

        Team attacker = state.attackingTeamId() != null
                ? campaign.getTeam(state.attackingTeamId()).orElse(null)
                : null;
        BossEvent.BossBarColor barColor = toBossBarColor(attacker != null ? attacker.color() : null);

        int pct = (int) Math.round(state.progress() * 100.0);
        StringBuilder title = new StringBuilder();
        title.append(poi.name()).append(" — 점령 ").append(pct).append('%');
        if (state.contested()) {
            title.append(" [교전중]");
        }
        if (aliveGarrison > 0) {
            title.append(" (수비대 ").append(aliveGarrison).append(")");
        }

        ServerBossEvent bossBar = bossBars.computeIfAbsent(key, _ -> new ServerBossEvent(
                UUID.randomUUID(),
                Component.literal(title.toString()),
                barColor,
                BossEvent.BossBarOverlay.NOTCHED_10
        ));

        bossBar.setName(Component.literal(title.toString()));
        bossBar.setColor(barColor);
        bossBar.setProgress((float) Math.max(0.0, Math.min(1.0, state.progress())));

        double viewRadiusSq = Math.pow(poi.radius() + BOSSBAR_EXTRA_RANGE, 2);
        Set<ServerPlayer> desiredViewers = new HashSet<>();
        for (ServerPlayer player : level.players()) {
            if (poi.center().horizontalDistanceSquared(player.getX(), player.getZ()) <= viewRadiusSq) {
                desiredViewers.add(player);
            }
        }

        for (ServerPlayer current : List.copyOf(bossBar.getPlayers())) {
            if (!desiredViewers.contains(current)) {
                bossBar.removePlayer(current);
            }
        }
        for (ServerPlayer desired : desiredViewers) {
            bossBar.addPlayer(desired);
        }
    }

    private void cleanupPoiRuntime(MinecraftServer server, PoiKey key) {
        captureStates.remove(key);
        garrisonSpawner.despawnForPoI(server, key);
        removeBossBar(key);
        beaconRenderer.clearCaptureOverlay(key.campaignId(), key.poiId());
    }

    private void removeBossBar(PoiKey key) {
        ServerBossEvent bar = bossBars.remove(key);
        if (bar != null) {
            bar.removeAllPlayers();
        }
    }

    public void shutdown(MinecraftServer server) {
        garrisonSpawner.despawnAll(server);
        for (ServerBossEvent bar : bossBars.values()) {
            bar.removeAllPlayers();
        }
        bossBars.clear();
        captureStates.clear();
    }

    private static Map<String, Integer> collectPresentTeamCounts(ServerLevel level, Campaign campaign, PoI poi) {
        Map<String, Integer> counts = new HashMap<>();
        String dimId = level.dimension().identifier().toString();
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator() || player.isCreative() || !player.isAlive()) {
                continue;
            }
            if (!poi.isWithinHorizontalRadius(dimId, player.getX(), player.getZ())) {
                continue;
            }
            campaign.findTeamOfPlayer(player.getUUID()).ifPresent(team ->
                    counts.merge(team.id(), 1, Integer::sum));
        }
        return counts;
    }

    private static BossEvent.BossBarColor toBossBarColor(TeamColor color) {
        if (color == null) {
            return BossEvent.BossBarColor.WHITE;
        }
        return switch (color) {
            case RED, ORANGE, BROWN -> BossEvent.BossBarColor.RED;
            case BLUE, LIGHT_BLUE, CYAN -> BossEvent.BossBarColor.BLUE;
            case GREEN, LIME -> BossEvent.BossBarColor.GREEN;
            case YELLOW -> BossEvent.BossBarColor.YELLOW;
            case PURPLE, MAGENTA -> BossEvent.BossBarColor.PURPLE;
            case PINK -> BossEvent.BossBarColor.PINK;
            case WHITE, GRAY, LIGHT_GRAY, BLACK -> BossEvent.BossBarColor.WHITE;
        };
    }

    private static ServerLevel resolveLevel(MinecraftServer server, String dimensionId) {
        Identifier id = Identifier.tryParse(dimensionId);
        if (id == null) {
            return null;
        }
        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, id);
        return server.getLevel(key);
    }
}
