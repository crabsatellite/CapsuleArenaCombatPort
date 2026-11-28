package dev.capsulearena.movement;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.capsulearena.movement.SourceEnvironmentState.WaterEvent;
import org.junit.jupiter.api.Test;

class SourceEnvironmentStateTest {
    private static final SourceUnitEnvironment.Table TABLE = SourceUnitEnvironmentTest.table();
    /** shallow +5, deep +6, ground 0, space -1 */
    private static final SourceUnitEnvironment.Profile WATER_UNIT = TABLE.profile(100);
    /** shallow -8, deep -3, ground -1, space +3; a hovering form */
    private static final SourceUnitEnvironment.Profile HOVER_UNIT = TABLE.profile(200);
    private static final SourceWaterVolumes.Sample DRY = SourceWaterVolumes.Sample.DRY;
    private static final SourceWaterVolumes.Sample SHALLOW = new SourceWaterVolumes.Sample(true, SourceWaterVolumes.SHALLOW, 3.0);
    private static final SourceWaterVolumes.Sample DEEP = new SourceWaterVolumes.Sample(true, SourceWaterVolumes.DEEP, 3.0);
    private static final int[] BASE = {12, 49, 52};

    private static int move(SourceEnvironmentState state) {
        return BASE[0] + state.speedDeltas()[SourceEnvironmentState.MOVE];
    }

    private static boolean terrain(SourceEnvironmentState state, int cell, SourceUnitEnvironment.Profile profile, int[] levels) {
        return state.updateTerrain(cell, false, profile, TABLE.terrain(), BASE, levels);
    }

    @Test
    void enteringLeavingAndSwappingWaterMoveTheLevels() {
        var state = new SourceEnvironmentState();
        assertEquals(WaterEvent.ENTER_SHALLOW, state.updateWater(SHALLOW, false, WATER_UNIT));
        assertEquals(17, move(state));
        assertEquals(WaterEvent.NONE, state.updateWater(DEEP, false, WATER_UNIT));
        assertEquals(18, move(state), "shallow to deep swaps the delta");
        assertEquals(WaterEvent.LEAVE_DEEP, state.updateWater(DRY, false, WATER_UNIT));
        assertEquals(12, move(state));
    }

    @Test
    void aHoveringUnitOnShallowWaterTakesNothingAndKeepsItsStateInsideTheSameWater() {
        var state = new SourceEnvironmentState();
        assertEquals(WaterEvent.NONE, state.updateWater(SHALLOW, true, HOVER_UNIT), "standing on the surface plays nothing");
        assertTrue(state.surfaceContact());
        assertEquals(12, move(state));
        state.updateWater(DEEP, true, HOVER_UNIT);
        assertEquals(12, move(state), "surface to deep inside the same water is not a change");
        assertEquals(WaterEvent.NONE, state.updateWater(DRY, true, HOVER_UNIT));
        var deepFirst = new SourceEnvironmentState();
        assertEquals(WaterEvent.ENTER_DEEP, deepFirst.updateWater(DEEP, true, HOVER_UNIT));
        deepFirst.updateWater(SHALLOW, true, HOVER_UNIT);
        assertEquals(9, move(deepFirst), "deep then over the shallow surface keeps the deep delta");
        assertEquals(WaterEvent.LEAVE_DEEP, deepFirst.updateWater(DRY, true, HOVER_UNIT));
    }

    @Test
    void aTerrainCellChangeInWaterDropsTheWaterDeltaThatLeavingStillSubtracts() {
        // A water unit: on land 12, enters shallow 17, crosses a cell boundary in water 12, leaves 7, next cell 12.
        var state = new SourceEnvironmentState();
        int[] levels = BASE.clone();
        state.updateWater(SHALLOW, false, WATER_UNIT);
        assertEquals(17, move(state));
        assertTrue(terrain(state, 0x1, WATER_UNIT, levels));
        assertEquals(12, move(state));
        state.updateWater(DRY, false, WATER_UNIT);
        assertEquals(7, move(state));
        assertTrue(terrain(state, 0x2, WATER_UNIT, levels));
        assertEquals(12, move(state));
        assertFalse(terrain(state, 0x2, WATER_UNIT, levels), "the same cell does nothing");
    }

    @Test
    void aStatusActiveAtTheResetStillLowersTheLevelsWhenItEnds() {
        var state = new SourceEnvironmentState();
        int[] withStatus = {BASE[0] + 4, BASE[1] + 4, BASE[2] + 4};
        terrain(state, 0x1, WATER_UNIT, withStatus);
        assertEquals(BASE[0], withStatus[0] + state.speedDeltas()[0], "the reset returns to base");
        assertEquals(BASE[0] - 4, BASE[0] + state.speedDeltas()[0], "after the status ends the levels sit below base");
    }

