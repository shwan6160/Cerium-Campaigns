package com.cerium.campaigns.virtual;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Tracks packet-only virtual entities and synchronizes spawn/metadata/despawn packets
 * with nearby players across distance, dimension changes, and disconnects.
 */
public final class VirtualEntityManager {

    private final Map<Integer, VirtualEntity<?>> entities = new LinkedHashMap<>();

    public void register(VirtualEntity<?> entity) {
        Objects.requireNonNull(entity, "entity");
        entities.put(entity.entityId(), entity);
    }

    public boolean unregister(int entityId, MinecraftServer server) {
        VirtualEntity<?> removed = entities.remove(entityId);
        if (removed == null) {
            return false;
        }
        if (server != null) {
            removed.despawnForAll(server);
        }
        return true;
    }

    public void unregisterAll(MinecraftServer server) {
        if (server != null) {
            for (VirtualEntity<?> entity : entities.values()) {
                entity.despawnForAll(server);
            }
        }
        entities.clear();
    }

    public int size() {
        return entities.size();
    }

    public Collection<VirtualEntity<?>> entities() {
        return Collections.unmodifiableCollection(entities.values());
    }

    /**
     * Updates viewer sets (spawn on range enter, despawn on leave/dimension change/offline)
     * and flushes dirty metadata packets to current viewers.
     */
    public void tick(MinecraftServer server) {
        if (entities.isEmpty()) {
            return;
        }
        List<ServerPlayer> onlinePlayers = server.getPlayerList().getPlayers();
        Set<UUID> onlineIds = new HashSet<>(onlinePlayers.size());
        for (ServerPlayer player : onlinePlayers) {
            onlineIds.add(player.getUUID());
        }

        for (VirtualEntity<?> entity : entities.values()) {
            // 1. Prune viewers who are no longer online
            if (!entity.viewers().isEmpty()) {
                List<UUID> stale = null;
                for (UUID viewerId : entity.viewers()) {
                    if (!onlineIds.contains(viewerId)) {
                        if (stale == null) {
                            stale = new ArrayList<>();
                        }
                        stale.add(viewerId);
                    }
                }
                if (stale != null) {
                    for (UUID id : stale) {
                        entity.removeViewerSilent(id);
                    }
                }
            }

            // 2. Sync viewers against online players
            for (ServerPlayer player : onlinePlayers) {
                boolean inRange = entity.isInRange(player);
                boolean watching = entity.hasViewer(player.getUUID());
                if (inRange && !watching) {
                    entity.addViewer(player);
                } else if (!inRange && watching) {
                    entity.removeViewer(player);
                }
            }

            // 3. Flush dirty entity metadata to active viewers
            entity.flushDirtyToViewers(server);
        }
    }

    public void onPlayerDisconnect(UUID playerId) {
        if (playerId == null) {
            return;
        }
        for (VirtualEntity<?> entity : entities.values()) {
            entity.removeViewerSilent(playerId);
        }
    }

    public void onPlayerChangeDimension(ServerPlayer player) {
        if (player == null) {
            return;
        }
        for (VirtualEntity<?> entity : entities.values()) {
            if (entity.hasViewer(player.getUUID()) && !entity.dimension().equals(player.level().dimension())) {
                entity.removeViewer(player);
            }
        }
    }
}
