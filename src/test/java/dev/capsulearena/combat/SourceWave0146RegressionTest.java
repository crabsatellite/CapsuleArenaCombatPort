package dev.capsulearena.combat;

import dev.capsulearena.data.ArenaStatAdapter;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SourceWave0146RegressionTest {
    @Test
    void splitMissileDeliverySeeksTargetAndHealFormulaMatchesBinary() {
        assertTrue(WeaponDeliveryKind.SPLIT_MISSILE.seeksTarget());
        assertEquals(110006, SourceHitWord.select(0, true, false, false, 1.0f, 1.0f));
        assertFalse(SourceHitWord.ordinaryContactWordAllowed(SourceUnitHurtState.KNOCKDOWN, false));
        assertFalse(SourceHitWord.ordinaryContactWordAllowed(SourceUnitHurtState.SPECIAL, false));
        assertTrue(SourceHitWord.ordinaryContactWordAllowed(SourceUnitHurtState.NORMAL, false));
        assertTrue(SourceHitWord.ordinaryContactWordAllowed(SourceUnitHurtState.SPECIAL_HURT, true));
        assertFalse(SourceHitWord.ordinaryContactWordAllowed(SourceUnitHurtState.SPECIAL_HURT, false));
        assertEquals(28.0f, ArenaStatAdapter.toMinecraftHealth(3500 / 5), 1.0E-4f);
        assertEquals(16.0f, ArenaStatAdapter.toMinecraftHealth(2000 / 5), 1.0E-4f);
    }
}
