package dev.capsulearena.vfx;

import dev.capsulearena.content.SourceEngineResources;
import dev.capsulearena.movement.SourceTerrainFlags;

import java.util.ArrayList;
import java.util.List;

/**
 * Literal auxiliary boost-effect selection from the current client.
 *
 * <p>{@code CUnitMoveFSM::Initialize} ({@code 0x006DD980}) owns four
 * preloaded scene objects.  {@code BoostInit} ({@code 0x006DA9A0}) attaches
 * the environment objects only when {@code CUnit+0xD48 & 0x1800 != 0}; the
 * ordinary forward object has its own strict effect-level {@code > 3}
 * gate. The effects are the engine resource effects {@code boostForward},
 * {@code specialBoostForward}, {@code specialBoostRight} and {@code specialBoostLeft}.  This class preserves those independent gates and the original local
 * transforms instead of turning them into one generic boost particle.</p>
 */
public final class SourceTerrainBoostVfxRuntime {
    /** Existing project-wide source-high adapter until the original option UI is ported. */
    public static final int MINECRAFT_SOURCE_EFFECT_LEVEL = 3;
    public static final int SPECIAL_TERRAIN_MASK =
            SourceTerrainFlags.FALLING_SPACE | SourceTerrainFlags.REENTRY;
    public static final String ROOT_NODE = "NULL";

    public record Profile(String effectPath, String nodeName,
                          float localXRaw, float localYRaw, float localZRaw,
                          float uniformScale) {}

    /** An effect's engine resource role and its literal local transform. */
    public record Placement(String effectRole, float localXRaw, float localYRaw, float localZRaw,
                            float uniformScale) {
        public Profile profile(SourceEngineResources.Table resources) {
            return new Profile(resources.effect(effectRole), ROOT_NODE, localXRaw, localYRaw, localZRaw, uniformScale);
        }
    }

    public static final Placement ORDINARY_FORWARD = new Placement("boostForward", 0.0f, 10.0f, 0.0f, 0.2f);
    public static final Placement SPECIAL_FORWARD = new Placement("specialBoostForward", 0.0f, 10.0f, -20.0f, 0.2f);
    public static final Placement SPECIAL_RIGHT = new Placement("specialBoostRight", -14.0f, 5.0f, 0.0f, 0.2f);
    public static final Placement SPECIAL_LEFT = new Placement("specialBoostLeft", 14.0f, 5.0f, 0.0f, 0.2f);

    private SourceTerrainBoostVfxRuntime() {}

    /**
     * Returns effects in source attach order for one BoostInit entry.
     * Direction uses the source enum: 1 forward, 3 right, 4 left.
     */
    public static List<Profile> select(int terrainFlags, int direction,
                                       int sourceEffectLevel) {
        return select(SourceEngineResources.get(), terrainFlags, direction, sourceEffectLevel);
    }

    public static List<Profile> select(SourceEngineResources.Table resources, int terrainFlags,
                                       int direction, int sourceEffectLevel) {
        List<Profile> profiles = new ArrayList<>(2);
        if ((terrainFlags & SPECIAL_TERRAIN_MASK) != 0) {
            switch (direction) {
                case 1 -> profiles.add(SPECIAL_FORWARD.profile(resources));
                case 3 -> profiles.add(SPECIAL_RIGHT.profile(resources));
                case 4 -> profiles.add(SPECIAL_LEFT.profile(resources));
                default -> { }
            }
        }
        if (direction == 1 && sourceEffectLevel > 3) {
            profiles.add(ORDINARY_FORWARD.profile(resources));
        }
        return List.copyOf(profiles);
    }
}