    @Test
    void groundSpaceAndStoppedCellsSetTheirLevels() {
        var state = new SourceEnvironmentState();
        int[] levels = BASE.clone();
        terrain(state, 0x400, HOVER_UNIT, levels);
        assertEquals(15, move(state), "space +3");
        terrain(state, 0x401, HOVER_UNIT, levels);
        assertEquals(14, move(state), "ground -1 and space +3 together");
        terrain(state, 0x800, HOVER_UNIT, levels);
        int[] deltas = state.speedDeltas();
        assertEquals(0, BASE[0] + deltas[0]);
        assertEquals(0, BASE[1] + deltas[1]);
        assertEquals(BASE[2], BASE[2] + deltas[2], "motive is not zeroed");
        assertFalse(state.updateTerrain(0x1, true, HOVER_UNIT, TABLE.terrain(), BASE, levels), "frozen while charging or in Rush");
    }

    @Test
    void aTransformReaddsWaterAndASingleGroundBitButItsSpeedsWaitForTheNextEvent() {
        var state = new SourceEnvironmentState();
        int[] levels = BASE.clone();
        terrain(state, 0x1, HOVER_UNIT, levels);
        state.updateWater(DEEP, false, WATER_UNIT);
        state.unitChanged(true, false, HOVER_UNIT, TABLE.terrain(), levels);
        assertArrayEquals(new int[]{-3, -3, -3}, state.speedDeltas(), "the transform's own recompute has water only");
        assertArrayEquals(new int[]{-4, -4, -4}, state.speedDeltas(), "the next recompute adds its ground delta");
        var multiBit = new SourceEnvironmentState();
        terrain(multiBit, 0x9, HOVER_UNIT, levels);
        multiBit.unitChanged(true, false, HOVER_UNIT, TABLE.terrain(), levels);
        assertArrayEquals(new int[]{0, 0, 0}, multiBit.speedDeltas(), "a multi-bit cell re-adds no ground");
        var space = new SourceEnvironmentState();
        terrain(space, 0x400, HOVER_UNIT, levels);
        space.unitChanged(true, false, HOVER_UNIT, TABLE.terrain(), levels);
        assertArrayEquals(new int[]{0, 0, 0}, space.speedDeltas(), "space is never re-added");
    }

    @Test
    void stoppedTerrainRestartsItsEffectAndOtherCellsTakeItOff() {
        var state = new SourceEnvironmentState();
        int[] levels = BASE.clone();
        assertEquals(0, state.stopEffect());
        terrain(state, 0x800, HOVER_UNIT, levels);
        assertEquals(0b11, state.stopEffect(), "attached, first restart");
        terrain(state, 0x1801, HOVER_UNIT, levels);
        assertEquals(0b101, state.stopEffect(), "another stopped cell restarts it again");
        terrain(state, 0x1, HOVER_UNIT, levels);
        assertEquals(0b100, state.stopEffect(), "a cell without stop bits takes it off");
        state.unitChanged(true, false, HOVER_UNIT, TABLE.terrain(), levels);
        assertEquals(0b100, state.stopEffect(), "a transform elsewhere leaves it off");
        terrain(state, 0x1801, HOVER_UNIT, levels);
        state.unitChanged(true, false, HOVER_UNIT, TABLE.terrain(), levels);
        assertEquals(0b111, state.stopEffect(), "a multi-bit stopped cell does not restart it on a transform");
        terrain(state, 0x1000, HOVER_UNIT, levels);
        state.unitChanged(true, false, HOVER_UNIT, TABLE.terrain(), levels);
        assertEquals(0b1011, state.stopEffect(), "a single stop bit restarts it on the new model");
        state.unitChanged(false, false, HOVER_UNIT, TABLE.terrain(), levels);
        assertEquals(0b1011, state.stopEffect(), "another unit change does not touch it");
    }

    @Test
    void anotherUnitChangeReaddsOnlyTheWaterDelta() {
        var state = new SourceEnvironmentState();
        int[] levels = BASE.clone();
        terrain(state, 0x1, HOVER_UNIT, levels);
        state.updateWater(SHALLOW, false, WATER_UNIT);
        state.unitChanged(false, false, HOVER_UNIT, TABLE.terrain(), levels);
        assertArrayEquals(new int[]{-8, -8, -8}, state.speedDeltas());
        state.unitChanged(false, true, HOVER_UNIT, TABLE.terrain(), levels);
        assertArrayEquals(new int[]{0, 0, 0}, state.speedDeltas(), "a hovering form re-adds only a deep delta");
    }
}
