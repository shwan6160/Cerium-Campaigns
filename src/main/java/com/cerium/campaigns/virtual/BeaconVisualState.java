package com.cerium.campaigns.virtual;

import com.cerium.campaigns.core.model.TeamColor;

import java.util.Objects;

/**
 * Pure value snapshot describing how a PoI's virtual beacon beam and label should render.
 */
public record BeaconVisualState(
        String poiName,
        String ownerDisplayName,
        TeamColor ownerColor,
        TeamColor attackerColor,
        double captureProgress,
        boolean contested,
        boolean lowSupply,
        boolean inTruce
) {

    public BeaconVisualState {
        Objects.requireNonNull(poiName, "poiName");
        captureProgress = Math.max(0.0, Math.min(1.0, captureProgress));
    }

    public boolean isCapturing() {
        return captureProgress > 0.0 || contested;
    }

    public int capturePercent() {
        return (int) Math.round(captureProgress * 100.0);
    }

    /**
     * Computes the effective beam color for the current blink phase.
     * - During capture/contest: alternates between ownerColor and attackerColor (or yellow/white).
     * - During low supply: alternates between ownerColor and gray.
     */
    public TeamColor effectiveBeamColor(boolean blinkPhase) {
        if (isCapturing() && blinkPhase) {
            TeamColor flash = attackerColor != null ? attackerColor : TeamColor.YELLOW;
            if (flash == ownerColor) {
                return TeamColor.WHITE;
            }
            return flash;
        }
        if (lowSupply && blinkPhase) {
            return ownerColor == TeamColor.GRAY ? TeamColor.LIGHT_GRAY : TeamColor.GRAY;
        }
        return ownerColor;
    }

    public String formattedPlainLabel() {
        StringBuilder sb = new StringBuilder();
        sb.append(poiName).append('\n');
        sb.append(ownerDisplayName != null ? ownerDisplayName : "중립");
        if (isCapturing()) {
            sb.append(" | 점령 ").append(capturePercent()).append('%');
            if (contested) {
                sb.append(" [교전중]");
            }
        } else if (inTruce) {
            sb.append(" | 휴전 중");
        } else if (lowSupply) {
            sb.append(" | 보급 부족!");
        }
        return sb.toString();
    }
}
