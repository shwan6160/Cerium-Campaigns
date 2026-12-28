package com.cerium.campaigns.virtual;

import com.cerium.campaigns.core.model.TeamColor;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Maps platform-independent TeamColor values to vanilla concrete (opaque core)
 * and stained glass (translucent shell) block states for shader-safe beacon beams.
 */
public final class TeamBlockPalette {

    private TeamBlockPalette() {
    }

    public static DyeColor toDyeColor(TeamColor color) {
        if (color == null) {
            return DyeColor.WHITE;
        }
        return switch (color) {
            case WHITE -> DyeColor.WHITE;
            case ORANGE -> DyeColor.ORANGE;
            case MAGENTA -> DyeColor.MAGENTA;
            case LIGHT_BLUE -> DyeColor.LIGHT_BLUE;
            case YELLOW -> DyeColor.YELLOW;
            case LIME -> DyeColor.LIME;
            case PINK -> DyeColor.PINK;
            case GRAY -> DyeColor.GRAY;
            case LIGHT_GRAY -> DyeColor.LIGHT_GRAY;
            case CYAN -> DyeColor.CYAN;
            case PURPLE -> DyeColor.PURPLE;
            case BLUE -> DyeColor.BLUE;
            case BROWN -> DyeColor.BROWN;
            case GREEN -> DyeColor.GREEN;
            case RED -> DyeColor.RED;
            case BLACK -> DyeColor.BLACK;
        };
    }

    public static TeamColor fromDyeColor(DyeColor dye) {
        if (dye == null) {
            return TeamColor.WHITE;
        }
        return switch (dye) {
            case WHITE -> TeamColor.WHITE;
            case ORANGE -> TeamColor.ORANGE;
            case MAGENTA -> TeamColor.MAGENTA;
            case LIGHT_BLUE -> TeamColor.LIGHT_BLUE;
            case YELLOW -> TeamColor.YELLOW;
            case LIME -> TeamColor.LIME;
            case PINK -> TeamColor.PINK;
            case GRAY -> TeamColor.GRAY;
            case LIGHT_GRAY -> TeamColor.LIGHT_GRAY;
            case CYAN -> TeamColor.CYAN;
            case PURPLE -> TeamColor.PURPLE;
            case BLUE -> TeamColor.BLUE;
            case BROWN -> TeamColor.BROWN;
            case GREEN -> TeamColor.GREEN;
            case RED -> TeamColor.RED;
            case BLACK -> TeamColor.BLACK;
        };
    }

    public static BlockState coreConcrete(TeamColor color) {
        return Blocks.CONCRETE.pick(toDyeColor(color)).defaultBlockState();
    }

    public static BlockState shellStainedGlass(TeamColor color) {
        DyeColor dye = color == null ? DyeColor.LIGHT_GRAY : toDyeColor(color);
        return Blocks.STAINED_GLASS.pick(dye).defaultBlockState();
    }
}
