package com.cerium.campaigns.storage;

import com.cerium.campaigns.core.model.Campaign;

import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Persistence boundary for Campaign aggregates.
 */
public interface CampaignStorage {

    List<Campaign> loadAll() throws IOException;

    Optional<Campaign> load(String campaignId) throws IOException;

    boolean saveIfDirty(Campaign campaign) throws IOException;

    int saveAllDirty(Collection<Campaign> campaigns) throws IOException;

    boolean delete(String campaignId) throws IOException;
}
