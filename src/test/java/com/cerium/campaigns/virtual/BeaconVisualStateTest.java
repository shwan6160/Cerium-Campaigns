package com.cerium.campaigns.virtual;

import com.cerium.campaigns.core.model.TeamColor;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BeaconVisualStateTest {

    @Test
    void captureBlinkAlternatesBetweenOwnerAndAttacker() {
        BeaconVisualState state = new BeaconVisualState(
                "North Fort", "Red Empire", TeamColor.RED, TeamColor.BLUE,
                0.456, false, false, false
        );

        assertTrue(state.isCapturing());
        assertEquals(46, state.capturePercent());
        assertEquals(TeamColor.RED, state.effectiveBeamColor(false));
        assertEquals(TeamColor.BLUE, state.effectiveBeamColor(true));
        assertTrue(state.formattedPlainLabel().contains("점령 46%"));
    }

    @Test
    void contestedStateShowsContestedTag() {
        BeaconVisualState state = new BeaconVisualState(
                "Citadel", "Blue", TeamColor.BLUE, TeamColor.RED,
                0.5, true, false, false
        );

        assertTrue(state.isCapturing());
        assertTrue(state.formattedPlainLabel().contains("[교전중]"));
    }

    @Test
    void lowSupplyBlinksToGrayAndShowsWarning() {
        BeaconVisualState state = new BeaconVisualState(
                "Outpost", "Green", TeamColor.GREEN, null,
                0.0, false, true, false
        );

        assertFalse(state.isCapturing());
        assertEquals(TeamColor.GREEN, state.effectiveBeamColor(false));
        assertEquals(TeamColor.GRAY, state.effectiveBeamColor(true));
        assertTrue(state.formattedPlainLabel().contains("보급 부족!"));
    }

    @Test
    void neutralAndTruceLabelsFormatCorrectly() {
        BeaconVisualState neutral = new BeaconVisualState(
                "Ruins", null, null, null,
                0.0, false, false, false
        );
        assertNull(neutral.effectiveBeamColor(false));
        assertTrue(neutral.formattedPlainLabel().contains("중립"));

        BeaconVisualState truce = new BeaconVisualState(
                "Castle", "Gold", TeamColor.YELLOW, null,
                0.0, false, false, true
        );
        assertTrue(truce.formattedPlainLabel().contains("휴전 중"));
    }
}
