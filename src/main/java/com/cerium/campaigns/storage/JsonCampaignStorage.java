package com.cerium.campaigns.storage;

import com.cerium.campaigns.core.model.Campaign;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

/**
 * File-backed JSON storage with dirty-flag tracking and atomic temp-file replacement.
 * Stores campaigns at <world>/data/cerium_campaigns/campaigns/<campaign_id>.json.
 */
public final class JsonCampaignStorage implements CampaignStorage {

    private final Path campaignsDir;
    private final CampaignJsonCodec codec;
    private final BiConsumer<Path, Throwable> loadErrorHandler;

    public JsonCampaignStorage(Path campaignsDir) {
        this(campaignsDir, new CampaignJsonCodec(), (path, err) -> {
            System.err.println("[cerium_campaigns] Failed to load campaign file " + path + ": " + err.getMessage());
        });
    }

    public JsonCampaignStorage(
            Path campaignsDir,
            CampaignJsonCodec codec,
            BiConsumer<Path, Throwable> loadErrorHandler
    ) {
        this.campaignsDir = Objects.requireNonNull(campaignsDir, "campaignsDir");
        this.codec = Objects.requireNonNull(codec, "codec");
        this.loadErrorHandler = Objects.requireNonNull(loadErrorHandler, "loadErrorHandler");
    }

    public static Path resolveCampaignsDirectory(Path worldRoot) {
        Objects.requireNonNull(worldRoot, "worldRoot");
        return worldRoot.resolve("data").resolve("cerium_campaigns").resolve("campaigns");
    }

    public Path campaignsDir() {
        return campaignsDir;
    }

    @Override
    public List<Campaign> loadAll() throws IOException {
        if (!Files.exists(campaignsDir)) {
            return List.of();
        }
        List<Path> jsonFiles;
        try (Stream<Path> stream = Files.list(campaignsDir)) {
            jsonFiles = stream
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".json"))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                    .toList();
        }

        List<Campaign> loaded = new ArrayList<>(jsonFiles.size());
        for (Path file : jsonFiles) {
            try {
                String json = Files.readString(file, StandardCharsets.UTF_8);
                Campaign campaign = codec.fromJson(json);
                campaign.clearDirty();
                loaded.add(campaign);
            } catch (Exception e) {
                loadErrorHandler.accept(file, e);
            }
        }
        return loaded;
    }

    @Override
    public Optional<Campaign> load(String campaignId) throws IOException {
        Path file = resolveFile(campaignId);
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        String json = Files.readString(file, StandardCharsets.UTF_8);
        Campaign campaign = codec.fromJson(json);
        campaign.clearDirty();
        return Optional.of(campaign);
    }

    @Override
    public boolean saveIfDirty(Campaign campaign) throws IOException {
        Objects.requireNonNull(campaign, "campaign");
        if (!campaign.isDirty()) {
            return false;
        }
        Files.createDirectories(campaignsDir);
        Path target = resolveFile(campaign.id());
        Path temp = campaignsDir.resolve(campaign.id() + ".json.tmp");

        String json = codec.toJson(campaign);
        Files.writeString(temp, json, StandardCharsets.UTF_8);
        try {
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        }
        campaign.clearDirty();
        return true;
    }

    @Override
    public int saveAllDirty(Collection<Campaign> campaigns) throws IOException {
        Objects.requireNonNull(campaigns, "campaigns");
        int saved = 0;
        for (Campaign campaign : campaigns) {
            if (saveIfDirty(campaign)) {
                saved++;
            }
        }
        return saved;
    }

    @Override
    public boolean delete(String campaignId) throws IOException {
        Path target = resolveFile(campaignId);
        Path temp = campaignsDir.resolve(Campaign.validateId(campaignId) + ".json.tmp");
        Files.deleteIfExists(temp);
        return Files.deleteIfExists(target);
    }

    private Path resolveFile(String campaignId) {
        String validId = Campaign.validateId(campaignId);
        return campaignsDir.resolve(validId + ".json");
    }
}
