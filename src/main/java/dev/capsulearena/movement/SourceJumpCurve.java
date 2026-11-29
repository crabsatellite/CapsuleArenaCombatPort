package dev.capsulearena.movement;

/**
 * Current-client Space/jump vertical curve from {@code original client 0x006D6490}.
 * Source simulation runs at 60 Hz; Minecraft consumes three source substeps per
 * 20 TPS tick and applies the declared source-world spatial adapter.
 */
public final class SourceJumpCurve {
    public static final int SOURCE_HZ = 60;
    public static final int MINECRAFT_TPS = 20;
    public static final int SOURCE_STEPS_PER_MINECRAFT_TICK = 3;
    public static final float SOURCE_TIME_STEP = 0.05f;
    public static final float SOURCE_TIME_MAX = 4.0f;
    public static final int SOURCE_FRAME_COUNT = 80;
    public static final float SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK =
            ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
    public static final float DEFAULT_DYNAMIC_JUMP_SCALE = 1.0f;
    public static final float SOURCE_DIVE_TERMINAL_STEP = -10.0f;

    private SourceJumpCurve() {}

    public static float sourceVerticalStep(int sourceFrame, boolean flightTerrain,
                                           float dynamicJumpScale) {
        // Beyond the ordinary curve cap the held path is still admitted, but
        // its displacement is zero. Do not treat this zero as key release.
        if (sourceFrame <= 0 || (!flightTerrain && sourceFrame > SOURCE_FRAME_COUNT)) return 0.0f;
        int boundedFrame = Math.min(sourceFrame, SOURCE_FRAME_COUNT);
        float t = Math.min(SOURCE_TIME_MAX, boundedFrame * SOURCE_TIME_STEP);
        float linear = flightTerrain ? 18.0f : 16.0f;
        float step = t * linear + t * t * t - t * 8.0f * t;
        if (flightTerrain) step = Math.max(0.0f, step);
        return step * dynamicJumpScale;
    }

    /** Sum the next three original-client position steps into one MC tick delta. */
    public static double minecraftTickDelta(int completedSourceFrames,
                                            boolean flightTerrain,
                                            float dynamicJumpScale) {
        return minecraftTickDelta(completedSourceFrames, flightTerrain, dynamicJumpScale, SOURCE_STEPS_PER_MINECRAFT_TICK);
    }

    public static double minecraftTickDelta(int completedSourceFrames, boolean flightTerrain,
                                            float dynamicJumpScale, int sourceUpdates) {
        if (sourceUpdates < 0 || sourceUpdates > SOURCE_STEPS_PER_MINECRAFT_TICK)
            throw new IllegalArgumentException("source updates must fit one Minecraft tick");
        double sourceDelta = 0.0;
        for (int substep = 1; substep <= sourceUpdates; substep++) {
            sourceDelta += sourceVerticalStep(
                    completedSourceFrames + substep, flightTerrain, dynamicJumpScale);
        }
        return sourceDelta / SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
    }

    /** Ordinary-terrain released/falling update from original client 0x006D4CC0. */
    public static float sourceReleasedVerticalStep(float previousStep,
                                                   float dynamicGravityScale) {
        return sourceReleasedVerticalStep(previousStep, dynamicGravityScale, 0);
    }

    /** Current terrain branches from original client 0x006D4CC0. */
    public static float sourceReleasedVerticalStep(float previousStep,
                                                   float dynamicGravityScale,
                                                   int terrainFlags) {
        float decrement = SourceTerrainFlags.has(terrainFlags,
                SourceTerrainFlags.FLIGHT) ? dynamicGravityScale * 0.002f
                : SourceTerrainFlags.has(terrainFlags, SourceTerrainFlags.REENTRY)
                ? 0.1f : dynamicGravityScale * 0.2f;
        return previousStep * 0.98f - decrement;
    }

    public static ReleasedTick minecraftReleasedTick(float previousStep,
                                                      float dynamicGravityScale) {
        return minecraftReleasedTick(previousStep, dynamicGravityScale, 0);
    }

