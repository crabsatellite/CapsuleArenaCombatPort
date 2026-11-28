package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SourceTraceEffectOverrideRegistryTest {
    @Test
    void currentScriptSettersRemainSuppressedByTheLiteralOuterBaseGate() {
        assertEquals(47, SourceTraceEffectOverrideRegistry.all().size());
        assertEquals(47, SourceTraceEffectOverrideRegistry.all().values().stream()
                .filter(profile -> SourceTraceEffectOverrideRegistry.SUPPRESSED_EMPTY_BASE
                        .equals(profile.status()))
                .count());

        SourceTraceEffectOverrideRegistry.Profile fullArmor =
                SourceTraceEffectOverrideRegistry.forWeapon(43005);
        assertEquals("", fullArmor.baseTraceEffectPath());
        assertEquals(java.util.List.of("fxrs\\2240.zfx"),
                fullArmor.overridePaths());
        assertEquals(2, fullArmor.setterEventCount());
        assertEquals("", SourceTraceEffectOverrideRegistry
                .effectiveTraceEffectPath(43005, ""));
    }

    @Test
    void unrelatedOrSnapshotDriftedBasePathsAreNeverOverridden() {
        assertEquals("Fxrs\\0044.zfx", SourceTraceEffectOverrideRegistry
                .effectiveTraceEffectPath(41002, "Fxrs\\0044.zfx"));
        assertEquals("Fxrs\\9999.zfx", SourceTraceEffectOverrideRegistry
                .effectiveTraceEffectPath(43005, "Fxrs\\9999.zfx"));
    }
}
