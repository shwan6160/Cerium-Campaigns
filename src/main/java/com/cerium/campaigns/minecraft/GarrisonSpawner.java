package com.cerium.campaigns.minecraft;

import com.cerium.campaigns.core.CampaignManager;
import com.cerium.campaigns.core.logic.SupplyCalculator;
import com.cerium.campaigns.core.model.BlockCoord;
import com.cerium.campaigns.core.model.Campaign;
import com.cerium.campaigns.core.model.ConquestPoint;
import com.cerium.campaigns.core.model.GarrisonTier;
import com.cerium.campaigns.core.model.PoI;
import com.cerium.campaigns.core.model.SupplyStock;
import com.cerium.campaigns.core.model.Team;
import com.cerium.campaigns.virtual.PoIBeaconRenderer.PoiKey;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.monster.skeleton.Skeleton;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Spawns, equips, and tracks conditional vanilla garrison mobs for CONQUEST PoIs.
 * Never sets persistenceRequired; all spawned UUIDs are tracked in memory and discarded
 * when engagement ends, capture finishes, or the server stops.
 */
public final class GarrisonSpawner {

    private static final double WAVE_FOOD_COST_TIER_1 = 8.0;
    private static final double WAVE_FOOD_COST_TIER_2 = 12.0;
    private static final double WAVE_FOOD_COST_TIER_3 = 16.0;
    private static final int WAVE_IRON_INGOT_COST_TIER_2 = 4;
    private static final int WAVE_IRON_BLOCK_COST_TIER_3 = 1;

    public record GarrisonMeta(PoiKey poiKey, String ownerTeamId) {
    }

    private final Map<PoiKey, Set<UUID>> mobsByPoi = new HashMap<>();
    private final Map<UUID, GarrisonMeta> metaByUuid = new HashMap<>();

    /**
     * Spawns a garrison wave for an owned PoI according to its current supply tier.
     * Consumes wave upkeep resources from the PoI's SupplyStock.
     */
    public int spawnWave(ServerLevel level, Campaign campaign, PoI poi) {
        ConquestPoint cp = poi.conquestPoint().orElse(null);
        if (cp == null) {
            return 0;
        }
        String ownerTeamId = cp.ownerTeamId().orElse(null);
        if (ownerTeamId == null) {
            return 0;
        }
        Team ownerTeam = campaign.getTeam(ownerTeamId).orElse(null);
        if (ownerTeam == null) {
            return 0;
        }

        GarrisonTier tier = SupplyCalculator.determineTier(cp.supplyStock(), campaign.config());
        if (tier == GarrisonTier.TIER_0) {
            return 0;
        }

        // Consume wave supply cost
        SupplyStock afterCost = switch (tier) {
            case TIER_0 -> cp.supplyStock();
            case TIER_1 -> cp.supplyStock().consumeFood(WAVE_FOOD_COST_TIER_1);
            case TIER_2 -> cp.supplyStock().consumeFood(WAVE_FOOD_COST_TIER_2).consumeIron(WAVE_IRON_INGOT_COST_TIER_2, 0);
            case TIER_3 -> cp.supplyStock().consumeFood(WAVE_FOOD_COST_TIER_3).consumeIron(0, WAVE_IRON_BLOCK_COST_TIER_3);
        };
        campaign.setPoISupplyStock(poi.id(), afterCost);

        PoiKey key = new PoiKey(campaign.id(), poi.id());
        RegistryAccess registries = level.registryAccess();
        ItemStack bannerStack = BannerHelper.createBannerStack(ownerTeam, registries);

        int spawned = 0;
        int zombieCount = 3;
        int skeletonCount = 2;

        for (int i = 0; i < zombieCount; i++) {
            Zombie zombie = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.EVENT);
            if (zombie != null) {
                placeNearCenter(level, zombie, poi.center(), i, zombieCount + skeletonCount);
                configureFootSoldier(zombie, tier, true, bannerStack, registries, campaign, ownerTeam);
                if (level.addFreshEntity(zombie)) {
                    trackMob(key, ownerTeamId, zombie.getUUID());
                    spawned++;
                }
            }
        }

        for (int i = 0; i < skeletonCount; i++) {
            Skeleton skeleton = EntityTypes.SKELETON.create(level, EntitySpawnReason.EVENT);
            if (skeleton != null) {
                placeNearCenter(level, skeleton, poi.center(), zombieCount + i, zombieCount + skeletonCount);
                configureFootSoldier(skeleton, tier, false, bannerStack, registries, campaign, ownerTeam);
                if (level.addFreshEntity(skeleton)) {
                    trackMob(key, ownerTeamId, skeleton.getUUID());
                    spawned++;
                }
            }
        }

        if (tier == GarrisonTier.TIER_3) {
            IronGolem boss = EntityTypes.IRON_GOLEM.create(level, EntitySpawnReason.EVENT);
            if (boss != null) {
                placeNearCenter(level, boss, poi.center(), 0, 1);
                configureGolemBoss(boss, bannerStack, campaign, ownerTeam);
                if (level.addFreshEntity(boss)) {
                    trackMob(key, ownerTeamId, boss.getUUID());
                    spawned++;
                }
            }
        }

