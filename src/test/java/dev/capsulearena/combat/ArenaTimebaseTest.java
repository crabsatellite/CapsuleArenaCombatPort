package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ArenaTimebaseTest {
    @Test
    void convertsSource60HzCountersWithoutEarlyRelease() {
        assertEquals(0, ArenaTimebase.sourceTicksToMinecraftTicks(0));
        assertEquals(1, ArenaTimebase.sourceTicksToMinecraftTicks(1));
        assertEquals(2, ArenaTimebase.sourceTicksToMinecraftTicks(5));
        assertEquals(10, ArenaTimebase.sourceTicksToMinecraftTicks(30));
        assertEquals(20, ArenaTimebase.sourceTicksToMinecraftTicks(60));
        assertEquals(69, ArenaTimebase.sourceTicksToMinecraftTicks(205));
        assertEquals(100, ArenaTimebase.sourceTicksToMinecraftTicks(300));
    }

    @Test
    void sourceAnimationEventsNeverRoundThroughMinecraftTicks() {
        int[] frames = {0, 1, 7, 8, 10, 12, 14, 16};
        int[] sourceUpdates = {1, 2, 14, 16, 20, 24, 28, 32};
        for (int index = 0; index < frames.length; index++) {
            assertEquals(sourceUpdates[index],
                    ArenaTimebase.animationEventFrameToSourceUpdates(frames[index], 1.0f));
            assertEquals(ArenaTimebase.animationEventFrameToMinecraftTicks(frames[index], 1.0f),
                    ArenaTimebase.sourceTicksToMinecraftTicks(sourceUpdates[index]));
        }
        assertEquals(16, ArenaTimebase.animationEventFrameToSourceUpdates(10, 1.25f));
        assertEquals(40, ArenaTimebase.animationEventFrameToSourceUpdates(10, .5f));
        assertEquals(14, ArenaTimebase.animationEventFrameToSourceUpdates(10, 1.5f));
        assertEquals(0, ArenaTimebase.animationEventFrameToSourceUpdates(-1, 1.0f));
        assertThrows(IllegalArgumentException.class,
                () -> ArenaTimebase.animationEventFrameToSourceUpdates(1, Float.NaN));
        assertThrows(IllegalArgumentException.class,
                () -> ArenaTimebase.animationEventFrameToSourceUpdates(1, 0.0f));
    }
}
