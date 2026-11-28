package dev.capsulearena.movement;

import org.jetbrains.annotations.Nullable;

/**
 * A unit's environment levels as the original keeps them: water and terrain deltas are events
 * on the running move, dash and motive levels, not a sum recomputed from what is active.
 *
 * <p>Water: inside the same water, only a change between shallow and deep swaps the delta.
 * Entering adds the new state's delta and leaving subtracts the stored state's. A hovering unit
 * on shallow water stands on the surface with state 0 and takes nothing; moving between that
 * and deep water inside the same water is not a change.</p>
 *
 * <p>Terrain: a new terrain cell (not while charging or in Rush) returns the levels to the
 * form's base and adds the cell's ground and space deltas; stopped terrain zeroes move and dash
 * and restarts the stopped-terrain effect at the model's root node, which other cells take off.
 * Every other delta active then (statuses, water, weapon and skill deltas) leaves the levels, yet
 * is still subtracted when it ends, so levels can stay below base until the next cell.</p>
 *
 * <p>A transform re-adds the new form's water delta and, on a single ground bit, its ground
 * delta (a single stop bit zeroes move and dash and restarts the stopped-terrain effect on the
 * new model); the speeds are not recomputed after the ground part. Any other unit change re-adds
 * only the water delta.</p>
 */
public final class SourceEnvironmentState {
    public static final int MOVE = 0, DASH = 1, MOTIVE = 2;
    public enum WaterEvent { NONE, ENTER_SHALLOW, ENTER_DEEP, LEAVE_SHALLOW, LEAVE_DEEP }

    private boolean inWater, surfaceContact;
    private double surfaceY = Double.NaN;
    private int waterState, waterLevel, terrainCell;
    private final int[] terrainCorrection = new int[3];
    private final int[] staleCorrection = new int[3];
    private boolean stalePending;
    private int stopEffect;

    public boolean inWater() { return inWater; }
    /** Shallow or deep as the water block last stored it (0: none, or standing on the surface). */
    public int waterState() { return waterState; }
    /** Whether this update's contact stood a hovering unit on the water surface. */
    public boolean surfaceContact() { return surfaceContact; }
    public int terrainCell() { return terrainCell; }
    /** The water delta the levels currently carry. */
    public int waterLevel() { return waterLevel; }
    /** The surface of the water the unit is in, or last left (NaN before any water). */
    public double surfaceY() { return surfaceY; }
    /** The stopped-terrain effect: bit 0 is set while it is attached, the higher bits count the
     * restarts (each attach restarts it). */
    public int stopEffect() { return stopEffect; }

    /** One update's water block. */
    public WaterEvent updateWater(SourceWaterVolumes.Sample sample, boolean hover,
                                  @Nullable SourceUnitEnvironment.Profile profile) {
        surfaceContact = sample.inside() && hover && sample.depthState() == SourceWaterVolumes.SHALLOW;
        if (sample.inside()) surfaceY = sample.surfaceY();
        int state = !sample.inside() || surfaceContact ? SourceWaterVolumes.NONE : sample.depthState();
        int shallow = profile == null ? 0 : profile.shallowWaterLevelDelta();
        int deep = profile == null ? 0 : profile.deepWaterLevelDelta();
        if (waterState == SourceWaterVolumes.SHALLOW && state == SourceWaterVolumes.DEEP) {
            waterLevel += deep - shallow;
            waterState = state;
        } else if (waterState == SourceWaterVolumes.DEEP && state == SourceWaterVolumes.SHALLOW) {
            waterLevel += shallow - deep;
            waterState = state;
        }
        boolean wasInWater = inWater;
        inWater = sample.inside();
        if (!wasInWater && inWater) {
            waterState = state;
            waterLevel += delta(state, shallow, deep);
            return state == SourceWaterVolumes.SHALLOW ? WaterEvent.ENTER_SHALLOW
                    : state == SourceWaterVolumes.DEEP ? WaterEvent.ENTER_DEEP : WaterEvent.NONE;
        }
        if (wasInWater && !inWater) {
            int left = waterState;
            waterLevel -= delta(left, shallow, deep);
            waterState = SourceWaterVolumes.NONE;
            return left == SourceWaterVolumes.SHALLOW ? WaterEvent.LEAVE_SHALLOW
                    : left == SourceWaterVolumes.DEEP ? WaterEvent.LEAVE_DEEP : WaterEvent.NONE;
        }
        return WaterEvent.NONE;
    }