        return spawned;
    }

    public int countAliveInRadius(ServerLevel level, PoiKey key, PoI poi) {
        Set<UUID> uuids = mobsByPoi.get(key);
        if (uuids == null || uuids.isEmpty()) {
            return 0;
        }
        int alive = 0;
        double maxDistSq = Math.pow(poi.radius() + 8.0, 2);
        Iterator<UUID> it = uuids.iterator();
        while (it.hasNext()) {
            UUID id = it.next();
            Entity entity = level.getEntity(id);
            if (entity == null || !entity.isAlive() || entity.isRemoved()) {
                it.remove();
                metaByUuid.remove(id);
                continue;
            }
            if (poi.center().horizontalDistanceSquared(entity.getX(), entity.getZ()) <= maxDistSq) {
                alive++;
            }
        }
        if (uuids.isEmpty()) {
            mobsByPoi.remove(key);
        }
        return alive;
    }

    public void despawnForPoI(MinecraftServer server, PoiKey key) {
        Set<UUID> uuids = mobsByPoi.remove(key);
        if (uuids == null || uuids.isEmpty()) {
            return;
        }
        for (UUID id : uuids) {
            metaByUuid.remove(id);
            discardAcrossLevels(server, id);
        }
    }

    public void despawnAll(MinecraftServer server) {
        for (UUID id : Set.copyOf(metaByUuid.keySet())) {
            discardAcrossLevels(server, id);
        }
        mobsByPoi.clear();
        metaByUuid.clear();
    }

    public void onEntityRemoved(UUID entityId) {
        GarrisonMeta meta = metaByUuid.remove(entityId);
        if (meta != null) {
            Set<UUID> set = mobsByPoi.get(meta.poiKey());
            if (set != null) {
                set.remove(entityId);
                if (set.isEmpty()) {
                    mobsByPoi.remove(meta.poiKey());
                }
            }
        }
    }

    /**
     * Prevents friendly fire between a garrison mob and its owning team's players
     * or between garrison mobs defending the same PoI.
     */
    public boolean shouldCancelDamage(LivingEntity target, DamageSource source, CampaignManager manager) {
        Entity attacker = source.getEntity();
        if (attacker == null) {
            return false;
        }

        GarrisonMeta targetMeta = metaByUuid.get(target.getUUID());
        GarrisonMeta attackerMeta = metaByUuid.get(attacker.getUUID());

        // Garrison vs Garrison of the same team
        if (targetMeta != null && attackerMeta != null
                && targetMeta.ownerTeamId().equals(attackerMeta.ownerTeamId())) {
            return true;
        }

        // Owning team player attacking own garrison
        if (targetMeta != null && attacker instanceof ServerPlayer player) {
            return isMemberOfTeam(manager, targetMeta.poiKey().campaignId(), targetMeta.ownerTeamId(), player.getUUID());
        }

        // Garrison attacking owning team player
        if (attackerMeta != null && target instanceof ServerPlayer player) {
            return isMemberOfTeam(manager, attackerMeta.poiKey().campaignId(), attackerMeta.ownerTeamId(), player.getUUID());
        }

        return false;
    }

    private void configureFootSoldier(
            Mob mob,
            GarrisonTier tier,
            boolean melee,
            ItemStack bannerStack,
            RegistryAccess registries,
            Campaign campaign,
            Team ownerTeam
    ) {
        // Attributes scaled for endgame survival gear
        double maxHealth = switch (tier) {
            case TIER_0, TIER_1 -> 36.0;
            case TIER_2 -> 50.0;
            case TIER_3 -> 68.0;
        };
        double attackDamage = switch (tier) {
            case TIER_0, TIER_1 -> 6.0;
            case TIER_2 -> 8.0;
            case TIER_3 -> 11.0;
        };
        double knockbackResist = switch (tier) {
            case TIER_0, TIER_1 -> 0.2;
            case TIER_2 -> 0.4;
            case TIER_3 -> 0.65;
        };

        setAttributeBase(mob, Attributes.MAX_HEALTH, maxHealth);
        setAttributeBase(mob, Attributes.ATTACK_DAMAGE, attackDamage);
        setAttributeBase(mob, Attributes.KNOCKBACK_RESISTANCE, knockbackResist);
        setAttributeBase(mob, Attributes.FOLLOW_RANGE, 36.0);
        mob.setHealth((float) maxHealth);

        // Head slot: team banner (also prevents daytime undead burning!)
        mob.setItemSlot(EquipmentSlot.HEAD, bannerStack.copy());

        // Tiered weapons & armor
        if (tier == GarrisonTier.TIER_1) {
            if (!melee) {
                mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
            }
        } else if (tier == GarrisonTier.TIER_2 || tier == GarrisonTier.TIER_3) {
            boolean enchanted = (tier == GarrisonTier.TIER_3);

            ItemStack chest = new ItemStack(Items.IRON_CHESTPLATE);
            ItemStack legs = new ItemStack(Items.IRON_LEGGINGS);
            ItemStack boots = new ItemStack(Items.IRON_BOOTS);
            if (enchanted) {
                enchant(chest, Enchantments.PROTECTION, 2, registries);
                enchant(legs, Enchantments.PROTECTION, 2, registries);
                enchant(boots, Enchantments.PROTECTION, 2, registries);
            }
            mob.setItemSlot(EquipmentSlot.CHEST, chest);
            mob.setItemSlot(EquipmentSlot.LEGS, legs);
            mob.setItemSlot(EquipmentSlot.FEET, boots);

            if (melee) {
                ItemStack sword = new ItemStack(Items.IRON_SWORD);
                if (enchanted) {
                    enchant(sword, Enchantments.SHARPNESS, 2, registries);
                }
                mob.setItemSlot(EquipmentSlot.MAINHAND, sword);
                mob.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
            } else {
                ItemStack bow = new ItemStack(Items.BOW);
                if (enchanted) {
                    enchant(bow, Enchantments.POWER, 2, registries);
                }
                mob.setItemSlot(EquipmentSlot.MAINHAND, bow);
            }
        }

        disableAllDrops(mob);
        mob.setCustomName(Component.literal("[" + ownerTeam.displayName() + "] 수비병")
                .withStyle(style -> style.withColor(ownerTeam.color().rgb())));
        mob.setCustomNameVisible(false);

        installFriendOrFoeTargetAI(mob, campaign, ownerTeam.id());
    }

    private void configureGolemBoss(
            IronGolem golem,
            ItemStack bannerStack,
            Campaign campaign,
            Team ownerTeam
    ) {
        setAttributeBase(golem, Attributes.MAX_HEALTH, 160.0);
        setAttributeBase(golem, Attributes.ATTACK_DAMAGE, 18.0);
        setAttributeBase(golem, Attributes.KNOCKBACK_RESISTANCE, 1.0);
        setAttributeBase(golem, Attributes.FOLLOW_RANGE, 40.0);
        golem.setHealth(160.0f);

        golem.setItemSlot(EquipmentSlot.HEAD, bannerStack.copy());
        disableAllDrops(golem);

        golem.setCustomName(Component.literal("[" + ownerTeam.displayName() + "] 수비대장")
                .withStyle(style -> style.withColor(ownerTeam.color().rgb()).withBold(true)));
        golem.setCustomNameVisible(true);

        installFriendOrFoeTargetAI(golem, campaign, ownerTeam.id());
    }

    private static void installFriendOrFoeTargetAI(Mob mob, Campaign campaign, String ownerTeamId) {
        mob.targetSelector.removeAllGoals(goal -> true);
        mob.targetSelector.addGoal(1, new NearestAttackableTargetGoal<>(
                mob,
                ServerPlayer.class,
                10,
                true,
                false,
                (living, level) -> {
                    if (!(living instanceof ServerPlayer player)) {
                        return false;
                    }
                    if (player.isCreative() || player.isSpectator() || !player.isAlive()) {
                        return false;
                    }
                    Optional<Team> playerTeam = campaign.findTeamOfPlayer(player.getUUID());
                    return playerTeam.isEmpty() || !playerTeam.get().id().equals(ownerTeamId);
                }
        ));
    }

    private static void placeNearCenter(ServerLevel level, Mob mob, BlockCoord center, int index, int total) {
        double angle = (2.0 * Math.PI * index) / Math.max(1, total);
        double offset = total > 1 ? 4.0 : 1.5;
        int x = (int) Math.round(center.x() + Math.cos(angle) * offset);
        int z = (int) Math.round(center.z() + Math.sin(angle) * offset);
        int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        int y = Math.abs(surfaceY - center.y()) <= 10 ? surfaceY : center.y() + 1;
        mob.setPos(x + 0.5, y, z + 0.5);
    }

    private static void setAttributeBase(Mob mob, Holder<Attribute> attribute, double value) {
        AttributeInstance instance = mob.getAttribute(attribute);
        if (instance != null) {
            instance.setBaseValue(value);
        }
    }

    private static void enchant(ItemStack stack, ResourceKey<Enchantment> key, int level, RegistryAccess registries) {
        registries.lookup(Registries.ENCHANTMENT)
                .flatMap(reg -> reg.get(key))
                .ifPresent(holder -> stack.enchant(holder, level));
    }

    private static void disableAllDrops(Mob mob) {
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            mob.setDropChance(slot, 0.0f);
        }
    }

    private void trackMob(PoiKey key, String ownerTeamId, UUID mobId) {
        mobsByPoi.computeIfAbsent(key, _ -> new HashSet<>()).add(mobId);
        metaByUuid.put(mobId, new GarrisonMeta(key, ownerTeamId));
    }

    private static void discardAcrossLevels(MinecraftServer server, UUID entityId) {
        for (ServerLevel level : server.getAllLevels()) {
            Entity entity = level.getEntity(entityId);
            if (entity != null) {
                entity.discard();
                return;
            }
        }
    }

    private static boolean isMemberOfTeam(CampaignManager manager, String campaignId, String teamId, UUID playerId) {
        return manager.getCampaign(campaignId)
                .flatMap(c -> c.getTeam(teamId))
                .map(t -> t.hasMember(playerId))
                .orElse(false);
    }
}
