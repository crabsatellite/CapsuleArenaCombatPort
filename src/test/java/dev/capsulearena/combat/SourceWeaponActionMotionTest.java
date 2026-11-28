package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceWeaponActionMotionTest {
    @Test
    void unit24793EvasionPreservesEverySourceMotionTick() {
        assertEquals(1, SourceWeaponActionMotion.profiles().size());
        var profile = SourceWeaponActionMotion.get(29317);
        assertNotNull(profile);
        assertTrue(profile.runtimeReady());
        assertEquals("atk04_stay01", profile.action());
        assertEquals("7375", profile.animationId());
        assertEquals(21, profile.animationFrameCount());
        assertEquals(1.8f, profile.playbackRate(), 0.000001f);
        assertEquals(-20.0f, profile.stepAtMinecraftTick(1).forwardRaw());
        assertEquals(-100.0f, profile.stepAtMinecraftTick(2).forwardRaw());
        assertEquals(-140.0f, profile.stepAtMinecraftTick(3).forwardRaw());
        assertEquals(-60.0f, profile.stepAtMinecraftTick(4).forwardRaw());
        assertTrue(profile.stepAtMinecraftTick(5).isZero());
        assertEquals(-320.0f, profile.forwardDistanceRawTotal());
        assertEquals(-8.0f, profile.minecraftDistanceTotal());
    }
}
