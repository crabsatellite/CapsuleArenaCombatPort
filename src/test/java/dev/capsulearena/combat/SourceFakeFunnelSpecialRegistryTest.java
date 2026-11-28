package dev.capsulearena.combat;

import dev.capsulearena.testsupport.OriginalNames;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceFakeFunnelSpecialRegistryTest {
    @Test
    void currentPlayableCorpusLoadsWithoutDefaults() {
        assertEquals(47, SourceFakeFunnelSpecialRegistry.all().size());
        var unit14004 = SourceFakeFunnelSpecialRegistry.forWeapon(43100);
        assertEquals("0325.scp", unit14004.scriptFile());
        assertEquals("93a287825d726dc499d838dd5599ea5d7f8d35a374d617826e6cf54efcb04fd5", OriginalNames.sha256(unit14004.function()), "unit 14004 weapon 43100 script function");
        assertEquals(1, unit14004.startActionIndex());
        assertEquals(3, unit14004.endActionIndex());
        assertFalse(unit14004.activeAtActionIndex(0));
        assertTrue(unit14004.activeAtActionIndex(1));
        assertTrue(unit14004.activeAtActionIndex(3));
        assertEquals("mdrs\\1883.mod", unit14004.modelPathForFakeFunnelId(1));
    }

    @Test
    void nonblankIdOneModelIsNotCollapsedToSlotZero() {
        var unit16022 = SourceFakeFunnelSpecialRegistry.forWeapon(43191);
        assertEquals("mdrs\\2098.mod", unit16022.modelPathForFakeFunnelId(0));
        assertEquals("mdrs\\2099.mod", unit16022.modelPathForFakeFunnelId(1));
    }

    @Test
    void unit10238DispatchesOnlyClipReachablePulsesAndDistinctSound() {
        var unit10238 = SourceFakeFunnelSpecialRegistry.forWeapon(46027);
        var action = unit10238.actorActionForFakeFunnelId(1);
        assertEquals("mdrs\\6759.mod", action.modelPath());
        assertEquals(java.util.List.of(8, 10, 12, 14, 16),
                action.attackPointFrames());
        assertEquals(java.util.List.of(6, 7, 8, 10, 11),
                action.attackPointMinecraftTicks());
        assertEquals("sdrs\\0039.zsd", action.attackSoundPath());
    }
}
