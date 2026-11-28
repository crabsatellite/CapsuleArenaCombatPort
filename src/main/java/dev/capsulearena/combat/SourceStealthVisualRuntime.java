package dev.capsulearena.combat;

import dev.capsulearena.movement.MovementState;

/**
 * Literal current-client model-opacity consumer for stealth producers.
 *
 * <p>{@code FUN_00C56080} stores the current opacity (unless the supplied
 * start is -1), target opacity, per-source-update delta, and active flag.
 * {@code FUN_00C59700} then advances the opacity and clamps at the target.
 * The movement-state consumers at {@code 0x006D7630}/{@code 0x006D77F0}
 * select the audience-specific targets below.</p>
 */
public final class SourceStealthVisualRuntime {
    public static final float OPAQUE_ALPHA = 1.0f;
    // 6D77D4/6D7927 load E375CC = 0x3E4CCCCD. The old .8 value
    // was copied into both the implementation and its tests, not the image.
    public static final float OWNER_OR_ALLY_STEALTH_ALPHA = 0.2f;
    public static final float FEATURE_35_ENEMY_ALPHA = 0.1f;
    public static final float CUSTOM_FEATURE_18_ENEMY_ALPHA = 0.0f;
    public static final float ITEM_STEALTH_OWNER_OR_ALLY_ALPHA = 0.2f;
    public static final float ITEM_STEALTH_ENEMY_ALPHA = 0.0f;
    public static final float ALPHA_PER_SOURCE_UPDATE = 0.02f;
    public static final float DETECTED_STEALTH_ALPHA = 0.3f;
    public static final int DETECTION_FEATURE = 12;
    public static final int CUSTOM_DETECTION_FEATURE = 26;
    public static final double DETECTION_RANGE_BLOCKS = 800.0 / ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK;
    private static final int DETECTION_INTERVAL = 18;

    private SourceStealthVisualRuntime() {}

    /** 68C9C7..68CA38. 9C8+20 is Move Wait (BE38F0 checks a pending
     * state before the current state). Feature 35 alone does not enter this scan. */
    public static boolean detectionAdmitsTarget(long features, MovementState movement) {
        boolean feature19 = (features & SourceAmmoConsumption.featureBit(19)) != 0;
        boolean feature21 = (features & SourceAmmoConsumption.featureBit(21)) != 0;
        boolean feature35 = (features & SourceAmmoConsumption.featureBit(35)) != 0;
        boolean requiresMovingTarget = feature19 || (feature21 && feature35);
        return (feature19 || feature21) && (!requiresMovingTarget || movement != MovementState.WAIT);
    }

    /** Latest scan of the shared scene counter at 68C8D9. The source counter
     * wraps as a uint16 before the modulo check. */
    public static long lastDetectionUpdate(long sourceUpdate) {
        return sourceUpdate - ((sourceUpdate & 0xffffL) % DETECTION_INTERVAL);
    }

    /** The two init/release source branches have a separate writer. This
     * predicate is NOT "stealth while hurt" or damage-based opacity. Scene
     * admission is supplied by the host; native497E50's full scene mapping is
     * still separate. Raw4 suppresses Hurt, not the Knockdown entry/exit. */
    public static boolean itemReactionAdmitted(SourceStealthRuntime.State stealth,
            Audience audience,boolean ordinarySceneSupported,boolean knockdown,int unitStatusRaw){
        return ordinarySceneSupported&&audience==Audience.ENEMY&&stealth!=null&&stealth.active()
                &&(stealth.producer()==SourceStealthRuntime.Producer.ITEM_FEATURE_19
                    ||stealth.producer()==SourceStealthRuntime.Producer.ITEM_FEATURE_21)
                &&(knockdown||unitStatusRaw!=4);
    }
    public static boolean itemReactionRevealing(SourceReactionTimeline.Stage stage){
        return stage==SourceReactionTimeline.Stage.HURT||stage==SourceReactionTimeline.Stage.FALLING
                ||stage==SourceReactionTimeline.Stage.HELD;
    }

    public static float targetAlpha(
            SourceStealthRuntime.State stealth,
            Audience audience) {
        if (stealth == null || !stealth.active()) return OPAQUE_ALPHA;
        if (stealth.producer()
                == SourceStealthRuntime.Producer.ITEM_FEATURE_37_LEADER_JAMMING) {
            // Packet handlers 0x004C5670/0x004C57D0 toggle the radio/radar
            // interference flag; they do not invoke the model-opacity setter.
            return OPAQUE_ALPHA;
        }
        if (audience == Audience.OWNER_OR_ALLY) {
            if (stealth.producer() == SourceStealthRuntime.Producer.ITEM_FEATURE_19
                    || stealth.producer() == SourceStealthRuntime.Producer.ITEM_FEATURE_21) {
                return ITEM_STEALTH_OWNER_OR_ALLY_ALPHA;
            }
            return OWNER_OR_ALLY_STEALTH_ALPHA;
        }
        return switch (stealth.producer()) {
            case CUSTOM_FEATURE_18, FEATURE_35_AND_CUSTOM_18 ->
                    CUSTOM_FEATURE_18_ENEMY_ALPHA;
            case FEATURE_35_UNIT_SKILL -> FEATURE_35_ENEMY_ALPHA;
            case ITEM_FEATURE_19, ITEM_FEATURE_21 -> ITEM_STEALTH_ENEMY_ALPHA;
            case ITEM_FEATURE_37_LEADER_JAMMING -> OPAQUE_ALPHA;
            case NONE -> OPAQUE_ALPHA;
        };
    }

    /** Advance exactly as many 60 Hz source updates as elapsed. */
    public static float advanceAlpha(
            float currentAlpha,
            float targetAlpha,
            long elapsedSourceUpdates) {
        float current = clampAlpha(currentAlpha);
        float target = clampAlpha(targetAlpha);
        if (elapsedSourceUpdates <= 0L || current == target) return current;
        double distance = ALPHA_PER_SOURCE_UPDATE * (double) elapsedSourceUpdates;
        if (current < target) {
            return clampAlpha((float) Math.min(target, current + distance));
        }
        return clampAlpha((float) Math.max(target, current - distance));
    }

    /** MC age adapter only: never round the integer age into binary32 before
     * adding the fractional render interval. Partial=1 is a valid endpoint.
     * Signed tickCount overflow retains the old zero-index domain; this does
     * not claim a native timer, offscreen scheduling or a new age epoch. */
    public static long sourceUpdateIndex(int minecraftTick, float partialTick) {
        if (!Float.isFinite(partialTick) || partialTick < 0 || partialTick > 1)
            throw new IllegalArgumentException("opacity partial tick must be finite and in [0,1]");
        if (minecraftTick < 0) return 0L;
        int updates = SourceStealthRuntime.SOURCE_UPDATES_PER_MINECRAFT_TICK;
        return (long) minecraftTick * updates
                + (long) Math.floor((double) partialTick * updates);
    }

    private static float clampAlpha(float alpha) {
        if (!Float.isFinite(alpha)) return OPAQUE_ALPHA;
        return Math.clamp(alpha, 0.0f, 1.0f);
    }

    public enum Audience {
        OWNER_OR_ALLY,
        ENEMY
    }
}
