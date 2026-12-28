package com.cerium.campaigns.virtual;

import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Packet-only virtual entity backed by an unspawned vanilla Entity instance.
 * Never added to any ServerLevel, ensuring zero world entity or chunk NBT pollution
 * while sharing Entity.ENTITY_COUNTER and native SynchedEntityData serialization.
 */
public final class VirtualEntity<T extends Entity> {

    private final T backing;
    private final ResourceKey<Level> dimension;
    private final double x;
    private final double y;
    private final double z;
    private final float xRot;
    private final float yRot;
    private final double viewDistanceSquared;
    private final Set<UUID> viewers = new HashSet<>();

    private boolean dirty;

    public VirtualEntity(
            T backing,
            ResourceKey<Level> dimension,
            double x,
            double y,
            double z,
            float xRot,
            float yRot,
            double viewDistanceBlocks
    ) {
        this.backing = Objects.requireNonNull(backing, "backing");
        this.dimension = Objects.requireNonNull(dimension, "dimension");
        this.x = x;
        this.y = y;
        this.z = z;
        this.xRot = xRot;
        this.yRot = yRot;
        this.viewDistanceSquared = Math.max(1.0, viewDistanceBlocks) * Math.max(1.0, viewDistanceBlocks);
        this.backing.setPos(x, y, z);
    }

    public T backing() {
        return backing;
    }

    public int entityId() {
        return backing.getId();
    }

    public UUID uuid() {
        return backing.getUUID();
    }

    public ResourceKey<Level> dimension() {
        return dimension;
    }

    public double x() {
        return x;
    }

    public double y() {
        return y;
    }

    public double z() {
        return z;
    }

    public double viewDistanceSquared() {
        return viewDistanceSquared;
    }

    public Set<UUID> viewers() {
        return Collections.unmodifiableSet(viewers);
    }

    public boolean hasViewer(UUID playerId) {
        return viewers.contains(playerId);
    }

    public boolean isDirty() {
        return dirty || backing.getEntityData().isDirty();
    }

    public void markDirty() {
        this.dirty = true;
    }

    public boolean isInRange(ServerPlayer player) {
        if (player == null || player.isRemoved()) {
            return false;
        }
        if (!player.level().dimension().equals(dimension)) {
            return false;
        }
        double dx = player.getX() - x;
        double dz = player.getZ() - z;
        return (dx * dx + dz * dz) <= viewDistanceSquared;
    }

    void addViewer(ServerPlayer player) {
        if (!viewers.add(player.getUUID())) {
            return;
        }
        ClientboundAddEntityPacket addPacket = new ClientboundAddEntityPacket(
                backing.getId(),
                backing.getUUID(),
                x,
                y,
                z,
                xRot,
                yRot,
                backing.getType(),
                0,
                Vec3.ZERO,
                yRot
        );
        player.connection.send(addPacket);

        List<SynchedEntityData.DataValue<?>> initialData = backing.getEntityData().getNonDefaultValues();
        if (initialData != null && !initialData.isEmpty()) {
            player.connection.send(new ClientboundSetEntityDataPacket(backing.getId(), initialData));
        }
    }

    void removeViewer(ServerPlayer player) {
        if (!viewers.remove(player.getUUID())) {
            return;
        }
        player.connection.send(new ClientboundRemoveEntitiesPacket(backing.getId()));
    }

    void removeViewerSilent(UUID playerId) {
        viewers.remove(playerId);
    }

    void despawnForAll(MinecraftServer server) {
        if (viewers.isEmpty()) {
            return;
        }
        ClientboundRemoveEntitiesPacket removePacket = new ClientboundRemoveEntitiesPacket(backing.getId());
        for (UUID viewerId : viewers) {
            ServerPlayer player = server.getPlayerList().getPlayer(viewerId);
            if (player != null) {
                player.connection.send(removePacket);
            }
        }
        viewers.clear();
    }

    void flushDirtyToViewers(MinecraftServer server) {
        List<SynchedEntityData.DataValue<?>> dirtyValues = backing.getEntityData().packDirty();
        if (dirtyValues == null || dirtyValues.isEmpty()) {
            if (!dirty) {
                return;
            }
            dirtyValues = backing.getEntityData().getNonDefaultValues();
        }
        this.dirty = false;

        if (dirtyValues == null || dirtyValues.isEmpty() || viewers.isEmpty()) {
            return;
        }
        ClientboundSetEntityDataPacket dataPacket = new ClientboundSetEntityDataPacket(backing.getId(), dirtyValues);
        for (UUID viewerId : viewers) {
            ServerPlayer player = server.getPlayerList().getPlayer(viewerId);
            if (player != null) {
                player.connection.send(dataPacket);
            }
        }
    }
}
