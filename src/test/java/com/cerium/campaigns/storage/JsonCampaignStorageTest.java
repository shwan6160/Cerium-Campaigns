package com.cerium.campaigns.storage;

import com.cerium.campaigns.core.model.BannerLayer;
import com.cerium.campaigns.core.model.BlockCoord;
import com.cerium.campaigns.core.model.Campaign;
import com.cerium.campaigns.core.model.CampaignState;
import com.cerium.campaigns.core.model.ConquestPoint;
import com.cerium.campaigns.core.model.GameMode;
import com.cerium.campaigns.core.model.PoI;
import com.cerium.campaigns.core.model.SupplyStock;
import com.cerium.campaigns.core.model.Team;
import com.cerium.campaigns.core.model.TeamColor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class JsonCampaignStorageTest {

    @TempDir
    Path tempDir;

    @Test
    void roundTripSaveAndLoadIsAtomicAndRespectsDirtyFlag() throws IOException {
        Path campaignsDir = JsonCampaignStorage.resolveCampaignsDirectory(tempDir);
        JsonCampaignStorage storage = new JsonCampaignStorage(campaignsDir);

        Campaign campaign = Campaign.create("alpha_war", new GameMode.Conquest());
        campaign.start(1_700_000_000L);

        UUID memberId = UUID.randomUUID();
        campaign.createTeam("crimson", "Crimson Guard", TeamColor.RED);
        campaign.setTeamBanner("crimson", TeamColor.RED, List.of(
                new BannerLayer("minecraft:cross", TeamColor.YELLOW)
        ));
        campaign.joinTeam("crimson", memberId);

        BlockCoord center = new BlockCoord("minecraft:overworld", 128, 70, -64);
        BlockCoord chest = new BlockCoord("minecraft:overworld", 130, 70, -60);
        campaign.addPoI("fort_north", "North Fort", center, 24);
        campaign.setPoIOwner("fort_north", "crimson");
        campaign.addSupplyChest("fort_north", chest);
        campaign.setPoISupplyStock("fort_north", new SupplyStock(142.5, 32, 4));
        campaign.setPoITruce("fort_north", 1_700_021_600L);

        assertTrue(storage.saveIfDirty(campaign));
        assertFalse(campaign.isDirty());
        assertFalse(storage.saveIfDirty(campaign)); // second save skipped because not dirty

        assertTrue(Files.isRegularFile(campaignsDir.resolve("alpha_war.json")));
        assertFalse(Files.exists(campaignsDir.resolve("alpha_war.json.tmp")));

        List<Campaign> loaded = storage.loadAll();
        assertEquals(1, loaded.size());

        Campaign restored = loaded.getFirst();
        assertFalse(restored.isDirty());
        assertEquals("alpha_war", restored.id());
        assertEquals(new GameMode.Conquest(), restored.mode());
        assertEquals(new CampaignState.Active(1_700_000_000L), restored.state());

        Team restoredTeam = restored.getTeam("crimson").orElseThrow();
        assertEquals("Crimson Guard", restoredTeam.displayName());
        assertEquals(TeamColor.RED, restoredTeam.color());
        assertEquals(1, restoredTeam.bannerPatterns().size());
        assertEquals(new BannerLayer("minecraft:cross", TeamColor.YELLOW), restoredTeam.bannerPatterns().getFirst());
        assertTrue(restoredTeam.hasMember(memberId));

        PoI restoredPoi = restored.getPoI("fort_north").orElseThrow();
        assertEquals("North Fort", restoredPoi.name());
        assertEquals(center, restoredPoi.center());
        ConquestPoint restoredCp = restoredPoi.conquestPoint().orElseThrow();
        assertEquals("crimson", restoredCp.ownerTeamId().orElse(null));
        assertEquals(List.of(chest), restoredCp.supplyChests());
        assertEquals(new SupplyStock(142.5, 32, 4), restoredCp.supplyStock());
        assertEquals(1_700_021_600L, restoredCp.truceUntilEpoch());
    }

    @Test
    void corruptedFileDoesNotPreventLoadingValidCampaigns() throws IOException {
        Path campaignsDir = JsonCampaignStorage.resolveCampaignsDirectory(tempDir);
        Files.createDirectories(campaignsDir);
        Files.writeString(campaignsDir.resolve("broken.json"), "{ not valid json", StandardCharsets.UTF_8);

        List<Path> failedFiles = new ArrayList<>();
        JsonCampaignStorage storage = new JsonCampaignStorage(
                campaignsDir,
                new CampaignJsonCodec(),
                (path, err) -> failedFiles.add(path)
        );

        Campaign valid = Campaign.create("valid_one", new GameMode.Conquest());
        storage.saveIfDirty(valid);

        List<Campaign> loaded = storage.loadAll();
        assertEquals(1, loaded.size());
        assertEquals("valid_one", loaded.getFirst().id());
        assertEquals(1, failedFiles.size());
        assertEquals("broken.json", failedFiles.getFirst().getFileName().toString());
    }

    @Test
    void deleteRemovesCampaignFile() throws IOException {
        Path campaignsDir = JsonCampaignStorage.resolveCampaignsDirectory(tempDir);
        JsonCampaignStorage storage = new JsonCampaignStorage(campaignsDir);

        Campaign campaign = Campaign.create("temp_campaign", new GameMode.Conquest());
        storage.saveIfDirty(campaign);
        assertTrue(storage.delete("temp_campaign"));
        assertFalse(storage.delete("temp_campaign"));
        assertTrue(storage.load("temp_campaign").isEmpty());
    }
}
