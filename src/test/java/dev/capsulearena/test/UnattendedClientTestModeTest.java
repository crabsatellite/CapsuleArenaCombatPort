package dev.capsulearena.test;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Pure JVM policy checks: never starts Minecraft, GLFW or an audio device. */
class UnattendedClientTestModeTest {
    @Test
    void automatedTestsWithoutExplicitMediaOutputKeepOrdinaryPresentation() {
        org.junit.jupiter.api.Assumptions.assumeTrue(System.getenv("ARENA_SHOWCASE_DIR") == null,
                "Pure JVM test must not run inside a media capture worker");
        String enabledBefore = System.getProperty("capsulearena.tests.enabled");
        String unattendedBefore = System.getProperty("capsulearena.tests.unattended");
        try {
            System.setProperty("capsulearena.tests.enabled", "true");
            System.setProperty("capsulearena.tests.unattended", "true");
            // Zero is deliberately not a GLFW window. The non-media fallback
            // must return before any native/device/window access.
            assertFalse(dev.capsulearena.showcase.ArenaShowcaseRecorder.skipDesktopPresentation(0));
            assertNull(dev.capsulearena.showcase.ArenaShowcaseRecorder.beginRenderSpan("unit", 0));
            assertDoesNotThrow(() -> dev.capsulearena.showcase.ArenaShowcaseRecorder.endRenderSpan(null));
        } finally {
            restore("capsulearena.tests.enabled", enabledBefore);
            restore("capsulearena.tests.unattended", unattendedBefore);
        }
    }

    @Test
    void everyAutomatedFlagCombinationIsIsolatedOrRefusedBeforeWindowCreation() {
        String enabledBefore = System.getProperty("capsulearena.tests.enabled");
        String unattendedBefore = System.getProperty("capsulearena.tests.unattended");
        try {
            for (String tests : new String[]{null, "false", "true"}) {
                for (String isolation : new String[]{null, "false", "true"}) {
                    restore("capsulearena.tests.enabled", tests);
                    restore("capsulearena.tests.unattended", isolation);
                    assertEquals("true".equals(tests), UnattendedClientTestMode.enabled());
                    if ("true".equals(tests) && !"true".equals(isolation)) {
                        assertThrows(IllegalStateException.class, UnattendedClientTestMode::requireGuardedLaunch);
                        // Still block device access if another callback runs on the failure path.
                        assertTrue(UnattendedClientTestMode.enabled());
                    } else {
                        assertDoesNotThrow(UnattendedClientTestMode::requireGuardedLaunch);
                    }
                }
            }
        } finally {
            restore("capsulearena.tests.enabled", enabledBefore);
            restore("capsulearena.tests.unattended", unattendedBefore);
        }
    }

    private static void restore(String key, String value) {
        if (value == null) System.clearProperty(key);
        else System.setProperty(key, value);
    }
}
