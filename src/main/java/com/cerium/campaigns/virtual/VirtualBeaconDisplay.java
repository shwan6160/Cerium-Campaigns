package com.cerium.campaigns.virtual;

import com.cerium.campaigns.core.model.BlockCoord;
import com.cerium.campaigns.core.model.TeamColor;
import com.mojang.math.Transformation;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityTypes;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Objects;

/**
 * Dual-layer shader-safe virtual beacon beam (opaque concrete core + translucent stained glass shell)
 * paired with a billboarded virtual TextDisplay label.
 */
public final class VirtualBeaconDisplay {

    public static final float CORE_WIDTH = 0.28f;
    public static final float SHELL_WIDTH = 0.56f;
    public static final float BEAM_HEIGHT = 192.0f;
    public static final float BEAM_CULL_WIDTH = 2.0f;
    public static final float BEAM_VIEW_RANGE = 4.0f;
    public static final double BEAM_TRACKING_DISTANCE = 192.0;

    public static final double LABEL_Y_OFFSET = 4.5;
    public static final float LABEL_VIEW_RANGE = 1.5f;
    public static final double LABEL_TRACKING_DISTANCE = 96.0;
    public static final int LABEL_BACKGROUND_ARGB = 0xAA000000;

    private final BlockCoord center;
    private final VirtualEntity<Display.BlockDisplay> coreBeam;
    private final VirtualEntity<Display.BlockDisplay> shellBeam;
    private final VirtualEntity<Display.TextDisplay> label;

    private TeamColor lastBeamColor;
    private boolean hasAppliedColor = false;
    private String lastLabelText;

    private VirtualBeaconDisplay(
            BlockCoord center,
            VirtualEntity<Display.BlockDisplay> coreBeam,
            VirtualEntity<Display.BlockDisplay> shellBeam,
            VirtualEntity<Display.TextDisplay> label
    ) {
        this.center = center;
        this.coreBeam = coreBeam;
        this.shellBeam = shellBeam;
        this.label = label;
    }

    public static VirtualBeaconDisplay create(ServerLevel level, BlockCoord center, VirtualEntityManager manager) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(center, "center");
        Objects.requireNonNull(manager, "manager");

        double cx = center.x() + 0.5;
        double cy = center.y();
        double cz = center.z() + 0.5;

        Display.BlockDisplay coreEntity = createBeamLayer(level, CORE_WIDTH, BEAM_HEIGHT);
        Display.BlockDisplay shellEntity = createBeamLayer(level, SHELL_WIDTH, BEAM_HEIGHT);
        Display.TextDisplay textEntity = createLabelEntity(level);

        VirtualEntity<Display.BlockDisplay> coreVirtual = new VirtualEntity<>(
                coreEntity, level.dimension(), cx, cy, cz, 0.0f, 0.0f, BEAM_TRACKING_DISTANCE
        );
        VirtualEntity<Display.BlockDisplay> shellVirtual = new VirtualEntity<>(
                shellEntity, level.dimension(), cx, cy, cz, 0.0f, 0.0f, BEAM_TRACKING_DISTANCE
        );
        VirtualEntity<Display.TextDisplay> labelVirtual = new VirtualEntity<>(
                textEntity, level.dimension(), cx, cy + LABEL_Y_OFFSET, cz, 0.0f, 0.0f, LABEL_TRACKING_DISTANCE
        );

        manager.register(coreVirtual);
        manager.register(shellVirtual);
        manager.register(labelVirtual);

        return new VirtualBeaconDisplay(center, coreVirtual, shellVirtual, labelVirtual);
    }

    private static Display.BlockDisplay createBeamLayer(ServerLevel level, float width, float height) {
        Display.BlockDisplay display = new Display.BlockDisplay(EntityTypes.BLOCK_DISPLAY, level);
        display.setBlockState(TeamBlockPalette.coreConcrete(null));
        display.setTransformation(new Transformation(
                new Vector3f(-width / 2.0f, 0.0f, -width / 2.0f),
                new Quaternionf(),
                new Vector3f(width, height, width),
                new Quaternionf()
        ));
        display.setBrightnessOverride(Brightness.FULL_BRIGHT);
        display.setWidth(BEAM_CULL_WIDTH);
        display.setHeight(height);
        display.setViewRange(BEAM_VIEW_RANGE);
        display.setShadowRadius(0.0f);
        display.setShadowStrength(0.0f);
        return display;
    }

    private static Display.TextDisplay createLabelEntity(ServerLevel level) {
        Display.TextDisplay display = new Display.TextDisplay(EntityTypes.TEXT_DISPLAY, level);
        display.setBillboardConstraints(Display.BillboardConstraints.CENTER);
        display.setBrightnessOverride(Brightness.FULL_BRIGHT);
        display.setViewRange(LABEL_VIEW_RANGE);
        display.setLineWidth(200);
        display.setBackgroundColor(LABEL_BACKGROUND_ARGB);
        display.setFlags(Display.TextDisplay.FLAG_SHADOW);
        display.setTransformation(new Transformation(
                new Vector3f(0.0f, 0.0f, 0.0f),
                new Quaternionf(),
                new Vector3f(1.25f, 1.25f, 1.25f),
                new Quaternionf()
        ));
        return display;
    }

    public BlockCoord center() {
        return center;
    }

    public void applyState(BeaconVisualState state, boolean blinkPhase) {
        Objects.requireNonNull(state, "state");

        TeamColor effectiveColor = state.effectiveBeamColor(blinkPhase);
        if (!hasAppliedColor || effectiveColor != lastBeamColor) {
            coreBeam.backing().setBlockState(TeamBlockPalette.coreConcrete(effectiveColor));
            shellBeam.backing().setBlockState(TeamBlockPalette.shellStainedGlass(effectiveColor));
            lastBeamColor = effectiveColor;
            hasAppliedColor = true;
        }

        String plainKey = state.formattedPlainLabel();
        if (!plainKey.equals(lastLabelText)) {
            label.backing().setText(buildLabelComponent(state));
            lastLabelText = plainKey;
        }
    }

    private static Component buildLabelComponent(BeaconVisualState state) {
        int titleRgb = state.ownerColor() != null ? state.ownerColor().rgb() : 0xFFFFFF;
        MutableComponent root = Component.literal(state.poiName())
                .withStyle(style -> style.withColor(titleRgb).withBold(true))
                .append(Component.literal("\n"));

        String ownerText = state.ownerDisplayName() != null ? state.ownerDisplayName() : "중립";
        root.append(Component.literal(ownerText).withStyle(ChatFormatting.GRAY));

        if (state.isCapturing()) {
            ChatFormatting statusColor = state.contested() ? ChatFormatting.GOLD : ChatFormatting.RED;
            root.append(Component.literal(" | 점령 " + state.capturePercent() + "%").withStyle(statusColor));
            if (state.contested()) {
                root.append(Component.literal(" [교전중]").withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD));
            }
        } else if (state.inTruce()) {
            root.append(Component.literal(" | 휴전 중").withStyle(ChatFormatting.AQUA));
        } else if (state.lowSupply()) {
            root.append(Component.literal(" | 보급 부족!").withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
        }
        return root;
    }

    public void destroy(VirtualEntityManager manager, MinecraftServer server) {
        manager.unregister(coreBeam.entityId(), server);
        manager.unregister(shellBeam.entityId(), server);
        manager.unregister(label.entityId(), server);
    }
}
