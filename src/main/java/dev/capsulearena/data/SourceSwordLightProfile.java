package dev.capsulearena.data;

import dev.capsulearena.combat.ArenaCombatSpatialAdapter;

/** Literal current-client CSwordLight setup carried by one 0011.gdt unit row. */
public record SourceSwordLightProfile(
        float widthRaw,
        float interpolationDistanceRaw,
        int centerColorArgb,
        int edgeColorArgb,
        String texturePath,
        float alphaDecayPerRender,
        int blendModeRaw) {

    public static final SourceSwordLightProfile NONE = new SourceSwordLightProfile(
            0.0f, 10.0f, 0, 0, "", 0.0f, 0);

    public SourceSwordLightProfile {
        texturePath = texturePath == null ? "" : texturePath.trim();
        if (!Float.isFinite(widthRaw) || widthRaw < 0.0f || widthRaw > 65535.0f
                || !Float.isFinite(interpolationDistanceRaw)
                || interpolationDistanceRaw <= 0.0f
                || !Float.isFinite(alphaDecayPerRender)
                || alphaDecayPerRender < 0.0f || alphaDecayPerRender > 1.0f
                || blendModeRaw < 0 || blendModeRaw > 7) {
            throw new IllegalArgumentException("invalid source CSwordLight profile");
        }
    }

    public boolean enabled() {
        return widthRaw > 0.0f;
    }

    public float widthBlocks() {
        return widthRaw * ArenaCombatSpatialAdapter.SOURCE_RANGE_RAW_TO_BLOCKS;
    }

    public float interpolationDistanceBlocks() {
        return interpolationDistanceRaw
                * ArenaCombatSpatialAdapter.SOURCE_RANGE_RAW_TO_BLOCKS;
    }
}
