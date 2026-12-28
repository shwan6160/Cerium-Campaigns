package com.cerium.campaigns.minecraft;

import com.cerium.campaigns.core.CampaignManager;
import com.cerium.campaigns.core.logic.SupplyCalculator;
import com.cerium.campaigns.core.model.BlockCoord;
import com.cerium.campaigns.core.model.Campaign;
import com.cerium.campaigns.core.model.ConquestPoint;
import com.cerium.campaigns.core.model.GameMode;
import com.cerium.campaigns.core.model.GarrisonTier;
import com.cerium.campaigns.core.model.PoI;
import com.cerium.campaigns.core.model.SupplyStock;
import com.cerium.campaigns.core.model.Team;
import com.cerium.campaigns.core.model.TeamColor;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.suggestions.SuggestionProviders;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.io.IOException;
import java.time.Instant;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Brigadier command tree for /campaign management, team configuration, PoI management,
 * and supply chest linking.
 */
public final class CampaignCommands {

    private static final Set<String> RESERVED_IDS = Set.of("create", "start", "pause", "stop", "delete", "list");

    private static final Predicate<CommandSourceStack> CAN_LIST_CAMPAIGNS =
            CampaignPermissions.requireAdminOr(CampaignPermissions.CAMPAIGN_LIST, PermissionLevel.ALL);
    private static final Predicate<CommandSourceStack> CAN_CREATE_CAMPAIGN =
            CampaignPermissions.requireAdminOr(CampaignPermissions.CAMPAIGN_CREATE, PermissionLevel.GAMEMASTERS);
    private static final Predicate<CommandSourceStack> CAN_CONTROL_CAMPAIGN =
            CampaignPermissions.requireAdminOr(CampaignPermissions.CAMPAIGN_CONTROL, PermissionLevel.GAMEMASTERS);
    private static final Predicate<CommandSourceStack> CAN_DELETE_CAMPAIGN =
            CampaignPermissions.requireAdminOr(CampaignPermissions.CAMPAIGN_DELETE, PermissionLevel.GAMEMASTERS);
    private static final Predicate<CommandSourceStack> CAN_LIST_TEAMS =
            CampaignPermissions.requireAdminOr(CampaignPermissions.TEAM_LIST, PermissionLevel.ALL);
    private static final Predicate<CommandSourceStack> CAN_MANAGE_TEAMS =
            CampaignPermissions.requireAdminOr(CampaignPermissions.TEAM_MANAGE, PermissionLevel.GAMEMASTERS);
    private static final Predicate<CommandSourceStack> CAN_JOIN_TEAM =
            CampaignPermissions.requireAdminOr(CampaignPermissions.TEAM_JOIN, PermissionLevel.ALL);
    private static final Predicate<CommandSourceStack> CAN_LEAVE_TEAM =
            CampaignPermissions.requireAdminOr(CampaignPermissions.TEAM_LEAVE, PermissionLevel.ALL);
    private static final Predicate<CommandSourceStack> CAN_ASSIGN_TEAM =
            CampaignPermissions.requireAdminOr(CampaignPermissions.TEAM_ASSIGN, PermissionLevel.GAMEMASTERS);
    private static final Predicate<CommandSourceStack> CAN_LIST_POIS =
            CampaignPermissions.requireAdminOr(CampaignPermissions.POI_LIST, PermissionLevel.ALL);
    private static final Predicate<CommandSourceStack> CAN_MANAGE_POIS =
            CampaignPermissions.requireAdminOr(CampaignPermissions.POI_MANAGE, PermissionLevel.GAMEMASTERS);
    private static final Predicate<CommandSourceStack> CAN_SUPPLY_INFO =
            CampaignPermissions.requireAdminOr(CampaignPermissions.POI_SUPPLY_INFO, PermissionLevel.ALL);
    private static final Predicate<CommandSourceStack> CAN_SUPPLY_MANAGE =
            CampaignPermissions.requireSupplyManage();

    private static final SuggestionProvider<CommandSourceStack> SUGGEST_CAMPAIGNS = SuggestionProviders.serverOnly((server, ctx, builder) ->
            CeriumCampaignsMod.campaignManager()
                    .map(mgr -> suggestMatching(
                            mgr.campaigns().stream().map(Campaign::id).toList(), builder))
                    .orElseGet(builder::buildFuture));

    private static final SuggestionProvider<CommandSourceStack> SUGGEST_MODES = SuggestionProviders.serverOnly((server, ctx, builder) ->
            suggestMatching(java.util.List.of(GameMode.Conquest.ID), builder));

