package com.cerium.campaigns.minecraft.gui;

import com.cerium.campaigns.core.CampaignManager;
import com.cerium.campaigns.core.logic.SupplyCalculator;
import com.cerium.campaigns.core.model.BlockCoord;
import com.cerium.campaigns.core.model.Campaign;
import com.cerium.campaigns.core.model.ConquestPoint;
import com.cerium.campaigns.core.model.GarrisonTier;
import com.cerium.campaigns.core.model.PoI;
import com.cerium.campaigns.core.model.SupplyStock;
import com.cerium.campaigns.core.model.Team;
import com.cerium.campaigns.minecraft.BannerHelper;
import com.cerium.campaigns.minecraft.CampaignPermissions;
import com.cerium.campaigns.minecraft.CeriumCampaignsMod;
import com.cerium.campaigns.minecraft.SupplyChestService;
import com.cerium.campaigns.virtual.TeamBlockPalette;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionLevel;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.block.Blocks;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Vanilla-compatible server-side ChestMenu GUI for players (/cpg).
 * Isolated in the gui package so gameplay logic stays completely independent of menu rendering.
 */
public final class CampaignMenuGui {

    private static final int MENU_SIZE = 27;

    private CampaignMenuGui() {
    }

    public static void openMainMenu(ServerPlayer player, CampaignManager manager, Campaign campaign) {
        SimpleContainer container = createBorderedContainer();
        Map<Integer, Runnable> actions = new HashMap<>();

        Optional<Team> playerTeam = campaign.findTeamOfPlayer(player.getUUID());
        Optional<PoI> currentPoi = findPoiAtPlayer(campaign, player);

        // Slot 10: Team menu
        ItemStack teamIcon = playerTeam
                .map(t -> BannerHelper.createBannerStack(t, player.level().registryAccess()))
                .orElseGet(() -> new ItemStack(Items.BANNER.pick(DyeColor.WHITE)));
        setDisplay(teamIcon,
                Component.literal("진영 선택 / 변경").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD),
                List.of(
                        Component.literal("현재 진영: " + playerTeam.map(Team::displayName).orElse("무소속"))
                                .withStyle(ChatFormatting.GRAY),
                        Component.literal("클릭하여 진영 목록 열기").withStyle(ChatFormatting.YELLOW)
                ));
        container.setItem(10, teamIcon);
        actions.put(10, () -> openTeamMenu(player, manager, campaign));

