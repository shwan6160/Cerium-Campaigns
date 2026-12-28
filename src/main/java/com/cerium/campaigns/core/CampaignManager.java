package com.cerium.campaigns.core;

import com.cerium.campaigns.core.model.Campaign;
import com.cerium.campaigns.core.model.GameMode;
import com.cerium.campaigns.core.scheduler.TaskScope;
import com.cerium.campaigns.core.scheduler.TickScheduler;
import com.cerium.campaigns.storage.CampaignStorage;

import java.io.IOException;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * In-memory coordinator for campaigns, persistence, and tick scheduling.
 */
public final class CampaignManager {

    private final CampaignStorage storage;
    private final TickScheduler scheduler;
    private final Map<String, Campaign> campaigns = new LinkedHashMap<>();

    public CampaignManager(CampaignStorage storage, TickScheduler scheduler) {
        this.storage = Objects.requireNonNull(storage, "storage");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
    }

    public TickScheduler scheduler() {
        return scheduler;
    }

    public int loadAll() throws IOException {
        campaigns.clear();
        for (Campaign campaign : storage.loadAll()) {
            campaigns.put(campaign.id(), campaign);
        }
        return campaigns.size();
    }

    public Collection<Campaign> campaigns() {
        return Collections.unmodifiableCollection(campaigns.values());
    }

    public Optional<Campaign> getCampaign(String id) {
        return Optional.ofNullable(campaigns.get(id));
    }

    public Campaign createCampaign(String id, GameMode mode) {
        Campaign.validateId(id);
        if (campaigns.containsKey(id)) {
            throw new IllegalArgumentException("Campaign already exists: " + id);
        }
        Campaign campaign = Campaign.create(id, mode);
        campaigns.put(id, campaign);
        return campaign;
    }

    public boolean deleteCampaign(String id) throws IOException {
        Campaign removed = campaigns.remove(id);
        if (removed == null) {
            return false;
        }
        scheduler.cancelScope(TaskScope.campaign(id));
        storage.delete(id);
        return true;
    }

    public int saveAllDirty() throws IOException {
        return storage.saveAllDirty(campaigns.values());
    }

    public void shutdown() throws IOException {
        scheduler.cancelAll();
        saveAllDirty();
        campaigns.clear();
    }
}