    private static final SuggestionProvider<CommandSourceStack> SUGGEST_COLORS = SuggestionProviders.serverOnly((server, ctx, builder) ->
            suggestMatching(
                    Arrays.stream(TeamColor.values()).map(TeamColor::id).toList(), builder));

    private static final SuggestionProvider<CommandSourceStack> SUGGEST_TEAMS = SuggestionProviders.serverOnly((server, ctx, builder) -> {
        String campaignId = StringArgument.getString(ctx, "id");
        return CeriumCampaignsMod.campaignManager()
                .flatMap(mgr -> mgr.getCampaign(campaignId))
                .map(c -> suggestMatching(c.teams().keySet(), builder))
                .orElseGet(builder::buildFuture);
    });

    private static final SuggestionProvider<CommandSourceStack> SUGGEST_TEAMS_OR_NEUTRAL = SuggestionProviders.serverOnly((server, ctx, builder) -> {
        String campaignId = StringArgument.getString(ctx, "id");
        return CeriumCampaignsMod.campaignManager()
                .flatMap(mgr -> mgr.getCampaign(campaignId))
                .map(c -> {
                    var names = new java.util.ArrayList<>(c.teams().keySet());
                    names.add("neutral");
                    return suggestMatching(names, builder);
                })
                .orElseGet(builder::buildFuture);
    });

    private static final SuggestionProvider<CommandSourceStack> SUGGEST_POIS = SuggestionProviders.serverOnly((server, ctx, builder) -> {
        String campaignId = StringArgument.getString(ctx, "id");
        return CeriumCampaignsMod.campaignManager()
                .flatMap(mgr -> mgr.getCampaign(campaignId))
                .map(c -> suggestMatching(c.pois().keySet(), builder))
                .orElseGet(builder::buildFuture);
    });

    private static java.util.concurrent.CompletableFuture<Suggestions> suggestMatching(
            Iterable<String> candidates,
            SuggestionsBuilder builder
    ) {
        String remaining = builder.getRemainingLowerCase();
        for (String candidate : candidates) {
            if (candidate.toLowerCase(Locale.ROOT).startsWith(remaining)) {
                builder.suggest(candidate);
            }
        }
        return builder.buildFuture();
    }

    private CampaignCommands() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("campaign")
                .then(Commands.literal("list").requires(CAN_LIST_CAMPAIGNS)
                        .executes(CampaignCommands::listCampaigns))
                .then(Commands.literal("create").requires(CAN_CREATE_CAMPAIGN)
                        .then(Commands.argument("id", StringArgument.word())
                                .executes(ctx -> createCampaign(ctx, GameMode.Conquest.ID))
                                .then(Commands.argument("mode", StringArgument.word())
                                        .suggests(SUGGEST_MODES)
                                        .executes(ctx -> createCampaign(ctx, StringArgument.getString(ctx, "mode"))))))
                .then(Commands.literal("start").requires(CAN_CONTROL_CAMPAIGN)
                        .then(Commands.argument("id", StringArgument.word())
                                .suggests(SUGGEST_CAMPAIGNS)
                                .executes(CampaignCommands::startCampaign)))
                .then(Commands.literal("pause").requires(CAN_CONTROL_CAMPAIGN)
                        .then(Commands.argument("id", StringArgument.word())
                                .suggests(SUGGEST_CAMPAIGNS)
                                .executes(CampaignCommands::pauseCampaign)))
                .then(Commands.literal("stop").requires(CAN_CONTROL_CAMPAIGN)
                        .then(Commands.argument("id", StringArgument.word())
                                .suggests(SUGGEST_CAMPAIGNS)
                                .executes(CampaignCommands::stopCampaign)))
                .then(Commands.literal("delete").requires(CAN_DELETE_CAMPAIGN)
                        .then(Commands.argument("id", StringArgument.word())
                                .suggests(SUGGEST_CAMPAIGNS)
                                .executes(CampaignCommands::deleteCampaign)))
                .then(Commands.argument("id", StringArgument.word())
                        .suggests(SUGGEST_CAMPAIGNS)
                        .then(buildTeamBranch())
                        .then(buildPoiBranch()));

