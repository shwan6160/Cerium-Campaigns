package com.cerium.campaigns.minecraft;

import com.cerium.campaigns.core.CampaignManager;
import com.cerium.campaigns.core.scheduler.TaskScope;
import com.cerium.campaigns.core.scheduler.TickScheduler;
import com.cerium.campaigns.storage.CampaignJsonCodec;
import com.cerium.campaigns.storage.JsonCampaignStorage;
import com.cerium.campaigns.virtual.PoIBeaconRenderer;
import com.cerium.campaigns.virtual.VirtualEntityManager;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Optional;

/**
 * Fabric entrypoint for Cerium Campaigns (server-side vanilla-compatible minigame mod).
 */
public final class CeriumCampaignsMod implements ModInitializer {

    public static final String MOD_ID = "cerium_campaigns";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static final long AUTO_SAVE_INTERVAL_TICKS = 20L * 60L; // 60 seconds
    private static final long VIRTUAL_SYNC_INTERVAL_TICKS = 5L;     // 0.25 seconds
    private static final long BEACON_BLINK_INTERVAL_TICKS = 10L;    // 0.5 seconds
    private static final long SUPPLY_POLL_INTERVAL_TICKS = 20L;     // 1 second
    private static final long CONQUEST_TICK_INTERVAL_TICKS = 20L;   // 1 second

    private static CampaignManager campaignManager;
    private static VirtualEntityManager virtualEntityManager;
    private static PoIBeaconRenderer beaconRenderer;
    private static SupplyChestService supplyChestService;
    private static ConquestRuntimeService conquestRuntimeService;

    @Override
    public void onInitialize() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            CampaignCommands.register(dispatcher);
            CpgShortcutCommands.register(dispatcher);
        });

        ServerLifecycleEvents.SERVER_STARTED.register(this::onServerStarted);
        ServerLifecycleEvents.SERVER_STOPPING.register(this::onServerStopping);
        ServerTickEvents.END_SERVER_TICK.register(this::onServerTick);

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            VirtualEntityManager vem = virtualEntityManager;
            if (vem != null) {
                vem.onPlayerDisconnect(handler.player.getUUID());
            }
        });

        ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, origin, destination) -> {
            VirtualEntityManager vem = virtualEntityManager;
            if (vem != null) {
                vem.onPlayerChangeDimension(player);
            }
        });

        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            ConquestRuntimeService conquest = conquestRuntimeService;
            CampaignManager manager = campaignManager;
            if (conquest != null && manager != null) {
                return !conquest.garrisonSpawner().shouldCancelDamage(entity, source, manager);
            }
            return true;
        });

        ServerLivingEntityEvents.AFTER_DEATH.register((entity, damageSource) -> {
            ConquestRuntimeService conquest = conquestRuntimeService;
            if (conquest != null) {
                conquest.garrisonSpawner().onEntityRemoved(entity.getUUID());
            }
        });

        LOGGER.info("Cerium Campaigns initialized.");
    }

    public static Optional<CampaignManager> campaignManager() {
        return Optional.ofNullable(campaignManager);
    }

    public static Optional<VirtualEntityManager> virtualEntityManager() {
        return Optional.ofNullable(virtualEntityManager);
    }

    public static Optional<PoIBeaconRenderer> beaconRenderer() {
        return Optional.ofNullable(beaconRenderer);
    }

    public static Optional<SupplyChestService> supplyChestService() {
        return Optional.ofNullable(supplyChestService);
    }

    public static Optional<ConquestRuntimeService> conquestRuntimeService() {
        return Optional.ofNullable(conquestRuntimeService);
    }

    private void onServerStarted(MinecraftServer server) {
        Path worldRoot = server.getWorldPath(LevelResource.ROOT);
        Path campaignsDir = JsonCampaignStorage.resolveCampaignsDirectory(worldRoot);

        JsonCampaignStorage storage = new JsonCampaignStorage(
                campaignsDir,
                new CampaignJsonCodec(),
                (path, err) -> LOGGER.error("Failed to load campaign file {}", path, err)
        );
        TickScheduler scheduler = new TickScheduler(
                err -> LOGGER.error("Uncaught exception in scheduled campaign task", err)
        );

        CampaignManager manager = new CampaignManager(storage, scheduler);
        try {
            int count = manager.loadAll();
            LOGGER.info("Loaded {} campaign(s) from {}", count, campaignsDir);
        } catch (IOException e) {
            LOGGER.error("Failed to scan campaign storage directory {}", campaignsDir, e);
        }

        VirtualEntityManager vem = new VirtualEntityManager();
        PoIBeaconRenderer renderer = new PoIBeaconRenderer(vem);
        SupplyChestService supplyService = new SupplyChestService();
        GarrisonSpawner garrisonSpawner = new GarrisonSpawner();
        ConquestRuntimeService conquestService = new ConquestRuntimeService(supplyService, renderer, garrisonSpawner);

        scheduler.scheduleRepeating(TaskScope.GLOBAL, AUTO_SAVE_INTERVAL_TICKS, AUTO_SAVE_INTERVAL_TICKS, () -> {
            try {
                int saved = manager.saveAllDirty();
                if (saved > 0) {
                    LOGGER.debug("Auto-saved {} dirty campaign(s)", saved);
                }
            } catch (IOException e) {
                LOGGER.error("Failed to auto-save dirty campaigns", e);
            }
        });

        scheduler.scheduleRepeating(TaskScope.GLOBAL, 1L, BEACON_BLINK_INTERVAL_TICKS, () -> {
            renderer.toggleBlinkPhase();
            renderer.sync(server, manager);
        });

        scheduler.scheduleRepeating(TaskScope.GLOBAL, 1L, VIRTUAL_SYNC_INTERVAL_TICKS, () -> vem.tick(server));

        scheduler.scheduleRepeating(TaskScope.GLOBAL, SUPPLY_POLL_INTERVAL_TICKS, SUPPLY_POLL_INTERVAL_TICKS, () ->
                supplyService.tickPeriodicSync(server, manager, Instant.now().getEpochSecond()));

        scheduler.scheduleRepeating(TaskScope.GLOBAL, CONQUEST_TICK_INTERVAL_TICKS, CONQUEST_TICK_INTERVAL_TICKS, () ->
                conquestService.tick(server, manager, 1.0));

        campaignManager = manager;
        virtualEntityManager = vem;
        beaconRenderer = renderer;
        supplyChestService = supplyService;
        conquestRuntimeService = conquestService;
    }

    private void onServerTick(MinecraftServer server) {
        CampaignManager manager = campaignManager;
        if (manager != null) {
            manager.scheduler().tick();
        }
    }

    private void onServerStopping(MinecraftServer server) {
        ConquestRuntimeService conquest = conquestRuntimeService;
        PoIBeaconRenderer renderer = beaconRenderer;
        VirtualEntityManager vem = virtualEntityManager;
        CampaignManager manager = campaignManager;

        conquestRuntimeService = null;
        beaconRenderer = null;
        virtualEntityManager = null;
        supplyChestService = null;
        campaignManager = null;

        if (conquest != null) {
            conquest.shutdown(server);
        }
        if (renderer != null) {
            renderer.clear(server);
        }
        if (vem != null) {
            vem.unregisterAll(server);
        }
        if (manager != null) {
            try {
                manager.shutdown();
                LOGGER.info("Saved campaigns and shut down Cerium Campaigns.");
            } catch (IOException e) {
                LOGGER.error("Error while saving campaigns on server shutdown", e);
            }
        }
    }
}
