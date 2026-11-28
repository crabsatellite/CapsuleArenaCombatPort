package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceModelRootOpacityRuntimeTest {
    @Test
    void knockdownReplaysTheLiteralSixteenUpdateTriangle() {
        var sample = SourceModelRootOpacityRuntime.advance(
                SourceModelRootOpacityRuntime.initial(), SourceUnitHurtState.NORMAL, 17);
        assertEquals(1.0f, sample.factor368());
        sample = SourceModelRootOpacityRuntime.advance(
                sample, SourceUnitHurtState.KNOCKDOWN, 0);
        assertEquals(0, sample.counter());
        for (int counter = 1; counter <= 16; counter++) {
            sample = SourceModelRootOpacityRuntime.advance(
                    sample, SourceUnitHurtState.KNOCKDOWN, 1);
            float expected = Math.abs(counter - 8) * 0.125f;
            assertEquals(expected, sample.factor368(), 0.0f,
                    "source counter " + counter);
        }
    }

    @Test
    void onlyKnockdownAndRespawnUseTheWaveAndNormalRestoresOpaque() {
        assertTrue(SourceModelRootOpacityRuntime.usesTriangleWave(
                SourceUnitHurtState.KNOCKDOWN));
        assertTrue(SourceModelRootOpacityRuntime.usesTriangleWave(
                SourceUnitHurtState.RESPAWN));
        assertFalse(SourceModelRootOpacityRuntime.usesTriangleWave(
                SourceUnitHurtState.NORMAL));
        var sample = SourceModelRootOpacityRuntime.advance(
                SourceModelRootOpacityRuntime.initial(), SourceUnitHurtState.RESPAWN, 7);
        assertEquals(0.0f, sample.factor368());
        int retainedCounter = sample.counter();
        sample = SourceModelRootOpacityRuntime.advance(
                sample, SourceUnitHurtState.SPECIAL, 20);
        assertEquals(retainedCounter, sample.counter());
        assertEquals(1.0f, sample.factor368());
    }

    @Test
    void elapsedUpdatesRetainNativeIntWrapAndSignedRemainder() {
        var previous = new SourceModelRootOpacityRuntime.Sample(
                Integer.MAX_VALUE, 1.0f, SourceUnitHurtState.RESPAWN);
        var actual = SourceModelRootOpacityRuntime.advance(
                previous, SourceUnitHurtState.RESPAWN, 1);
        assertEquals(Integer.MIN_VALUE, actual.counter());
        assertEquals(SourceModelRootOpacityRuntime.factorForCounter(
                Integer.MIN_VALUE), actual.factor368(), 0.0f);
    }
}
