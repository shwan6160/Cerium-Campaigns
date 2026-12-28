package com.cerium.campaigns.core.model;

/**
 * Campaign lifecycle state algebraic data type.
 */
public sealed interface CampaignState permits CampaignState.Idle, CampaignState.Active, CampaignState.Paused {

    String id();

    record Idle() implements CampaignState {
        public static final String ID = "idle";

        @Override
        public String id() {
            return ID;
        }
    }

    record Active(long startedAtEpoch) implements CampaignState {
        public static final String ID = "active";

        @Override
        public String id() {
            return ID;
        }
    }

    record Paused(long pausedAtEpoch) implements CampaignState {
        public static final String ID = "paused";

        @Override
        public String id() {
            return ID;
        }
    }
}
