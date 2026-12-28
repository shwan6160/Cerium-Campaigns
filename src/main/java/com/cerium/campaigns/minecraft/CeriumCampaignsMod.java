package com.cerium.campaigns.minecraft;

import com.cerium.campaigns.core.CampaignManager;
import com.cerium.campaigns.core.scheduler.TaskScope;
import com.cerium.campaigns.core.scheduler.TickScheduler;
import com.cerium.campaigns.storage.CampaignJsonCodec;
import com.cerium.campaigns.storage.JsonCampaignStorage;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Fabric entrypoint for Cerium Campaigns (server-side vanilla-compatible minigame mod).
 */
public final class CeriumCampaignsMod implements ModInitializer {

    public static final String MOD_ID = "cerium_campaigns";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static final long AUTO_SAVE_INTERVAL_TICKS = 20L * 60L; // 60 seconds

    private static CampaignManager campaignManager;

    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(this::onServerStarted);
        ServerLifecycleEvents.SERVER_STOPPING.register(this::onServerStopping);
        ServerTickEvents.END_SERVER_TICK.register(this::onServerTick);
        LOGGER.info("Cerium Campaigns initialized.");
    }

    public static Optional<CampaignManager> campaignManager() {
        return Optional.ofNullable(campaignManager);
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

        campaignManager = manager;
    }

    private void onServerTick(MinecraftServer server) {
        CampaignManager manager = campaignManager;
        if (manager != null) {
            manager.scheduler().tick();
        }
    }

    private void onServerStopping(MinecraftServer server) {
        CampaignManager manager = campaignManager;
        campaignManager = null;
        if (manager != null) {
            try {
                manager.shutdown();
                LOGGER.info("Saved campaigns and shut down Cerium Campaigns scheduler.");
            } catch (IOException e) {
                LOGGER.error("Error while saving campaigns on server shutdown", e);
            }
        }
    }
}
