package com.cerium.campaigns.core.logic;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Pure Java state machine for CONQUEST PoI capture progression, contestation,
 * decay, engagement lifecycle, and truce blocking.
 */
public final class ConquestCaptureEngine {

    public static final int DEFAULT_DESPAWN_IDLE_SECONDS = 30;
    public static final double DECAY_RATE_MULTIPLIER = 2.0;

    private ConquestCaptureEngine() {
    }

    public static final class PoiCaptureState {
        private String attackingTeamId;
        private double progress;
        private boolean contested;
        private boolean engagementActive;
        private int idleSeconds;

        public String attackingTeamId() {
            return attackingTeamId;
        }

        public double progress() {
            return progress;
        }

        public boolean contested() {
            return contested;
        }

        public boolean engagementActive() {
            return engagementActive;
        }

        public int idleSeconds() {
            return idleSeconds;
        }

        public void reset() {
            this.attackingTeamId = null;
            this.progress = 0.0;
            this.contested = false;
            this.engagementActive = false;
            this.idleSeconds = 0;
        }
    }

    public record TickInput(
            String ownerTeamId,
            boolean inTruce,
            Map<String, Integer> presentTeamCounts,
            int aliveGarrisonCount,
            double deltaSeconds,
            int captureDurationSeconds
    ) {
        public TickInput {
            Objects.requireNonNull(presentTeamCounts, "presentTeamCounts");
            if (deltaSeconds <= 0.0) {
                throw new IllegalArgumentException("deltaSeconds must be > 0");
            }
            if (captureDurationSeconds <= 0) {
                throw new IllegalArgumentException("captureDurationSeconds must be > 0");
            }
        }
    }

    public sealed interface Event permits Event.EngagementStarted, Event.EngagementEnded, Event.Captured {

        record EngagementStarted(String attackerTeamId) implements Event {
        }

        record EngagementEnded() implements Event {
        }

        record Captured(String previousOwnerTeamId, String newOwnerTeamId) implements Event {
        }
    }

    public static List<Event> step(PoiCaptureState state, TickInput input) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(input, "input");

        List<Event> events = new ArrayList<>();

        // Truce blocks all capture attempts and ends any lingering engagement
        if (input.inTruce()) {
            if (state.engagementActive || state.progress > 0.0) {
                boolean wasActive = state.engagementActive;
                state.reset();
                if (wasActive) {
                    events.add(new Event.EngagementEnded());
                }
            }
            return events;
        }

        int defenderCount = input.ownerTeamId() != null
                ? input.presentTeamCounts().getOrDefault(input.ownerTeamId(), 0)
                : 0;

        List<String> attackingTeams = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : input.presentTeamCounts().entrySet()) {
            if (entry.getValue() != null && entry.getValue() > 0) {
                if (!Objects.equals(entry.getKey(), input.ownerTeamId())) {
                    attackingTeams.add(entry.getKey());
                }
            }
        }

        double stepRate = input.deltaSeconds() / input.captureDurationSeconds();

        if (attackingTeams.isEmpty()) {
            state.contested = false;
            if (state.progress > 0.0) {
                state.progress = Math.max(0.0, state.progress - stepRate * DECAY_RATE_MULTIPLIER);
                if (state.progress == 0.0) {
                    state.attackingTeamId = null;
                }
            }
            if (state.engagementActive) {
                state.idleSeconds += (int) Math.max(1L, Math.round(input.deltaSeconds()));
                if (state.idleSeconds >= DEFAULT_DESPAWN_IDLE_SECONDS && state.progress == 0.0) {
                    state.reset();
                    events.add(new Event.EngagementEnded());
                }
            }
            return events;
        }

        // At least one hostile team is inside the PoI radius
        state.idleSeconds = 0;

        String leadAttacker = attackingTeams.size() == 1
                ? attackingTeams.getFirst()
                : (state.attackingTeamId != null && attackingTeams.contains(state.attackingTeamId)
                        ? state.attackingTeamId
                        : attackingTeams.getFirst());

        if (!state.engagementActive) {
            state.engagementActive = true;
            if (state.attackingTeamId == null) {
                state.attackingTeamId = leadAttacker;
            }
            events.add(new Event.EngagementStarted(leadAttacker));
        }

        boolean multipleAttackers = attackingTeams.size() > 1;
        boolean blockedByDefenders = defenderCount > 0 || input.aliveGarrisonCount() > 0;

        if (multipleAttackers || blockedByDefenders) {
            state.contested = true;
            return events;
        }

        // Single uncontested attacking team, no defenders, no living garrison
        state.contested = false;
        String soleAttacker = attackingTeams.getFirst();

        if (state.attackingTeamId == null || state.attackingTeamId.equals(soleAttacker)) {
            state.attackingTeamId = soleAttacker;
            state.progress = Math.min(1.0, state.progress + stepRate);
            if (state.progress >= 1.0) {
                String prevOwner = input.ownerTeamId();
                state.reset();
                events.add(new Event.Captured(prevOwner, soleAttacker));
            }
        } else {
            // Another attacker had partial progress: drain it first before climbing for the new attacker
            state.progress = Math.max(0.0, state.progress - stepRate * DECAY_RATE_MULTIPLIER);
            if (state.progress == 0.0) {
                state.attackingTeamId = soleAttacker;
            }
        }

        return events;
    }
}
