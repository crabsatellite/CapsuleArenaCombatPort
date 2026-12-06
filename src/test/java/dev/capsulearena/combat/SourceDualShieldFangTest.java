package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceDualShieldFangTest {
    @Test
    void fangProfileDefaultsAndExplicitDualShieldFlagsPreserveCompatibility() {
        SourceFangActorProfile legacy = new SourceFangActorProfile(
                1001, 2001, 35, 2700, "mdrs\\example.mod", 7.0f, 3, 60, 4, "FangInit01");
        assertEquals(1, legacy.volleyCount());
        assertFalse(legacy.blockRelaunchWhileActive());
        assertFalse(legacy.feature39Hijackable());

        SourceFangActorProfile dual = new SourceFangActorProfile(
                1002, 2002, 40, 2700, "mdrs\\example2.mod", 7.0f, 3, 60, 4, "FangInit01",
                2, true, true);
        assertEquals(2, dual.volleyCount());
        assertTrue(dual.blockRelaunchWhileActive());
        assertTrue(dual.feature39Hijackable());
    }

    @Test
    void feature39FangStealAndImpactRespectHijackableAndRadiusGates() {
        assertTrue(SourceFunnelStealRuntime.canTransferFang(
                true, false, true, true, true, true, 1199.5));
        assertFalse(SourceFunnelStealRuntime.canTransferFang(
                false, false, true, true, true, true, 100.0));
        assertFalse(SourceFunnelStealRuntime.canTransferFang(
                true, true, true, true, true, true, 100.0));
        assertFalse(SourceFunnelStealRuntime.canTransferFang(
                true, false, true, true, false, true, 100.0));
        assertFalse(SourceFunnelStealRuntime.canTransferFang(
                true, false, true, true, true, false, 100.0));
        assertFalse(SourceFunnelStealRuntime.canTransferFang(
                true, false, true, true, true, true, 1200.0));

        assertTrue(SourceFunnelStealRuntime.admitsStolenFangHit(true, true, 1, true, true));
        assertFalse(SourceFunnelStealRuntime.admitsStolenFangHit(false, true, 1, true, true));
        assertFalse(SourceFunnelStealRuntime.admitsStolenFangHit(true, false, 1, true, true));
        assertFalse(SourceFunnelStealRuntime.admitsStolenFangHit(true, true, 0, true, true));
        assertFalse(SourceFunnelStealRuntime.admitsStolenFangHit(true, true, 1, false, true));
        assertFalse(SourceFunnelStealRuntime.admitsStolenFangHit(true, true, 1, true, false));
    }
}
