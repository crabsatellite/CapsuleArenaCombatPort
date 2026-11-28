package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceUnitSoundPolicyTest {
    @Test void defaultMessageDoesNotQueryType10AndSelectsPreloadedNormalField() {
        for (boolean type10 : new boolean[]{false, true}) {
            var sound = SourceUnitSoundPolicy.resolve(dev.capsulearena.content.EngineResourcesFixture.TABLE, 0, type10);
            assertEquals(0xE50, sound.fieldOffset()); assertEquals("sounds/destroyed.zsd", sound.path());
        }
        assertEquals(2000, SourceUnitSoundPolicy.NEAR_RAW); assertEquals(3000, SourceUnitSoundPolicy.FAR_RAW);
    }
    @Test void everyNonzeroByteUsesAlternateOnlyWhenLiteralType10QueryIsFalse() {
        for (int flag = 1; flag <= 255; flag++) {
            assertNull(SourceUnitSoundPolicy.resolve(dev.capsulearena.content.EngineResourcesFixture.TABLE, flag, true));
            var sound = SourceUnitSoundPolicy.resolve(dev.capsulearena.content.EngineResourcesFixture.TABLE, flag, false);
            assertEquals(0xE54, sound.fieldOffset()); assertEquals("sounds/destroyed-alt.zsd", sound.path());
        }
        assertThrows(IllegalArgumentException.class, () -> SourceUnitSoundPolicy.resolve(dev.capsulearena.content.EngineResourcesFixture.TABLE, -1, false));
        assertThrows(IllegalArgumentException.class, () -> SourceUnitSoundPolicy.resolve(dev.capsulearena.content.EngineResourcesFixture.TABLE, 256, false));
    }
}