    public static ReleasedTick minecraftReleasedTick(float previousStep,
                                                      float dynamicGravityScale,
                                                      int terrainFlags) {
        float step = previousStep;
        double sourceDelta = 0.0;
        for (int substep = 0; substep < SOURCE_STEPS_PER_MINECRAFT_TICK; substep++) {
            step = sourceReleasedVerticalStep(step, dynamicGravityScale, terrainFlags);
            sourceDelta += integratedStep(step, terrainFlags);
        }
        return new ReleasedTick(
                step, sourceDelta / SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK);
    }

    /**
     * The vertical integration 0x6D5240 moves the unit by the speed, scaled on terrain 0x500
     * (low gravity or flight) by Jump +0xC0 (1.0) while rising and +0xC4 (0.2) while falling;
     * the constructor 0x6D4AF0 writes both and nothing else does.
     */
    public static float integratedStep(float step, int terrainFlags) {
        return step * ((terrainFlags & 0x500) != 0 && step < 0 ? .2f : 1);
    }

    public static ReleasedTick minecraftReleasedTick(float previousStep, ReleasedContext context) {
        float step = previousStep;
        double sourceDelta = 0;
        for (int substep = 0; substep < SOURCE_STEPS_PER_MINECRAFT_TICK; substep++) {
            step = sourceReleasedVerticalStep(step, context);
            sourceDelta += integratedStep(waterStep(step, context, true), context.terrainFlags());
        }
        return new ReleasedTick(step, sourceDelta / SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK);
    }

    /** Literal inputs of 6D4CC0; CUnit, MOVE and attack fields are not interchangeable.
     * {@code onCarrier} is being inside water and {@code submerged} the unit's collision sphere
     * lying wholly under its surface. */
    public record ReleasedContext(int unitId, int formIndex, int movementState,
                                  boolean onCarrier, boolean submerged, boolean rushCombo, boolean dampTowardZero,
                                  boolean diveLatched, float gravityScale, float diveScale,
                                  int terrainFlags) {}

    /**
     * Complete 6D4CC0 acceleration branch tree, including transformed/exception
     * forms and Rush's +BC8. Native constants are widened float values in qword
     * storage; round at the actual +AC stores, not at every multiplication.
     */
    public static float sourceReleasedVerticalStep(float previousStep, ReleasedContext c) {
        float step = previousStep * .98f;
        if (c.dampTowardZero() && !(c.rushCombo() && c.diveLatched()))
            return step <= 0 ? Math.min(0, (float) (step + (double) .060000002f))
                    : Math.max(0, (float) (step - (double) .060000002f));
        boolean exception = exceptionalReleasedUnit(c.unitId());
        boolean boost = c.movementState() == 3 || c.movementState() == 4 || c.movementState() == 5;
        boolean flight = (c.terrainFlags() & 0x400) != 0;
        boolean diveTerrain = (c.terrainFlags() & 0x500) != 0;
        boolean reentry = (c.terrainFlags() & 0x1000) != 0;
        if ((c.formIndex() == 0 && !exception) || c.unitId() == 0x563a
                || c.unitId() == 0x3eb8 || c.rushCombo()) {
            if (boost || c.onCarrier() || c.rushCombo()) {
                if (c.diveLatched() && diveTerrain) return Math.max(-10, step - 1);
                if (!c.diveLatched() || c.diveScale() == 1)
                    step = (float) (step - (reentry ? (double) .05f : c.gravityScale() * (double) .1f));
                else step = Math.max(-10, step - c.diveScale());
                if (c.diveLatched() && c.rushCombo())
                    step = Math.max(-10, (float) (step - c.diveScale() * (double) .2f));
                return step;
            }
            if (!c.diveLatched() || (!diveTerrain && c.diveScale() == 1))
                return (float) (step - (flight ? c.gravityScale() * (double) .002f
                        : reentry ? (double) .1f : c.gravityScale() * (double) .2f));
            return Math.max(-10, step - c.diveScale());
        }
        if (c.formIndex() == 1 || exception) {
            if (!boost || c.diveLatched()) {
                if (c.diveLatched()) return Math.max(-10, step - c.diveScale());
                return (float) (step - c.gravityScale() * (double) (flight ? .002f : exception ? .025f : .1f));
            }
        } else if (c.formIndex() == 2 && c.diveLatched()) {
            return Math.max(-10, step - 1);
        }
        return step;
    }

    /** Post-Force goal steering is qualified for the native default gravity branch. */
    public static boolean usesDefaultTransportGravity(int unitId, int formIndex) {
        return formIndex == 0 && !exceptionalReleasedUnit(unitId);
    }

