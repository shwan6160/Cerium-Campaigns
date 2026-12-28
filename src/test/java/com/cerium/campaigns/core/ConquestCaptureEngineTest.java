package com.cerium.campaigns.core;

import com.cerium.campaigns.core.logic.ConquestCaptureEngine;
import com.cerium.campaigns.core.logic.ConquestCaptureEngine.Event;
import com.cerium.campaigns.core.logic.ConquestCaptureEngine.PoiCaptureState;
import com.cerium.campaigns.core.logic.ConquestCaptureEngine.TickInput;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ConquestCaptureEngineTest {

    @Test
    void uncontestedAttackerCapturesAfterDuration() {
        PoiCaptureState state = new PoiCaptureState();

        List<Event> first = ConquestCaptureEngine.step(state, new TickInput(
                "red", false, Map.of("blue", 1), 0, 1.0, 4
        ));
        assertEquals(List.of(new Event.EngagementStarted("blue")), first);
        assertEquals(0.25, state.progress(), 1e-6);
        assertFalse(state.contested());

        ConquestCaptureEngine.step(state, new TickInput("red", false, Map.of("blue", 1), 0, 1.0, 4));
        ConquestCaptureEngine.step(state, new TickInput("red", false, Map.of("blue", 1), 0, 1.0, 4));

        List<Event> finish = ConquestCaptureEngine.step(state, new TickInput(
                "red", false, Map.of("blue", 1), 0, 1.0, 4
        ));
        assertEquals(List.of(new Event.Captured("red", "blue")), finish);
        assertEquals(0.0, state.progress(), 1e-6);
        assertFalse(state.engagementActive());
    }

    @Test
    void garrisonOrDefenderContestsAndPausesProgress() {
        PoiCaptureState state = new PoiCaptureState();

        // Living garrison blocks capture
        List<Event> events = ConquestCaptureEngine.step(state, new TickInput(
                "red", false, Map.of("blue", 1), 3, 1.0, 10
        ));
        assertEquals(List.of(new Event.EngagementStarted("blue")), events);
        assertTrue(state.contested());
        assertEquals(0.0, state.progress(), 1e-6);

        // Garrison cleared, but defender player enters -> still contested
        ConquestCaptureEngine.step(state, new TickInput(
                "red", false, Map.of("blue", 1, "red", 1), 0, 1.0, 10
        ));
        assertTrue(state.contested());
        assertEquals(0.0, state.progress(), 1e-6);

        // Defender leaves -> capture resumes
        ConquestCaptureEngine.step(state, new TickInput(
                "red", false, Map.of("blue", 1), 0, 1.0, 10
        ));
        assertFalse(state.contested());
        assertEquals(0.1, state.progress(), 1e-6);
    }

    @Test
    void attackerLeavingDecaysProgressAndEndsEngagementAfterIdleTimeout() {
        PoiCaptureState state = new PoiCaptureState();
        ConquestCaptureEngine.step(state, new TickInput("red", false, Map.of("blue", 1), 0, 1.0, 10));
        assertEquals(0.1, state.progress(), 1e-6);

        // Attacker leaves: progress decays to 0 and after 30s idle EngagementEnded fires
        List<Event> ended = List.of();
        for (int i = 0; i < ConquestCaptureEngine.DEFAULT_DESPAWN_IDLE_SECONDS; i++) {
            ended = ConquestCaptureEngine.step(state, new TickInput("red", false, Map.of(), 2, 1.0, 10));
        }

        assertEquals(List.of(new Event.EngagementEnded()), ended);
        assertFalse(state.engagementActive());
        assertEquals(0.0, state.progress(), 1e-6);
    }

    @Test
    void truceBlocksCaptureCompletely() {
        PoiCaptureState state = new PoiCaptureState();
        List<Event> events = ConquestCaptureEngine.step(state, new TickInput(
                "red", true, Map.of("blue", 2), 0, 1.0, 10
        ));
        assertTrue(events.isEmpty());
        assertFalse(state.engagementActive());
        assertEquals(0.0, state.progress(), 1e-6);
    }
}
