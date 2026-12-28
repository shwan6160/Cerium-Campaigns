package com.cerium.campaigns.core;

import com.cerium.campaigns.core.model.BlockCoord;
import com.cerium.campaigns.core.model.Campaign;
import com.cerium.campaigns.core.model.CampaignState;
import com.cerium.campaigns.core.model.ConquestPoint;
import com.cerium.campaigns.core.model.GameMode;
import com.cerium.campaigns.core.model.PoI;
import com.cerium.campaigns.core.model.Team;
import com.cerium.campaigns.core.model.TeamColor;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CampaignModelTest {

    @Test
    void lifecycleTransitionsAndDirtyFlag() {
        Campaign campaign = Campaign.create("season_1", new GameMode.Conquest());
        assertTrue(campaign.isDirty());
        assertInstanceOf(CampaignState.Idle.class, campaign.state());

        campaign.clearDirty();
        assertFalse(campaign.isDirty());

        assertTrue(campaign.start(1_000L));
        assertTrue(campaign.isDirty());
        assertTrue(campaign.isActive());
        assertEquals(new CampaignState.Active(1_000L), campaign.state());

        campaign.clearDirty();
        assertFalse(campaign.start(2_000L));
        assertFalse(campaign.isDirty());

        assertTrue(campaign.pause(3_000L));
        assertEquals(new CampaignState.Paused(3_000L), campaign.state());
        assertTrue(campaign.stop());
        assertEquals(new CampaignState.Idle(), campaign.state());
    }

    @Test
    void teamMembershipIsExclusiveAndTeamRemovalNeutralizesPois() {
        Campaign campaign = Campaign.create("war_1", new GameMode.Conquest());
        Team red = campaign.createTeam("red", "Red Empire", TeamColor.RED);
        Team blue = campaign.createTeam("blue", "Blue Republic", TeamColor.BLUE);

        UUID player = UUID.randomUUID();
        assertTrue(campaign.joinTeam("red", player));
        assertTrue(red.hasMember(player));
        assertFalse(blue.hasMember(player));

        assertTrue(campaign.joinTeam("blue", player));
        assertFalse(red.hasMember(player));
        assertTrue(blue.hasMember(player));
        assertEquals("blue", campaign.findTeamOfPlayer(player).orElseThrow().id());

        BlockCoord center = new BlockCoord("minecraft:overworld", 100, 64, -200);
        PoI poi = campaign.addPoI("citadel", "Iron Citadel", center, 24);
        ConquestPoint cp = poi.conquestPoint().orElseThrow();
        campaign.setPoIOwner("citadel", "blue");
        assertEquals("blue", cp.ownerTeamId().orElse(null));
        assertEquals(1, campaign.countPoIsOwnedBy("blue"));

        assertTrue(campaign.removeTeam("blue"));
        assertTrue(cp.ownerTeamId().isEmpty());
    }

    @Test
    void supplyChestMustBeWithinPoiRadius() {
        Campaign campaign = Campaign.create("supply_test", new GameMode.Conquest());
        BlockCoord center = new BlockCoord("minecraft:overworld", 0, 64, 0);
        campaign.addPoI("outpost", "North Outpost", center, 16);

        BlockCoord inside = new BlockCoord("minecraft:overworld", 10, 70, 10);
        BlockCoord outside = new BlockCoord("minecraft:overworld", 20, 64, 0);
        BlockCoord wrongDim = new BlockCoord("minecraft:the_nether", 0, 64, 0);

        assertTrue(campaign.addSupplyChest("outpost", inside));
        assertFalse(campaign.addSupplyChest("outpost", inside));
        assertThrows(IllegalArgumentException.class, () -> campaign.addSupplyChest("outpost", outside));
        assertThrows(IllegalArgumentException.class, () -> campaign.addSupplyChest("outpost", wrongDim));
    }

    @Test
    void rejectsInvalidCampaignIds() {
        assertThrows(IllegalArgumentException.class, () -> Campaign.create("../escape", new GameMode.Conquest()));
        assertThrows(IllegalArgumentException.class, () -> Campaign.create("Upper_Case", new GameMode.Conquest()));
        assertThrows(IllegalArgumentException.class, () -> Campaign.create("", new GameMode.Conquest()));
    }
}