    private static boolean exceptionalReleasedUnit(int unitId) {
        return unitId == 0x4290 || unitId == 0x42b1 || unitId == 0x5658 || unitId == 0x2f08;
    }

    /** 6D5240 STOP integrates the released carrier even while Space is held. */
    public static ReleasedTick minecraftStoppedTick(float previousStep, ReleasedContext context) {
        float step = previousStep;
        double sourceDelta = 0;
        for (int substep = 0; substep < SOURCE_STEPS_PER_MINECRAFT_TICK; substep++) {
            step = sourceReleasedVerticalStep(step, context);
            // Jump constructor 6D4AF0: +C0=1 and +C4=.2, for water and again for 0x500 terrain.
            float moved = waterStep(step, context, false);
            sourceDelta += moved * ((context.terrainFlags() & 0x500) != 0 && step < 0 ? .2f : 1);
        }
        return new ReleasedTick(step, sourceDelta / SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK);
    }

    /**
     * The water part of one update's displacement (0x6D5240 Ground, 0x6D5BB0 air): inside water
     * a rising step moves by +0xC0 (1.0) and a falling one by +0xC4 (0.2) while the unit is wholly
     * under the surface; the air state skips it while diving. The stored speed is unchanged.
     */
    public static float waterStep(float step, ReleasedContext context, boolean airState) {
        if (!context.onCarrier() || (airState && context.diveLatched()) || step >= 0 || !context.submerged()) return step;
        return step * .2f;
    }

    /** Alternate-form action-19 path from original client 0x006D4CC0. */
    public static float sourceDiveVerticalStep(float previousStep,
                                               float dynamicDiveScale) {
        return Math.max(SOURCE_DIVE_TERMINAL_STEP,
                previousStep * 0.98f - dynamicDiveScale);
    }

    /** Consume three exact 60 Hz DiveControl substeps in one Minecraft tick. */
    public static ReleasedTick minecraftDiveTick(float previousStep,
                                                 float dynamicDiveScale) {
        return minecraftDiveTick(previousStep, dynamicDiveScale, 0);
    }

    /** DiveControl substeps integrated with the terrain's falling scale (0x6D5240). */
    public static ReleasedTick minecraftDiveTick(float previousStep,
                                                 float dynamicDiveScale, int terrainFlags) {
        float step = previousStep;
        double sourceDelta = 0.0;
        for (int substep = 0; substep < SOURCE_STEPS_PER_MINECRAFT_TICK; substep++) {
            step = sourceDiveVerticalStep(step, dynamicDiveScale);
            sourceDelta += integratedStep(step, terrainFlags);
        }
        return new ReleasedTick(
                step, sourceDelta / SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK);
    }

    public static double fullGroundJumpHeightBlocks() {
        return fullGroundJumpHeightBlocks(DEFAULT_DYNAMIC_JUMP_SCALE);
    }

    public static double fullGroundJumpHeightBlocks(float dynamicJumpScale) {
        return fullJumpHeightBlocks(false, dynamicJumpScale);
    }

    public static double fullFlightJumpHeightBlocks(float dynamicJumpScale) {
        return fullJumpHeightBlocks(true, dynamicJumpScale);
    }

    /** Finite observation window for held Space; flight stays at its t=4 thrust. */
    public static double heldJumpHeightBlocks(int minecraftTicks,
                                              boolean flightTerrain,
                                              float dynamicJumpScale) {
        int completed = 0;
        double height = 0.0;
        for (int tick = 0; tick < Math.max(0, minecraftTicks); tick++) {
            height += minecraftTickDelta(completed, flightTerrain, dynamicJumpScale);
            completed = Math.min(SOURCE_FRAME_COUNT,
                    completed + SOURCE_STEPS_PER_MINECRAFT_TICK);
        }
        return height;
    }

    private static double fullJumpHeightBlocks(boolean flightTerrain,
                                               float dynamicJumpScale) {
        double sourceHeight = 0.0;
        for (int frame = 1; frame <= SOURCE_FRAME_COUNT; frame++) {
            sourceHeight += sourceVerticalStep(frame, flightTerrain, dynamicJumpScale);
        }
        return sourceHeight / SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
    }

    public record ReleasedTick(float finalSourceStep, double minecraftDelta) {}
}
