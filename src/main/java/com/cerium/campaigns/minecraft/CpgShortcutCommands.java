package com.cerium.campaigns.minecraft;

import com.cerium.campaigns.core.CampaignManager;
import com.cerium.campaigns.core.model.Campaign;
import com.cerium.campaigns.core.model.PoI;
import com.cerium.campaigns.core.model.Team;
import com.cerium.campaigns.minecraft.gui.CampaignMenuGui;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.suggestions.SuggestionProviders;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionLevel;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Player-friendly /cpg shortcut commands with automatic campaign & current-PoI resolution
 * and vanilla ChestMenu GUI entry (/cpg).
 */
public final class CpgShortcutCommands {

    private static final Predicate<CommandSourceStack> CAN_JOIN =
            CampaignPermissions.requireAdminOr(CampaignPermissions.TEAM_JOIN, PermissionLevel.ALL);
    private static final Predicate<CommandSourceStack> CAN_LEAVE =
            CampaignPermissions.requireAdminOr(CampaignPermissions.TEAM_LEAVE, PermissionLevel.ALL);
    private static final Predicate<CommandSourceStack> CAN_SUPPLY_INFO =
            CampaignPermissions.requireAdminOr(CampaignPermissions.POI_SUPPLY_INFO, PermissionLevel.ALL);
    private static final Predicate<CommandSourceStack> CAN_SUPPLY_MANAGE =
            CampaignPermissions.requireSupplyManage();

    private static final SuggestionProvider<CommandSourceStack> SUGGEST_CAMPAIGNS = SuggestionProviders.serverOnly((server, ctx, builder) ->
            CeriumCampaignsMod.campaignManager()
                    .map(mgr -> suggestMatching(mgr.campaigns().stream().map(Campaign::id).toList(), builder))
                    .orElseGet(builder::buildFuture));

    private static final SuggestionProvider<CommandSourceStack> SUGGEST_AUTO_TEAMS = SuggestionProviders.serverOnly((server, ctx, builder) ->
            CeriumCampaignsMod.campaignManager()
                    .flatMap(mgr -> resolveDefaultCampaign(mgr, null))
                    .map(c -> suggestMatching(c.teams().keySet(), builder))
                    .orElseGet(builder::buildFuture));

