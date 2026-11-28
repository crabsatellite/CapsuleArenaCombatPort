package dev.capsulearena.combat;

import dev.capsulearena.combat.SourceRangedAimRuntime.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceUnitDestructionTest {
    @Test void literalMessageTwoUsesDetachedExplosionNotDeathAni() {
        var plan = SourceUnitDestruction.resolve(new Vec3(1, 2, 3), 6, 1);
        assertEquals(3.249994945526123, plan.position().y(), 1e-8);
        assertEquals(1.5f, plan.effectScale());
        assertEquals("effects/destruction.zfx", SourceUnitDestruction.effect(dev.capsulearena.content.EngineResourcesFixture.TABLE, false));
        assertEquals("effects/map-defeat.zfx", SourceUnitDestruction.effect(dev.capsulearena.content.EngineResourcesFixture.TABLE, true));
    }
    @Test void scaleModifierAffectsBothPositionAndEffect() {
        var normal = SourceUnitDestruction.resolve(Vec3.ZERO, 6, 1);
        var enlarged = SourceUnitDestruction.resolve(Vec3.ZERO, 6, 1.7f);
        assertEquals(normal.position().y() * 1.7, enlarged.position().y(), 1e-6);
        assertEquals(normal.effectScale() * 1.7f, enlarged.effectScale(), 1e-6);
        assertThrows(IllegalArgumentException.class, () -> SourceUnitDestruction.resolve(Vec3.ZERO, 0, 1));
    }
}
