package dev.capsulearena.vfx;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceEffectLifetimeTest {
    @Test void rootAutoDestroyIsIndependentOfEmitterPoolFlags() {
        assertFalse(SourceEffectLifetime.expired(true,false,1.19f,1));
        assertTrue(SourceEffectLifetime.expired(true,false,1.2f,1));
        assertFalse(SourceEffectLifetime.expired(false,false,100,1));
        assertFalse(SourceEffectLifetime.expired(true,true,100,1));
        assertTrue(SourceEffectLifetime.expired(true,false,0,0));
    }
    @Test void modelResourceRetentionMustNotSuppressAnExpiredTypeThreeRestore() throws Exception {
        assertFalse(SourceEffectLifetime.requiresForcedRestore(3, true));
        assertTrue(SourceEffectLifetime.requiresForcedRestore(3, false));
        for (int option : new int[]{0, 1, 2}) {
            assertTrue(SourceEffectLifetime.requiresForcedRestore(option, true));
            assertTrue(SourceEffectLifetime.requiresForcedRestore(option, false));
        }
        String bridge = java.nio.file.Files.readString(java.nio.file.Path.of(
                "src/main/java/dev/capsulearena/client/MechVfx.java"));
        String restore = bridge.split("private static void forcedRestoreForAttach")[1]
                .split("private static int findMatchingObsEffect")[0];
        assertTrue(restore.contains("effect.isSourceLogicalActive()"));
        assertFalse(restore.contains("effect.isFinished()"));
    }
    @Test void deadlineUsesTheNativePromotedFloatLiteralAndUnorderedComparison() {
        assertFalse(SourceEffectLifetime.expired(true, false, 12, 10));
        assertTrue(SourceEffectLifetime.expired(true, false, Math.nextUp(12f), 10));
        assertTrue(SourceEffectLifetime.expired(true, false, Float.POSITIVE_INFINITY, 10));
        assertTrue(SourceEffectLifetime.expired(true, false, Float.NaN, 10));
        assertFalse(SourceEffectLifetime.expired(true, false, Float.NEGATIVE_INFINITY, 10));
    }
}