        // Slot 12: PoI overview
        ItemStack poiIcon = new ItemStack(Items.BEACON);
        setDisplay(poiIcon,
                Component.literal("거점 현황 (" + campaign.pois().size() + "개)").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD),
                List.of(
                        Component.literal("진영별 소유 거점 및 보급 상태 확인").withStyle(ChatFormatting.GRAY),
                        Component.literal("클릭하여 거점 목록 열기").withStyle(ChatFormatting.YELLOW)
                ));
        container.setItem(12, poiIcon);
        actions.put(12, () -> openPoiMenu(player, manager, campaign));

        // Slot 14: Current PoI info & supply chest guidance
        if (currentPoi.isPresent()) {
            PoI poi = currentPoi.get();
            ConquestPoint cp = poi.conquestPoint().orElse(null);
            List<Component> lore = new ArrayList<>();
            lore.add(Component.literal("거점: " + poi.name() + " (" + poi.id() + ")").withStyle(ChatFormatting.WHITE));
            if (cp != null) {
                String ownerName = cp.ownerTeamId()
                        .flatMap(campaign::getTeam)
                        .map(Team::displayName)
                        .orElse("중립");
                GarrisonTier tier = SupplyCalculator.determineTier(cp.supplyStock(), campaign.config());
                lore.add(Component.literal("소유: " + ownerName + " | 티어: " + tier.name()).withStyle(ChatFormatting.GRAY));
                lore.add(Component.literal(String.format("식량: %.1f | 철: %d | 철블록: %d",
                        cp.supplyStock().foodPoints(), cp.supplyStock().ironIngots(), cp.supplyStock().ironBlocks()))
                        .withStyle(ChatFormatting.AQUA));
                lore.add(Component.literal("연결된 보급고: " + cp.supplyChests().size() + "개").withStyle(ChatFormatting.GRAY));
            }
            lore.add(Component.literal("상자를 보고 /cpg supply add 로 보급고 연결").withStyle(ChatFormatting.YELLOW));

            ItemStack chestIcon = new ItemStack(Items.CHEST);
            setDisplay(chestIcon,
                    Component.literal("현재 거점 정보").withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD),
                    lore);
            container.setItem(14, chestIcon);
        } else {
            ItemStack compassIcon = new ItemStack(Items.COMPASS);
            setDisplay(compassIcon,
                    Component.literal("현재 거점 없음").withStyle(ChatFormatting.GRAY),
                    List.of(Component.literal("거점 반경 안에 들어가면 보급·관리가 활성화됩니다.").withStyle(ChatFormatting.DARK_GRAY)));
            container.setItem(14, compassIcon);
        }

        // Slot 16: Sync supplies for current PoI
        if (currentPoi.isPresent()
                && currentPoi.get().conquestPoint().isPresent()
                && CampaignPermissions.canManagePoiSupply(player.createCommandSourceStack(), campaign, currentPoi.get())) {
            PoI poi = currentPoi.get();
            ItemStack hopperIcon = new ItemStack(Items.HOPPER);
            setDisplay(hopperIcon,
                    Component.literal("보급 즉시 동기화").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD),
                    List.of(
                            Component.literal("대상 거점: " + poi.name()).withStyle(ChatFormatting.GRAY),
                            Component.literal("클릭 시 연결된 보급고 상자의 식량·철을 즉시 흡수").withStyle(ChatFormatting.YELLOW)
                    ));
            container.setItem(16, hopperIcon);
            actions.put(16, () -> {
                CeriumCampaignsMod.supplyChestService().ifPresent(service -> {
                    SupplyChestService.AbsorptionResult res = service.absorbFromPoI(player.level().getServer(), campaign, poi);
                    saveSilently(manager);
                    ConquestPoint cp = poi.conquestPoint().orElseThrow();
                    GarrisonTier tier = SupplyCalculator.determineTier(cp.supplyStock(), campaign.config());
                    player.sendSystemMessage(Component.literal(String.format(
                            "[%s] 보급고 %d개 스캔 | 식량 +%.1f, 철 +%d, 철블록 +%d | 현재 티어: %s",
                            poi.name(), res.chestsScanned(), res.foodAdded(),
                            res.ironIngotsAdded(), res.ironBlocksAdded(), tier.name()
                    )).withStyle(ChatFormatting.AQUA));
                });
                openMainMenu(player, manager, campaign);
            });
        } else {
            ItemStack lockedHopper = new ItemStack(Items.BARRIER);
            setDisplay(lockedHopper,
                    Component.literal("보급 동기화 불가").withStyle(ChatFormatting.RED),
                    List.of(Component.literal("소유한 거점 반경 안에서만 사용할 수 있습니다.").withStyle(ChatFormatting.GRAY)));
            container.setItem(16, lockedHopper);
        }

        // Slot 22: Campaign status / switch
        List<Campaign> allCampaigns = new ArrayList<>(manager.campaigns());
        List<Component> campaignLore = new ArrayList<>();
        campaignLore.add(Component.literal("모드: " + campaign.mode().id() + " | 상태: " + campaign.state().id())
                .withStyle(ChatFormatting.GRAY));
        if (allCampaigns.size() > 1) {
            campaignLore.add(Component.literal("클릭하여 다음 캠페인으로 전환 (" + allCampaigns.size() + "개)")
                    .withStyle(ChatFormatting.YELLOW));
        }
        ItemStack mapIcon = new ItemStack(Items.BOOK);
        setDisplay(mapIcon,
                Component.literal("캠페인: " + campaign.id()).withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD),
                campaignLore);
        container.setItem(22, mapIcon);
        if (allCampaigns.size() > 1) {
            actions.put(22, () -> {
                int idx = allCampaigns.indexOf(campaign);
                Campaign next = allCampaigns.get((idx + 1) % allCampaigns.size());
                openMainMenu(player, manager, next);
            });
        }

        openMenu(player, Component.literal("캠페인 메뉴 [" + campaign.id() + "]"), container, actions);
    }

    public static void openTeamMenu(ServerPlayer player, CampaignManager manager, Campaign campaign) {
        SimpleContainer container = new SimpleContainer(MENU_SIZE);
        Map<Integer, Runnable> actions = new HashMap<>();

        Optional<Team> currentTeam = campaign.findTeamOfPlayer(player.getUUID());
        int slot = 0;
        for (Team team : campaign.teams().values()) {
            if (slot >= 24) {
                break;
            }
            boolean isMember = currentTeam.map(t -> t.id().equals(team.id())).orElse(false);
            ItemStack banner = BannerHelper.createBannerStack(team, player.level().registryAccess());
            List<Component> lore = List.of(
                    Component.literal("인원: " + team.members().size() + "명 | 보유 거점: " + campaign.countPoIsOwnedBy(team.id()) + "개")
                            .withStyle(ChatFormatting.GRAY),
                    isMember
                            ? Component.literal("현재 소속된 진영입니다").withStyle(ChatFormatting.GREEN)
                            : Component.literal("클릭하여 이 진영에 합류").withStyle(ChatFormatting.YELLOW)
            );
            setDisplay(banner,
                    Component.literal(team.displayName() + (isMember ? " ✔" : ""))
                            .withStyle(style -> style.withColor(team.color().rgb()).withBold(true)),
                    lore);
            container.setItem(slot, banner);
            if (!isMember) {
                actions.put(slot, () -> {
                    if (!CampaignPermissions.has(player.createCommandSourceStack(), CampaignPermissions.TEAM_JOIN, PermissionLevel.ALL)) {
                        player.sendSystemMessage(Component.literal("진영 가입 권한이 없습니다.").withStyle(ChatFormatting.RED));
                        return;
                    }
                    campaign.joinTeam(team.id(), player.getUUID());
                    saveSilently(manager);
                    player.sendSystemMessage(Component.literal("진영 '" + team.displayName() + "'에 합류했습니다.")
                            .withStyle(style -> style.withColor(team.color().rgb())));
                    openTeamMenu(player, manager, campaign);
                });
            }
            slot++;
        }

        // Slot 25: Leave team
        ItemStack leaveIcon = new ItemStack(Items.BARRIER);
        setDisplay(leaveIcon,
                Component.literal("진영 탈퇴").withStyle(ChatFormatting.RED, ChatFormatting.BOLD),
                List.of(Component.literal("클릭하여 현재 진영에서 탈퇴").withStyle(ChatFormatting.GRAY)));
        container.setItem(25, leaveIcon);
        actions.put(25, () -> {
            if (!CampaignPermissions.has(player.createCommandSourceStack(), CampaignPermissions.TEAM_LEAVE, PermissionLevel.ALL)) {
                player.sendSystemMessage(Component.literal("진영 탈퇴 권한이 없습니다.").withStyle(ChatFormatting.RED));
                return;
            }
            if (campaign.leaveTeam(player.getUUID())) {
                saveSilently(manager);
                player.sendSystemMessage(Component.literal("진영에서 탈퇴했습니다.").withStyle(ChatFormatting.YELLOW));
            } else {
                player.sendSystemMessage(Component.literal("소속된 진영이 없습니다.").withStyle(ChatFormatting.GRAY));
            }
            openTeamMenu(player, manager, campaign);
        });

        // Slot 26: Back
        addBackButton(container, actions, () -> openMainMenu(player, manager, campaign));

        openMenu(player, Component.literal("진영 선택 [" + campaign.id() + "]"), container, actions);
    }

    public static void openPoiMenu(ServerPlayer player, CampaignManager manager, Campaign campaign) {
        SimpleContainer container = new SimpleContainer(MENU_SIZE);
        Map<Integer, Runnable> actions = new HashMap<>();
        long nowEpoch = Instant.now().getEpochSecond();

        int slot = 0;
        for (PoI poi : campaign.pois().values()) {
            if (slot >= 26) {
                break;
            }
            ConquestPoint cp = poi.conquestPoint().orElse(null);
            Team owner = cp != null ? cp.ownerTeamId().flatMap(campaign::getTeam).orElse(null) : null;
            Item iconItem = owner != null
                    ? TeamBlockPalette.coreConcrete(owner.color()).getBlock().asItem()
                    : Blocks.CONCRETE.pick(DyeColor.WHITE).asItem();

            BlockCoord c = poi.center();
            List<Component> lore = new ArrayList<>();
            lore.add(Component.literal(String.format("좌표: (%d, %d, %d) | 반경 %d", c.x(), c.y(), c.z(), poi.radius()))
                    .withStyle(ChatFormatting.GRAY));
            if (cp != null) {
                SupplyStock s = cp.supplyStock();
                GarrisonTier tier = SupplyCalculator.determineTier(s, campaign.config());
                lore.add(Component.literal("소유: " + (owner != null ? owner.displayName() : "중립") + " | " + tier.name())
                        .withStyle(ChatFormatting.WHITE));
                lore.add(Component.literal(String.format("식량 %.0f | 철 %d | 철블록 %d | 보급고 %d개",
                        s.foodPoints(), s.ironIngots(), s.ironBlocks(), cp.supplyChests().size()))
                        .withStyle(ChatFormatting.AQUA));
                if (cp.isInTruce(nowEpoch)) {
                    long minsLeft = Math.max(1L, (cp.truceUntilEpoch() - nowEpoch) / 60L);
                    lore.add(Component.literal("휴전 중 (" + minsLeft + "분 남음)").withStyle(ChatFormatting.BLUE));
                }
            }

            ItemStack icon = new ItemStack(iconItem);
            int rgb = owner != null ? owner.color().rgb() : 0xFFFFFF;
            setDisplay(icon,
                    Component.literal(poi.name() + " (" + poi.id() + ")")
                            .withStyle(style -> style.withColor(rgb).withBold(true)),
                    lore);
            container.setItem(slot, icon);
            slot++;
        }

        addBackButton(container, actions, () -> openMainMenu(player, manager, campaign));
        openMenu(player, Component.literal("거점 현황 [" + campaign.id() + "]"), container, actions);
    }

    public static Optional<PoI> findPoiAtPlayer(Campaign campaign, ServerPlayer player) {
        String dimId = player.level().dimension().identifier().toString();
        for (PoI poi : campaign.pois().values()) {
            if (poi.isWithinHorizontalRadius(dimId, player.getX(), player.getZ())) {
                return Optional.of(poi);
            }
        }
        return Optional.empty();
    }

    private static SimpleContainer createBorderedContainer() {
        SimpleContainer container = new SimpleContainer(MENU_SIZE);
        ItemStack filler = new ItemStack(Items.STAINED_GLASS_PANE.pick(DyeColor.GRAY));
        filler.set(DataComponents.CUSTOM_NAME, Component.literal(" "));
        for (int i = 0; i < MENU_SIZE; i++) {
            container.setItem(i, filler.copy());
        }
        return container;
    }

    private static void addBackButton(SimpleContainer container, Map<Integer, Runnable> actions, Runnable backAction) {
        ItemStack back = new ItemStack(Items.ARROW);
        setDisplay(back, Component.literal("뒤로가기").withStyle(ChatFormatting.YELLOW), List.of());
        container.setItem(26, back);
        actions.put(26, backAction);
    }

    private static void setDisplay(ItemStack stack, Component name, List<Component> lore) {
        stack.set(DataComponents.CUSTOM_NAME, name.copy().withStyle(style -> style.withItalic(false)));
        if (lore != null && !lore.isEmpty()) {
            List<Component> nonItalic = lore.stream()
                    .map(line -> (Component) line.copy().withStyle(style -> style.withItalic(false)))
                    .toList();
            stack.set(DataComponents.LORE, new ItemLore(nonItalic));
        }
    }

    private static void openMenu(
            ServerPlayer player,
            Component title,
            SimpleContainer container,
            Map<Integer, Runnable> actions
    ) {
        player.openMenu(new SimpleMenuProvider(
                (syncId, inv, p) -> new ReadOnlyChestMenu(syncId, inv, container, slot -> {
                    Runnable action = actions.get(slot);
                    if (action != null) {
                        action.run();
                    }
                }),
                title
        ));
    }

    private static void saveSilently(CampaignManager manager) {
        try {
            manager.saveAllDirty();
        } catch (IOException e) {
            CeriumCampaignsMod.LOGGER.error("Failed to save campaign from GUI", e);
        }
    }
}
