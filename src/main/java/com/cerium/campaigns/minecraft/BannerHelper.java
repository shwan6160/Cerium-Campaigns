package com.cerium.campaigns.minecraft;

import com.cerium.campaigns.core.model.BannerLayer;
import com.cerium.campaigns.core.model.Team;
import com.cerium.campaigns.core.model.TeamColor;
import com.cerium.campaigns.virtual.TeamBlockPalette;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BannerItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BannerPattern;
import net.minecraft.world.level.block.entity.BannerPatternLayers;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Converts between vanilla Banner ItemStacks (using DataComponents) and pure Team banner data.
 */
public final class BannerHelper {

    public record BannerData(TeamColor baseColor, List<BannerLayer> patterns) {
    }

    private BannerHelper() {
    }

    public static Optional<BannerData> extractFromStack(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof BannerItem bannerItem)) {
            return Optional.empty();
        }
        TeamColor baseColor = TeamBlockPalette.fromDyeColor(bannerItem.getColor());
        List<BannerLayer> layers = new ArrayList<>();
        BannerPatternLayers patternLayers = stack.get(DataComponents.BANNER_PATTERNS);
        if (patternLayers != null) {
            for (BannerPatternLayers.Layer layer : patternLayers.layers()) {
                Optional<ResourceKey<BannerPattern>> keyOpt = layer.pattern().unwrapKey();
                if (keyOpt.isPresent()) {
                    String patternId = keyOpt.get().identifier().toString();
                    TeamColor layerColor = TeamBlockPalette.fromDyeColor(layer.color());
                    layers.add(new BannerLayer(patternId, layerColor));
                }
            }
        }
        return Optional.of(new BannerData(baseColor, List.copyOf(layers)));
    }

    public static ItemStack createBannerStack(Team team, RegistryAccess registryAccess) {
        DyeColor baseDye = TeamBlockPalette.toDyeColor(team.bannerBaseColor());
        ItemStack stack = new ItemStack(Items.BANNER.pick(baseDye));

        if (!team.bannerPatterns().isEmpty() && registryAccess != null) {
            Optional<Registry<BannerPattern>> registryOpt = registryAccess.lookup(Registries.BANNER_PATTERN);
            if (registryOpt.isPresent()) {
                Registry<BannerPattern> registry = registryOpt.get();
                List<BannerPatternLayers.Layer> mcLayers = new ArrayList<>();
                for (BannerLayer layer : team.bannerPatterns()) {
                    Identifier id = Identifier.tryParse(layer.patternId());
                    if (id == null) {
                        continue;
                    }
                    ResourceKey<BannerPattern> key = ResourceKey.create(Registries.BANNER_PATTERN, id);
                    Optional<Holder.Reference<BannerPattern>> holderOpt = registry.get(key);
                    holderOpt.ifPresent(holder -> mcLayers.add(
                            new BannerPatternLayers.Layer(holder, TeamBlockPalette.toDyeColor(layer.color()))
                    ));
                }
                if (!mcLayers.isEmpty()) {
                    stack.set(DataComponents.BANNER_PATTERNS, new BannerPatternLayers(mcLayers));
                }
            }
        }
        return stack;
    }
}
