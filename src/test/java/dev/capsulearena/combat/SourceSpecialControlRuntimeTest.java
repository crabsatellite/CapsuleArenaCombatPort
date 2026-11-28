package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceSpecialControlRuntimeTest {
    @Test
    void clampsTheLiteralSourceArrayAndRetainsStatusPair() {
        assertEquals(0, SourceSpecialControlRuntime.clampTargetCount(-1));
        assertEquals(7, SourceSpecialControlRuntime.clampTargetCount(7));
        assertEquals(12, SourceSpecialControlRuntime.clampTargetCount(13));
        assertEquals(0x19, SourceSpecialControlRuntime.SCENE_SELECTOR_MESSAGE_RAW);
        assertEquals(3, SourceSpecialControlRuntime.ATTACKER_STATUS_RAW);
        assertEquals(4, SourceSpecialControlRuntime.VICTIM_STATUS_RAW);
        assertEquals(2, SourceSpecialControlRuntime.TERMINAL_VICTIM_STATUS_RAW);
    }

    @Test
    void specialSplashUsesLiteralRadiusAndNoOrdinarySkillAdditions() {
        assertEquals(7.5f, SourceSpecialControlRuntime.splashRadiusBlocks(300.0f));
        assertEquals(0.0f, SourceSpecialControlRuntime.splashRadiusBlocks(0.0f));
        assertEquals(0.0f, SourceSpecialControlRuntime.splashRadiusBlocks(Float.NaN));
    }

    @Test
    void serverAcceptsOnlyLivingNormalUnprotectedTargets() {
        assertTrue(SourceSpecialControlRuntime.acceptsStrikeTarget(true, 1, false));
        for (int status : new int[]{0, 2, 3, 4, 6, 7}) {
            assertFalse(SourceSpecialControlRuntime.acceptsStrikeTarget(true, status, false));
        }
        assertFalse(SourceSpecialControlRuntime.acceptsStrikeTarget(false, 1, false));
        assertFalse(SourceSpecialControlRuntime.acceptsStrikeTarget(true, 1, true));
    }
}