    private CpgShortcutCommands() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("cpg")
                .executes(ctx -> openMenu(ctx, null))
                .then(Commands.literal("menu")
                        .executes(ctx -> openMenu(ctx, null))
                        .then(Commands.argument("id", StringArgument.word())
                                .suggests(SUGGEST_CAMPAIGNS)
                                .executes(ctx -> openMenu(ctx, StringArgument.getString(ctx, "id")))))
                .then(Commands.literal("join").requires(CAN_JOIN)
                        .then(Commands.argument("teamId", StringArgument.word())
                                .suggests(SUGGEST_AUTO_TEAMS)
                                .executes(CpgShortcutCommands::joinAuto)))
                .then(Commands.literal("leave").requires(CAN_LEAVE)
                        .executes(CpgShortcutCommands::leaveAuto))
                .then(Commands.literal("info").requires(CAN_SUPPLY_INFO)
                        .executes(CpgShortcutCommands::infoAuto))
                .then(Commands.literal("supply")
                        .then(Commands.literal("add").requires(CAN_SUPPLY_MANAGE)
                                .executes(ctx -> supplyAddAuto(ctx, null))
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .executes(ctx -> supplyAddAuto(ctx, BlockPosArgument.getLoadedBlockPos(ctx, "pos")))))
                        .then(Commands.literal("remove").requires(CAN_SUPPLY_MANAGE)
                                .executes(ctx -> supplyRemoveAuto(ctx, null))
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .executes(ctx -> supplyRemoveAuto(ctx, BlockPosArgument.getLoadedBlockPos(ctx, "pos")))))
                        .then(Commands.literal("sync").requires(CAN_SUPPLY_MANAGE)
                                .executes(CpgShortcutCommands::supplySyncAuto))
                        .then(Commands.literal("info").requires(CAN_SUPPLY_INFO)
                                .executes(CpgShortcutCommands::supplyInfoAuto))));
    }

    private static int openMenu(CommandContext<CommandSourceStack> ctx, String explicitCampaignId) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        CampaignManager manager = requireManager();
        Campaign campaign = explicitCampaignId != null
                ? manager.getCampaign(explicitCampaignId).orElseThrow(() -> error("존재하지 않는 캠페인입니다: " + explicitCampaignId))
                : requireDefaultCampaign(manager, player);

        CampaignMenuGui.openMainMenu(player, manager, campaign);
        return 1;
    }

    private static int joinAuto(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        CampaignManager manager = requireManager();
        Campaign campaign = requireDefaultCampaign(manager, player);
        String teamId = StringArgument.getString(ctx, "teamId");
        try {
            campaign.joinTeam(teamId, player.getUUID());
            saveSilently(manager);
            Team team = campaign.getTeam(teamId).orElseThrow();
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "[" + campaign.id() + "] 진영 '" + team.displayName() + "'에 합류했습니다."
            ).withStyle(style -> style.withColor(team.color().rgb())), false);
            return 1;
        } catch (IllegalArgumentException e) {
            throw error(e.getMessage());
        }
    }

    private static int leaveAuto(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        CampaignManager manager = requireManager();
        Campaign campaign = requireDefaultCampaign(manager, player);
        if (!campaign.leaveTeam(player.getUUID())) {
            throw error("소속된 진영이 없습니다.");
        }
        saveSilently(manager);
        ctx.getSource().sendSuccess(() -> Component.literal(
                "[" + campaign.id() + "] 진영에서 탈퇴했습니다."
        ).withStyle(ChatFormatting.YELLOW), false);
        return 1;
    }

    private static int infoAuto(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        CampaignManager manager = requireManager();
        Optional<CampaignPoi> standing = findCampaignPoiAtPlayer(manager, player);
        if (standing.isPresent()) {
            CampaignPoi cp = standing.get();
            return CampaignCommands.executeSupplyInfo(ctx.getSource(), cp.campaign(), cp.poi().id());
        }
        Campaign campaign = requireDefaultCampaign(manager, player);
        String teamName = campaign.findTeamOfPlayer(player.getUUID()).map(Team::displayName).orElse("무소속");
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(
                "[%s] 상태: %s | 내 진영: %s | 거점 %d개 (거점 안에서 /cpg info 입력 시 상세 보급 현황 표시)",
                campaign.id(), campaign.state().id(), teamName, campaign.pois().size()
        )).withStyle(ChatFormatting.GOLD), false);
        return 1;
    }

    private static int supplyAddAuto(CommandContext<CommandSourceStack> ctx, BlockPos explicitPos) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        CampaignManager manager = requireManager();
        CampaignPoi target = requireStandingPoi(manager, player);
        return CampaignCommands.executeAddSupplyChest(ctx.getSource(), manager, target.campaign(), target.poi().id(), explicitPos);
    }

    private static int supplyRemoveAuto(CommandContext<CommandSourceStack> ctx, BlockPos explicitPos) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        CampaignManager manager = requireManager();
        CampaignPoi target = requireStandingPoi(manager, player);
        return CampaignCommands.executeRemoveSupplyChest(ctx.getSource(), manager, target.campaign(), target.poi().id(), explicitPos);
    }

    private static int supplySyncAuto(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        CampaignManager manager = requireManager();
        CampaignPoi target = requireStandingPoi(manager, player);
        return CampaignCommands.executeSyncSupply(ctx.getSource(), manager, target.campaign(), target.poi().id());
    }

    private static int supplyInfoAuto(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        CampaignManager manager = requireManager();
        CampaignPoi target = requireStandingPoi(manager, player);
        return CampaignCommands.executeSupplyInfo(ctx.getSource(), target.campaign(), target.poi().id());
    }

    // --- Context auto-inference helpers ---

    private record CampaignPoi(Campaign campaign, PoI poi) {
    }

    private static CampaignPoi requireStandingPoi(CampaignManager manager, ServerPlayer player) throws CommandSyntaxException {
        return findCampaignPoiAtPlayer(manager, player)
                .orElseThrow(() -> error("현재 서 있는 위치에 거점이 없습니다. 거점 반경 안에서 실행하거나 /campaign <id> poi supply ... 를 사용해 주세요."));
    }

    private static Optional<CampaignPoi> findCampaignPoiAtPlayer(CampaignManager manager, ServerPlayer player) {
        // Prefer active campaigns first
        for (Campaign campaign : manager.campaigns()) {
            if (!campaign.isActive()) {
                continue;
            }
            Optional<PoI> poi = CampaignMenuGui.findPoiAtPlayer(campaign, player);
            if (poi.isPresent()) {
                return Optional.of(new CampaignPoi(campaign, poi.get()));
            }
        }
        // Fallback to any campaign (useful while configuring idle campaigns)
        for (Campaign campaign : manager.campaigns()) {
            Optional<PoI> poi = CampaignMenuGui.findPoiAtPlayer(campaign, player);
            if (poi.isPresent()) {
                return Optional.of(new CampaignPoi(campaign, poi.get()));
            }
        }
        return Optional.empty();
    }

    private static Campaign requireDefaultCampaign(CampaignManager manager, ServerPlayer player) throws CommandSyntaxException {
        return resolveDefaultCampaign(manager, player)
                .orElseThrow(() -> error("등록된 캠페인이 없습니다."));
    }

    private static Optional<Campaign> resolveDefaultCampaign(CampaignManager manager, ServerPlayer player) {
        if (player != null) {
            Optional<CampaignPoi> standing = findCampaignPoiAtPlayer(manager, player);
            if (standing.isPresent()) {
                return Optional.of(standing.get().campaign());
            }
            for (Campaign campaign : manager.campaigns()) {
                if (campaign.isActive() && campaign.findTeamOfPlayer(player.getUUID()).isPresent()) {
                    return Optional.of(campaign);
                }
            }
        }
        List<Campaign> active = new ArrayList<>();
        for (Campaign campaign : manager.campaigns()) {
            if (campaign.isActive()) {
                active.add(campaign);
            }
        }
        if (!active.isEmpty()) {
            return Optional.of(active.getFirst());
        }
        return manager.campaigns().stream().findFirst();
    }

    private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestMatching(
            Iterable<String> candidates,
            com.mojang.brigadier.suggestion.SuggestionsBuilder builder
    ) {
        String remaining = builder.getRemainingLowerCase();
        for (String candidate : candidates) {
            if (candidate.toLowerCase(Locale.ROOT).startsWith(remaining)) {
                builder.suggest(candidate);
            }
        }
        return builder.buildFuture();
    }

    private static CampaignManager requireManager() throws CommandSyntaxException {
        return CeriumCampaignsMod.campaignManager()
                .orElseThrow(() -> error("캠페인 매니저가 아직 초기화되지 않았습니다."));
    }

    private static void saveSilently(CampaignManager manager) {
        try {
            manager.saveAllDirty();
        } catch (IOException e) {
            CeriumCampaignsMod.LOGGER.error("Failed to save campaign after /cpg command", e);
        }
    }

    private static CommandSyntaxException error(String message) {
        return new SimpleCommandExceptionType(Component.literal(message).withStyle(ChatFormatting.RED)).create();
    }
}