    /**
     * One update's terrain-cell block. {@code base} is the form's levels and {@code levels} the
     * current levels without this state's deltas (move, dash, motive). Returns whether it ran.
     */
    public boolean updateTerrain(int cell, boolean frozen, @Nullable SourceUnitEnvironment.Profile profile,
                                 SourceUnitEnvironment.Terrain masks, int[] base, int[] levels) {
        if (cell == terrainCell || frozen) return false;
        terrainCell = cell;
        int add = profile == null ? 0 : ((cell & masks.groundMask()) != 0 ? profile.groundLevelDelta() : 0)
                + ((cell & masks.spaceMask()) != 0 ? profile.spaceLevelDelta() : 0);
        int[] target = {base[MOVE] + add, base[DASH] + add, base[MOTIVE] + add};
        if ((cell & masks.stopMask()) != 0) {
            target[MOVE] = target[DASH] = 0;
            restartStopEffect();
        } else stopEffect &= ~1;
        for (int field = 0; field < 3; field++) {
            terrainCorrection[field] = target[field] - (levels[field] + waterLevel);
            staleCorrection[field] = 0;
        }
        stalePending = false;
        return true;
    }

    /**
     * The unit's form or unit changed: {@code levels} are the new form's current levels without
     * this state's deltas. The terrain cell stays.
     */
    public void unitChanged(boolean transform, boolean hover, @Nullable SourceUnitEnvironment.Profile profile,
                            SourceUnitEnvironment.Terrain masks, int[] levels) {
        int shallow = profile == null ? 0 : profile.shallowWaterLevelDelta();
        int deep = profile == null ? 0 : profile.deepWaterLevelDelta();
        waterLevel = hover ? (waterState == SourceWaterVolumes.DEEP ? deep : 0) : delta(waterState, shallow, deep);
        java.util.Arrays.fill(terrainCorrection, 0);
        java.util.Arrays.fill(staleCorrection, 0);
        stalePending = false;
        if (!transform || Integer.bitCount(terrainCell) != 1) return;
        if ((terrainCell & masks.groundMask()) != 0 && profile != null)
            java.util.Arrays.fill(terrainCorrection, profile.groundLevelDelta());
        else if ((terrainCell & masks.stopMask()) != 0) {
            terrainCorrection[MOVE] = -(levels[MOVE] + waterLevel);
            terrainCorrection[DASH] = -(levels[DASH] + waterLevel);
            restartStopEffect();
        } else return;
        System.arraycopy(terrainCorrection, 0, staleCorrection, 0, 3);
        stalePending = true;
    }

    /** The deltas the speeds use now (move, dash, motive). Right after a transform they leave out
     * its terrain part once, since the original recomputes the speeds only at the next event. */
    public int[] speedDeltas() {
        int[] deltas = new int[3];
        for (int field = 0; field < 3; field++)
            deltas[field] = waterLevel + terrainCorrection[field] - (stalePending ? staleCorrection[field] : 0);
        stalePending = false;
        return deltas;
    }

    private void restartStopEffect() {
        stopEffect = ((stopEffect >>> 1) + 1) << 1 | 1;
    }

    private static int delta(int state, int shallow, int deep) {
        return state == SourceWaterVolumes.SHALLOW ? shallow : state == SourceWaterVolumes.DEEP ? deep : 0;
    }
}
