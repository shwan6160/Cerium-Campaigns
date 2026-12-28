package com.cerium.campaigns.minecraft;

import com.cerium.campaigns.core.model.Campaign;
import com.cerium.campaigns.core.model.ConquestPoint;
import com.cerium.campaigns.core.model.PoI;
import com.cerium.campaigns.core.model.Team;
import net.fabricmc.fabric.api.permission.v1.PermissionNode;
import net.fabricmc.fabric.api.permission.v1.PermissionPredicates;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionLevel;

import java.util.Optional;
import java.util.function.Predicate;

/**
 * Granular LuckPerms-compatible permission nodes backed by Fabric's official fabric-permission-api-v1.
 * Falls back to vanilla PermissionLevel (ALL / GAMEMASTERS) when no permission provider is installed.
 */
public final class CampaignPermissions {

    // Master admin bypass node
    public static final PermissionNode<Boolean> ADMIN = node("command.admin");

    // Campaign lifecycle
    public static final PermissionNode<Boolean> CAMPAIGN_LIST = node("command.campaign.list");
    public static final PermissionNode<Boolean> CAMPAIGN_CREATE = node("command.campaign.create");
    public static final PermissionNode<Boolean> CAMPAIGN_CONTROL = node("command.campaign.control");
    public static final PermissionNode<Boolean> CAMPAIGN_DELETE = node("command.campaign.delete");

    // Team management
    public static final PermissionNode<Boolean> TEAM_LIST = node("command.team.list");
    public static final PermissionNode<Boolean> TEAM_MANAGE = node("command.team.manage");
    public static final PermissionNode<Boolean> TEAM_JOIN = node("command.team.join");
    public static final PermissionNode<Boolean> TEAM_LEAVE = node("command.team.leave");
    public static final PermissionNode<Boolean> TEAM_ASSIGN = node("command.team.assign");

    // PoI & supply management
    public static final PermissionNode<Boolean> POI_LIST = node("command.poi.list");
    public static final PermissionNode<Boolean> POI_MANAGE = node("command.poi.manage");
    public static final PermissionNode<Boolean> POI_SUPPLY_INFO = node("command.poi.supply.info");
    public static final PermissionNode<Boolean> POI_SUPPLY_MANAGE_OWN = node("command.poi.supply.manage.own");
    public static final PermissionNode<Boolean> POI_SUPPLY_MANAGE_ANY = node("command.poi.supply.manage.any");

    private CampaignPermissions() {
    }

    private static PermissionNode<Boolean> node(String path) {
        return PermissionNode.of(CeriumCampaignsMod.MOD_ID, path);
    }

    public static Predicate<CommandSourceStack> requireAdminOr(
            PermissionNode<Boolean> node,
            PermissionLevel fallback
    ) {
        return PermissionPredicates.custom(
                ctx -> ctx.checkPermission(ADMIN.key(), PermissionLevel.GAMEMASTERS)
                        || ctx.checkPermission(node.key(), fallback),
                fallback == PermissionLevel.ALL
        );
    }

    public static Predicate<CommandSourceStack> requireSupplyManage() {
        return PermissionPredicates.custom(
                ctx -> ctx.checkPermission(ADMIN.key(), PermissionLevel.GAMEMASTERS)
                        || ctx.checkPermission(POI_SUPPLY_MANAGE_ANY.key(), PermissionLevel.GAMEMASTERS)
                        || ctx.checkPermission(POI_SUPPLY_MANAGE_OWN.key(), PermissionLevel.ALL),
                true
        );
    }

    public static boolean has(
            CommandSourceStack source,
            PermissionNode<Boolean> node,
            PermissionLevel fallback
    ) {
        if (source.checkPermission(ADMIN.key(), PermissionLevel.GAMEMASTERS)) {
            return true;
        }
        return source.checkPermission(node.key(), fallback);
    }

    public static boolean canManageAnySupply(CommandSourceStack source) {
        return has(source, POI_SUPPLY_MANAGE_ANY, PermissionLevel.GAMEMASTERS);
    }

    public static boolean canUseSupplyCommands(CommandSourceStack source) {
        return canManageAnySupply(source)
                || source.checkPermission(POI_SUPPLY_MANAGE_OWN.key(), PermissionLevel.ALL);
    }

    /**
     * Checks whether the command source may add/remove/sync supply chests on the given PoI:
     * - OP / admins (command.admin or command.poi.supply.manage.any): allowed for any PoI.
     * - Regular players (command.poi.supply.manage.own): allowed only if their team owns the PoI.
     */
    public static boolean canManagePoiSupply(CommandSourceStack source, Campaign campaign, PoI poi) {
        if (canManageAnySupply(source)) {
            return true;
        }
        if (!source.checkPermission(POI_SUPPLY_MANAGE_OWN.key(), PermissionLevel.ALL)) {
            return false;
        }
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            return false;
        }
        Optional<String> ownerTeamId = poi.conquestPoint().flatMap(ConquestPoint::ownerTeamId);
        if (ownerTeamId.isEmpty()) {
            return false;
        }
        Optional<Team> playerTeam = campaign.findTeamOfPlayer(player.getUUID());
        return playerTeam.isPresent() && playerTeam.get().id().equals(ownerTeamId.get());
    }
}
