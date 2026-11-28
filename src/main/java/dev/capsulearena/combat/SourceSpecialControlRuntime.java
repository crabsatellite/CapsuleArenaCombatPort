package dev.capsulearena.combat;

/**
 * Literal current-client contract for cinematic special target control.
 *
 * <p>The client supplies a contact list; current BattleServer 0x004C8310 filters
 * it without sorting or recomputing geometry. The client clamps the returned
 * list to twelve entries. CMissile 0x0064F770 supplies the splash sphere from
 * weapon +0x9C, without ordinary radius skill additions for AttackStyle 2.
 * Object message 0x19 changes scene-object +8; it is NOT itself a position
 * lock. State 4 supplies the cinematic victim identity. Its exact original
 * finish-event/packet timing and quadtree traversal order remain open.</p>
 */
public final class SourceSpecialControlRuntime {
    public static final int MAX_TARGETS = 12;
    public static final int SCENE_SELECTOR_MESSAGE_RAW = 0x19;
    public static final int UNIT_HURT_STATE_MESSAGE_RAW = 0x1C;
    public static final int ATTACKER_STATUS_RAW = 3;
    public static final int VICTIM_STATUS_RAW = 4;
    public static final int TERMINAL_VICTIM_STATUS_RAW = 2;

    private SourceSpecialControlRuntime() {}

    public static int clampTargetCount(int sourceCount) {
        return Math.clamp(sourceCount, 0, MAX_TARGETS);
    }

    public static float splashRadiusBlocks(float sourceRadius) {
        if (!Float.isFinite(sourceRadius) || sourceRadius <= 0.0f) return 0.0f;
        return sourceRadius / ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK;
    }

    /** Current server +0x34 HP, +0x09 status, +0x1CE0 protection predicate. */
    public static boolean acceptsStrikeTarget(boolean alive, int sourceStatus, boolean protectedTarget) {
        return alive && sourceStatus == 1 && !protectedTarget;
    }
}