        dispatcher.register(root);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> buildTeamBranch() {
        return Commands.literal("team")
                .then(Commands.literal("list").requires(CAN_LIST_TEAMS)
                        .executes(CampaignCommands::listTeams))
                .then(Commands.literal("create").requires(CAN_MANAGE_TEAMS)
                        .then(Commands.argument("teamId", StringArgument.word())
                                .then(Commands.argument("color", StringArgument.word())
                                        .suggests(SUGGEST_COLORS)
                                        .executes(ctx -> createTeam(ctx, StringArgument.getString(ctx, "teamId")))
                                        .then(Commands.argument("displayName", StringArgument.string())
                                                .executes(ctx -> createTeam(ctx, StringArgument.getString(ctx, "displayName")))))))
                .then(Commands.literal("remove").requires(CAN_MANAGE_TEAMS)
                        .then(Commands.argument("teamId", StringArgument.word())
                                .suggests(SUGGEST_TEAMS)
                                .executes(CampaignCommands::removeTeam)))
                .then(Commands.literal("join").requires(CAN_JOIN_TEAM)
                        .then(Commands.argument("teamId", StringArgument.word())
                                .suggests(SUGGEST_TEAMS)
                                .executes(ctx -> joinTeam(ctx, ctx.getSource().getPlayerOrException()))
                                .then(Commands.argument("player", EntityArgument.player()).requires(CAN_ASSIGN_TEAM)
                                        .executes(ctx -> joinTeam(ctx, EntityArgument.getPlayer(ctx, "player"))))))
                .then(Commands.literal("leave").requires(CAN_LEAVE_TEAM)
                        .executes(ctx -> leaveTeam(ctx, ctx.getSource().getPlayerOrException()))
                        .then(Commands.argument("player", EntityArgument.player()).requires(CAN_ASSIGN_TEAM)
                                .executes(ctx -> leaveTeam(ctx, EntityArgument.getPlayer(ctx, "player")))))
                .then(Commands.literal("color").requires(CAN_MANAGE_TEAMS)
                        .then(Commands.argument("teamId", StringArgument.word())
                                .suggests(SUGGEST_TEAMS)
                                .then(Commands.argument("color", StringArgument.word())
                                        .suggests(SUGGEST_COLORS)
                                        .executes(CampaignCommands::setTeamColor))))
                .then(Commands.literal("banner").requires(CAN_MANAGE_TEAMS)
                        .then(Commands.argument("teamId", StringArgument.word())
                                .suggests(SUGGEST_TEAMS)
                                .executes(CampaignCommands::setTeamBanner)));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> buildPoiBranch() {
        return Commands.literal("poi")
                .then(Commands.literal("list").requires(CAN_LIST_POIS)
                        .executes(CampaignCommands::listPois))
                .then(Commands.literal("add").requires(CAN_MANAGE_POIS)
                        .then(Commands.argument("poiId", StringArgument.word())
                                .then(Commands.argument("name", StringArgument.string())
                                        .executes(ctx -> addPoi(ctx, -1))
                                        .then(Commands.argument("radius", IntegerArgument.integer(4, 256))
                                                .executes(ctx -> addPoi(ctx, IntegerArgument.getInteger(ctx, "radius")))))))
                .then(Commands.literal("remove").requires(CAN_MANAGE_POIS)
                        .then(Commands.argument("poiId", StringArgument.word())
                                .suggests(SUGGEST_POIS)
                                .executes(CampaignCommands::removePoi)))
                .then(Commands.literal("setowner").requires(CAN_MANAGE_POIS)
                        .then(Commands.argument("poiId", StringArgument.word())
                                .suggests(SUGGEST_POIS)
                                .then(Commands.argument("owner", StringArgument.word())
                                        .suggests(SUGGEST_TEAMS_OR_NEUTRAL)
                                        .executes(CampaignCommands::setPoiOwner))))
                .then(Commands.literal("supply")
                        .then(Commands.literal("info").requires(CAN_SUPPLY_INFO)
                                .then(Commands.argument("poiId", StringArgument.word())
                                        .suggests(SUGGEST_POIS)
                                        .executes(CampaignCommands::supplyInfo)))
                        .then(Commands.literal("add").requires(CAN_SUPPLY_MANAGE)
                                .then(Commands.argument("poiId", StringArgument.word())
                                        .suggests(SUGGEST_POIS)
                                        .executes(ctx -> addSupplyChest(ctx, null))
                                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                                .executes(ctx -> addSupplyChest(ctx, BlockPosArgument.getLoadedBlockPos(ctx, "pos"))))))
                        .then(Commands.literal("remove").requires(CAN_SUPPLY_MANAGE)
                                .then(Commands.argument("poiId", StringArgument.word())
                                        .suggests(SUGGEST_POIS)
                                        .executes(ctx -> removeSupplyChest(ctx, null))
                                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                                .executes(ctx -> removeSupplyChest(ctx, BlockPosArgument.getLoadedBlockPos(ctx, "pos"))))))
                        .then(Commands.literal("sync").requires(CAN_SUPPLY_MANAGE)
                                .then(Commands.argument("poiId", StringArgument.word())
                                        .suggests(SUGGEST_POIS)
                                        .executes(CampaignCommands::syncSupply))));
    }

    // --- Campaign lifecycle commands ---

    private static int listCampaigns(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CampaignManager manager = requireManager();
        if (manager.campaigns().isEmpty()) {
            ctx.getSource().sendSuccess(() -> Component.literal("등록된 캠페인이 없습니다.").withStyle(ChatFormatting.GRAY), false);
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal("=== 캠페인 목록 ===").withStyle(ChatFormatting.GOLD), false);
        for (Campaign c : manager.campaigns()) {
            ctx.getSource().sendSuccess(() -> Component.literal(String.format(
                    "- %s [%s] 상태: %s | 진영 %d | 거점 %d",
                    c.id(), c.mode().id(), c.state().id(), c.teams().size(), c.pois().size()
            )).withStyle(ChatFormatting.WHITE), false);
        }
        return manager.campaigns().size();
    }

    private static int createCampaign(CommandContext<CommandSourceStack> ctx, String modeStr) throws CommandSyntaxException {
        CampaignManager manager = requireManager();
        String id = StringArgument.getString(ctx, "id").toLowerCase(Locale.ROOT);
        if (RESERVED_IDS.contains(id)) {
            throw error("예약된 이름은 캠페인 ID로 사용할 수 없습니다: " + id);
        }
        GameMode mode = GameMode.fromId(modeStr)
                .orElseThrow(() -> error("지원하지 않는 게임 모드입니다: " + modeStr));
        try {
            Campaign created = manager.createCampaign(id, mode);
            saveSilently(manager);
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "캠페인 '" + created.id() + "' (" + mode.id() + ")를 생성했습니다."
            ).withStyle(ChatFormatting.GREEN), true);
            return 1;
        } catch (IllegalArgumentException e) {
            throw error(e.getMessage());
        }
    }

    private static int startCampaign(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CampaignManager manager = requireManager();
        Campaign campaign = requireCampaign(manager, StringArgument.getString(ctx, "id"));
        if (!campaign.start(Instant.now().getEpochSecond())) {
            throw error("캠페인 '" + campaign.id() + "'는 이미 진행 중입니다.");
        }
        saveSilently(manager);
        ctx.getSource().sendSuccess(() -> Component.literal(
                "캠페인 '" + campaign.id() + "'를 시작했습니다."
        ).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int pauseCampaign(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CampaignManager manager = requireManager();
        Campaign campaign = requireCampaign(manager, StringArgument.getString(ctx, "id"));
        if (!campaign.pause(Instant.now().getEpochSecond())) {
            throw error("진행 중인 캠페인만 일시 정지할 수 있습니다.");
        }
        saveSilently(manager);
        ctx.getSource().sendSuccess(() -> Component.literal(
                "캠페인 '" + campaign.id() + "'를 일시 정지했습니다."
        ).withStyle(ChatFormatting.YELLOW), true);
        return 1;
    }

    private static int stopCampaign(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CampaignManager manager = requireManager();
        Campaign campaign = requireCampaign(manager, StringArgument.getString(ctx, "id"));
        if (!campaign.stop()) {
            throw error("캠페인 '" + campaign.id() + "'는 이미 대기(idle) 상태입니다.");
        }
        saveSilently(manager);
        ctx.getSource().sendSuccess(() -> Component.literal(
                "캠페인 '" + campaign.id() + "'를 종료(대기 상태)했습니다."
        ).withStyle(ChatFormatting.YELLOW), true);
        return 1;
    }

    private static int deleteCampaign(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CampaignManager manager = requireManager();
        String id = StringArgument.getString(ctx, "id");
        try {
            if (!manager.deleteCampaign(id)) {
                throw error("존재하지 않는 캠페인입니다: " + id);
            }
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "캠페인 '" + id + "'를 삭제했습니다."
            ).withStyle(ChatFormatting.RED), true);
            return 1;
        } catch (IOException e) {
            throw error("캠페인 파일 삭제 중 오류가 발생했습니다: " + e.getMessage());
        }
    }

    // --- Team commands ---

    private static int listTeams(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        Campaign campaign = requireCampaign(requireManager(), StringArgument.getString(ctx, "id"));
        if (campaign.teams().isEmpty()) {
            ctx.getSource().sendSuccess(() -> Component.literal("등록된 진영이 없습니다.").withStyle(ChatFormatting.GRAY), false);
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal("=== [" + campaign.id() + "] 진영 목록 ===").withStyle(ChatFormatting.GOLD), false);
        for (Team team : campaign.teams().values()) {
            int pois = campaign.countPoIsOwnedBy(team.id());
            ctx.getSource().sendSuccess(() -> Component.literal(String.format(
                    "- %s (%s) 색상: %s | 인원: %d | 보유 거점: %d",
                    team.id(), team.displayName(), team.color().id(), team.members().size(), pois
            )).withStyle(style -> style.withColor(team.color().rgb())), false);
        }
        return campaign.teams().size();
    }

    private static int createTeam(CommandContext<CommandSourceStack> ctx, String displayName) throws CommandSyntaxException {
        CampaignManager manager = requireManager();
        Campaign campaign = requireCampaign(manager, StringArgument.getString(ctx, "id"));
        String teamId = StringArgument.getString(ctx, "teamId").toLowerCase(Locale.ROOT);
        String colorStr = StringArgument.getString(ctx, "color");
        TeamColor color = TeamColor.fromId(colorStr)
                .orElseThrow(() -> error("알 수 없는 색상입니다: " + colorStr));
        try {
            Team team = campaign.createTeam(teamId, displayName, color);
            saveSilently(manager);
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "진영 '" + team.displayName() + "' (" + team.id() + ", " + color.id() + ")을 생성했습니다."
            ).withStyle(style -> style.withColor(color.rgb())), true);
            return 1;
        } catch (IllegalArgumentException e) {
            throw error(e.getMessage());
        }
    }

    private static int removeTeam(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CampaignManager manager = requireManager();
        Campaign campaign = requireCampaign(manager, StringArgument.getString(ctx, "id"));
        String teamId = StringArgument.getString(ctx, "teamId");
        if (!campaign.removeTeam(teamId)) {
            throw error("존재하지 않는 진영입니다: " + teamId);
        }
        saveSilently(manager);
        ctx.getSource().sendSuccess(() -> Component.literal(
                "진영 '" + teamId + "'를 삭제하고 보유 거점을 중립화했습니다."
        ).withStyle(ChatFormatting.YELLOW), true);
        return 1;
    }

    private static int joinTeam(CommandContext<CommandSourceStack> ctx, ServerPlayer player) throws CommandSyntaxException {
        CampaignManager manager = requireManager();
        Campaign campaign = requireCampaign(manager, StringArgument.getString(ctx, "id"));
        String teamId = StringArgument.getString(ctx, "teamId");
        try {
            campaign.joinTeam(teamId, player.getUUID());
            saveSilently(manager);
            Team team = campaign.getTeam(teamId).orElseThrow();
            ctx.getSource().sendSuccess(() -> Component.literal(
                    player.getScoreboardName() + " 님이 진영 '" + team.displayName() + "'에 합류했습니다."
            ).withStyle(style -> style.withColor(team.color().rgb())), true);
            return 1;
        } catch (IllegalArgumentException e) {
            throw error(e.getMessage());
        }
    }

    private static int leaveTeam(CommandContext<CommandSourceStack> ctx, ServerPlayer player) throws CommandSyntaxException {
        CampaignManager manager = requireManager();
        Campaign campaign = requireCampaign(manager, StringArgument.getString(ctx, "id"));
        if (!campaign.leaveTeam(player.getUUID())) {
            throw error(player.getScoreboardName() + " 님은 소속된 진영이 없습니다.");
        }
        saveSilently(manager);
        ctx.getSource().sendSuccess(() -> Component.literal(
                player.getScoreboardName() + " 님이 진영에서 탈퇴했습니다."
        ).withStyle(ChatFormatting.YELLOW), true);
        return 1;
    }

    private static int setTeamColor(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CampaignManager manager = requireManager();
        Campaign campaign = requireCampaign(manager, StringArgument.getString(ctx, "id"));
        String teamId = StringArgument.getString(ctx, "teamId");
        String colorStr = StringArgument.getString(ctx, "color");
        TeamColor color = TeamColor.fromId(colorStr)
                .orElseThrow(() -> error("알 수 없는 색상입니다: " + colorStr));
        try {
            campaign.setTeamColor(teamId, color);
            saveSilently(manager);
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "진영 '" + teamId + "' 색상을 " + color.id() + "로 변경했습니다."
            ).withStyle(style -> style.withColor(color.rgb())), true);
            return 1;
        } catch (IllegalArgumentException e) {
            throw error(e.getMessage());
        }
    }

    private static int setTeamBanner(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CampaignManager manager = requireManager();
        Campaign campaign = requireCampaign(manager, StringArgument.getString(ctx, "id"));
        String teamId = StringArgument.getString(ctx, "teamId");
        ServerPlayer player = ctx.getSource().getPlayerOrException();

        ItemStack held = player.getMainHandItem();
        BannerHelper.BannerData bannerData = BannerHelper.extractFromStack(held)
                .orElseThrow(() -> error("주 손에 바닐라 현수막(Banner)을 들고 명령어를 실행해 주세요."));

        try {
            campaign.setTeamBanner(teamId, bannerData.baseColor(), bannerData.patterns());
            saveSilently(manager);
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "진영 '" + teamId + "' 현수막을 등록했습니다 (바탕: " + bannerData.baseColor().id()
                            + ", 문양 " + bannerData.patterns().size() + "개)."
            ).withStyle(ChatFormatting.GREEN), true);
            return 1;
        } catch (IllegalArgumentException e) {
            throw error(e.getMessage());
        }
    }

    // --- PoI & supply commands ---

    private static int listPois(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        Campaign campaign = requireCampaign(requireManager(), StringArgument.getString(ctx, "id"));
        if (campaign.pois().isEmpty()) {
            ctx.getSource().sendSuccess(() -> Component.literal("등록된 거점이 없습니다.").withStyle(ChatFormatting.GRAY), false);
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal("=== [" + campaign.id() + "] 거점 목록 ===").withStyle(ChatFormatting.GOLD), false);
        for (PoI poi : campaign.pois().values()) {
            BlockCoord c = poi.center();
            ConquestPoint cp = poi.conquestPoint().orElse(null);
            if (cp != null) {
                String owner = cp.ownerTeamId().orElse("중립");
                GarrisonTier tier = SupplyCalculator.determineTier(cp.supplyStock(), campaign.config());
                ctx.getSource().sendSuccess(() -> Component.literal(String.format(
                        "- %s (%s) (%d, %d, %d) r=%d | 소유: %s | %s | 보급고 %d개",
                        poi.id(), poi.name(), c.x(), c.y(), c.z(), poi.radius(), owner, tier.name(), cp.supplyChests().size()
                )).withStyle(ChatFormatting.WHITE), false);
            } else {
                ctx.getSource().sendSuccess(() -> Component.literal(String.format(
                        "- %s (%s) (%d, %d, %d) r=%d | 역할: %d개",
                        poi.id(), poi.name(), c.x(), c.y(), c.z(), poi.radius(), poi.roles().size()
                )).withStyle(ChatFormatting.WHITE), false);
            }
        }
        return campaign.pois().size();
    }

    private static int addPoi(CommandContext<CommandSourceStack> ctx, int radiusArg) throws CommandSyntaxException {
        CampaignManager manager = requireManager();
        Campaign campaign = requireCampaign(manager, StringArgument.getString(ctx, "id"));
        String poiId = StringArgument.getString(ctx, "poiId").toLowerCase(Locale.ROOT);
        String name = StringArgument.getString(ctx, "name");
        int radius = radiusArg > 0 ? radiusArg : campaign.config().defaultPoiRadius();

        ServerLevel level = ctx.getSource().getLevel();
        BlockPos pos = BlockPos.containing(ctx.getSource().getPosition());
        BlockCoord center = new BlockCoord(level.dimension().identifier().toString(), pos.getX(), pos.getY(), pos.getZ());

        try {
            PoI poi = campaign.addPoI(poiId, name, center, radius);
            saveSilently(manager);
            ctx.getSource().sendSuccess(() -> Component.literal(String.format(
                    "거점 '%s' (%s)을 (%d, %d, %d, 반경 %d)에 추가했습니다.",
                    poi.name(), poi.id(), pos.getX(), pos.getY(), pos.getZ(), radius
            )).withStyle(ChatFormatting.GREEN), true);
            return 1;
        } catch (IllegalArgumentException e) {
            throw error(e.getMessage());
        }
    }

    private static int removePoi(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CampaignManager manager = requireManager();
        Campaign campaign = requireCampaign(manager, StringArgument.getString(ctx, "id"));
        String poiId = StringArgument.getString(ctx, "poiId");
        if (!campaign.removePoI(poiId)) {
            throw error("존재하지 않는 거점입니다: " + poiId);
        }
        saveSilently(manager);
        ctx.getSource().sendSuccess(() -> Component.literal(
                "거점 '" + poiId + "'를 삭제했습니다."
        ).withStyle(ChatFormatting.YELLOW), true);
        return 1;
    }

    private static int setPoiOwner(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CampaignManager manager = requireManager();
        Campaign campaign = requireCampaign(manager, StringArgument.getString(ctx, "id"));
        String poiId = StringArgument.getString(ctx, "poiId");
        String ownerArg = StringArgument.getString(ctx, "owner");
        String ownerTeamId = ownerArg.equalsIgnoreCase("neutral") ? null : ownerArg;

        try {
            campaign.setPoIOwner(poiId, ownerTeamId);
            saveSilently(manager);
            String label = ownerTeamId == null ? "중립" : ownerTeamId;
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "거점 '" + poiId + "'의 소유권을 '" + label + "'으로 변경했습니다."
            ).withStyle(ChatFormatting.GREEN), true);
            return 1;
        } catch (IllegalArgumentException e) {
            throw error(e.getMessage());
        }
    }

    private static int addSupplyChest(CommandContext<CommandSourceStack> ctx, BlockPos explicitPos) throws CommandSyntaxException {
        CampaignManager manager = requireManager();
        Campaign campaign = requireCampaign(manager, StringArgument.getString(ctx, "id"));
        String poiId = StringArgument.getString(ctx, "poiId");
        return executeAddSupplyChest(ctx.getSource(), manager, campaign, poiId, explicitPos);
    }

    static int executeAddSupplyChest(
            CommandSourceStack source,
            CampaignManager manager,
            Campaign campaign,
            String poiId,
            BlockPos explicitPos
    ) throws CommandSyntaxException {
        PoI poi = campaign.getPoI(poiId).orElseThrow(() -> error("존재하지 않는 거점입니다: " + poiId));
        if (!CampaignPermissions.canManagePoiSupply(source, campaign, poi)) {
            throw error("본인 진영이 소유한 거점의 보급고만 지정할 수 있습니다.");
        }
        SupplyChestService supplyService = requireSupplyService();

        ServerLevel level = source.getLevel();
        BlockPos pos = explicitPos != null ? explicitPos : resolveTargetedBlockPos(source);
        if (!supplyService.isValidSupplyContainer(level, pos)) {
            String blockName = level.getBlockState(pos).getBlock().getName().getString();
            throw error("해당 좌표(" + pos.toShortString() + ", " + blockName + ")에 유효한 바닐라 컨테이너(상자/통)가 없습니다.");
        }

        BlockCoord coord = new BlockCoord(level.dimension().identifier().toString(), pos.getX(), pos.getY(), pos.getZ());
        try {
            if (!campaign.addSupplyChest(poiId, coord)) {
                throw error("이미 연결된 보급고입니다: " + pos.toShortString());
            }
            saveSilently(manager);
            source.sendSuccess(() -> Component.literal(
                    "거점 '" + poiId + "'에 보급고(" + pos.toShortString() + ")를 연결했습니다."
            ).withStyle(ChatFormatting.GREEN), true);
            return 1;
        } catch (IllegalArgumentException e) {
            throw error(e.getMessage());
        }
    }

    private static int removeSupplyChest(CommandContext<CommandSourceStack> ctx, BlockPos explicitPos) throws CommandSyntaxException {
        CampaignManager manager = requireManager();
        Campaign campaign = requireCampaign(manager, StringArgument.getString(ctx, "id"));
        String poiId = StringArgument.getString(ctx, "poiId");
        return executeRemoveSupplyChest(ctx.getSource(), manager, campaign, poiId, explicitPos);
    }

    static int executeRemoveSupplyChest(
            CommandSourceStack source,
            CampaignManager manager,
            Campaign campaign,
            String poiId,
            BlockPos explicitPos
    ) throws CommandSyntaxException {
        PoI poi = campaign.getPoI(poiId).orElseThrow(() -> error("존재하지 않는 거점입니다: " + poiId));
        if (!CampaignPermissions.canManagePoiSupply(source, campaign, poi)) {
            throw error("본인 진영이 소유한 거점의 보급고만 해제할 수 있습니다.");
        }

        ServerLevel level = source.getLevel();
        BlockPos pos = explicitPos != null ? explicitPos : resolveTargetedBlockPos(source);
        BlockCoord coord = new BlockCoord(level.dimension().identifier().toString(), pos.getX(), pos.getY(), pos.getZ());

        try {
            if (!campaign.removeSupplyChest(poiId, coord)) {
                throw error("연결되지 않은 보급고 좌표입니다: " + pos.toShortString());
            }
            saveSilently(manager);
            source.sendSuccess(() -> Component.literal(
                    "거점 '" + poiId + "'에서 보급고(" + pos.toShortString() + ") 연결을 해제했습니다."
            ).withStyle(ChatFormatting.YELLOW), true);
            return 1;
        } catch (IllegalArgumentException e) {
            throw error(e.getMessage());
        }
    }

    private static int syncSupply(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CampaignManager manager = requireManager();
        Campaign campaign = requireCampaign(manager, StringArgument.getString(ctx, "id"));
        String poiId = StringArgument.getString(ctx, "poiId");
        return executeSyncSupply(ctx.getSource(), manager, campaign, poiId);
    }

    static int executeSyncSupply(
            CommandSourceStack source,
            CampaignManager manager,
            Campaign campaign,
            String poiId
    ) throws CommandSyntaxException {
        PoI poi = campaign.getPoI(poiId).orElseThrow(() -> error("존재하지 않는 거점입니다: " + poiId));
        if (!CampaignPermissions.canManagePoiSupply(source, campaign, poi)) {
            throw error("본인 진영이 소유한 거점의 보급고만 동기화할 수 있습니다.");
        }
        ConquestPoint cp = poi.conquestPoint()
                .orElseThrow(() -> error("점령 거점 역할이 없는 PoI입니다: " + poiId));
        SupplyChestService supplyService = requireSupplyService();

        SupplyChestService.AbsorptionResult result = supplyService.absorbFromPoI(source.getServer(), campaign, poi);
        saveSilently(manager);

        GarrisonTier tier = SupplyCalculator.determineTier(cp.supplyStock(), campaign.config());
        source.sendSuccess(() -> Component.literal(String.format(
                "[%s] 보급고 %d개 스캔 완료 | 흡수: 식량 +%.1f, 철 주괴 +%d, 철 블록 +%d | 현재 티어: %s",
                poi.name(), result.chestsScanned(), result.foodAdded(),
                result.ironIngotsAdded(), result.ironBlocksAdded(), tier.name()
        )).withStyle(ChatFormatting.AQUA), true);
        return 1;
    }

    private static int supplyInfo(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        Campaign campaign = requireCampaign(requireManager(), StringArgument.getString(ctx, "id"));
        String poiId = StringArgument.getString(ctx, "poiId");
        return executeSupplyInfo(ctx.getSource(), campaign, poiId);
    }

    static int executeSupplyInfo(CommandSourceStack source, Campaign campaign, String poiId) throws CommandSyntaxException {
        PoI poi = campaign.getPoI(poiId).orElseThrow(() -> error("존재하지 않는 거점입니다: " + poiId));
        ConquestPoint cp = poi.conquestPoint()
                .orElseThrow(() -> error("점령 거점 역할이 없는 PoI입니다: " + poiId));

        SupplyStock stock = cp.supplyStock();
        GarrisonTier tier = SupplyCalculator.determineTier(stock, campaign.config());
        int ownedCount = cp.ownerTeamId().map(campaign::countPoIsOwnedBy).orElse(0);
        double upkeep = SupplyCalculator.calculateFoodUpkeepPerPoi(ownedCount, campaign.config());

        source.sendSuccess(() -> Component.literal(String.format(
                "[%s 보급 현황] 티어: %s | 식량: %.1f (유지비 %.1f/주기) | 철 주괴: %d | 철 블록: %d | 보급고: %d개",
                poi.name(), tier.name(), stock.foodPoints(), upkeep,
                stock.ironIngots(), stock.ironBlocks(), cp.supplyChests().size()
        )).withStyle(ChatFormatting.GOLD), false);
        return 1;
    }

    // --- Helpers ---

    private static BlockPos resolveTargetedBlockPos(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        HitResult hit = player.pick(6.0, 1.0f, false);
        if (hit instanceof BlockHitResult blockHit && hit.getType() == HitResult.Type.BLOCK) {
            return blockHit.getBlockPos();
        }
        throw error("바라보는 블록이 없습니다. 보급고 상자를 가까이서 바라보거나 좌표를 직접 입력해 주세요.");
    }

    private static CampaignManager requireManager() throws CommandSyntaxException {
        return CeriumCampaignsMod.campaignManager()
                .orElseThrow(() -> error("캠페인 매니저가 아직 초기화되지 않았습니다."));
    }

    private static SupplyChestService requireSupplyService() throws CommandSyntaxException {
        return CeriumCampaignsMod.supplyChestService()
                .orElseThrow(() -> error("보급 서비스가 아직 초기화되지 않았습니다."));
    }

    private static Campaign requireCampaign(CampaignManager manager, String id) throws CommandSyntaxException {
        return manager.getCampaign(id)
                .orElseThrow(() -> error("존재하지 않는 캠페인입니다: " + id));
    }

    private static void saveSilently(CampaignManager manager) {
        try {
            manager.saveAllDirty();
        } catch (IOException e) {
            CeriumCampaignsMod.LOGGER.error("Failed to save campaign after command", e);
        }
    }

    private static CommandSyntaxException error(String message) {
        return new SimpleCommandExceptionType(Component.literal(message).withStyle(ChatFormatting.RED)).create();
    }
}
