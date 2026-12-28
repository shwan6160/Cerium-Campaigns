package com.cerium.campaigns.core.scheduler;

import java.util.Objects;

/**
 * Logical grouping key for scheduled tasks, allowing bulk cancellation
 * (e.g. per campaign, per PoI, or global).
 */
public record TaskScope(String key) {

    public static final TaskScope GLOBAL = new TaskScope("global");

    public TaskScope {
        Objects.requireNonNull(key, "key");
        if (key.isBlank()) {
            throw new IllegalArgumentException("TaskScope key must not be blank");
        }
    }

    public static TaskScope campaign(String campaignId) {
        return new TaskScope("campaign:" + Objects.requireNonNull(campaignId, "campaignId"));
    }

    public static TaskScope poi(String campaignId, String poiId) {
        return new TaskScope("poi:" + Objects.requireNonNull(campaignId, "campaignId")
                + ":" + Objects.requireNonNull(poiId, "poiId"));
    }
}
