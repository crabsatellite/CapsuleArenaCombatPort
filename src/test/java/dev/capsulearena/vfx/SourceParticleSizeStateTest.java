package dev.capsulearena.vfx;

import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SourceParticleSizeStateTest {
    private static final SourceParticleSizeState.Size BASE = new SourceParticleSizeState.Size(100, 80, 60);
    private static final SourceParticleSizeState.Size CURRENT = new SourceParticleSizeState.Size(11, 13, 17);
    private static final SourceParticleSizeState.Scalar NONE = SourceParticleSizeState.Scalar.NONE;

    @Test void productionBindsParentProfileAndEveryUpdateUsesNativeState() throws Exception {
        String effect = java.nio.file.Files.readString(Path.of("src/main/java/dev/capsulearena/vfx/ArenaEffect.java"));
        assertTrue(effect.contains("emitter.bindSourceEffectSize(def)"));
        String emitter = java.nio.file.Files.readString(Path.of("src/main/java/dev/capsulearena/vfx/ArenaEmitter.java"));
        assertTrue(emitter.contains("sourceSizeState.update("));
        assertTrue(emitter.contains("SourceParticleSizeState.from(def, effect)"));
        // Full parsed-source/emitter differential lives in GameTest: this JVM
        // classpath deliberately contains no Minecraft Vec3 or engine fixture.
    }
    @Test void vectorCurveOverridesScalarAndZeroLifeIsZero() {
        var scalar = new SourceParticleSizeState.Scalar(true, false, 0, List.of(new SourceParticleSizeState.ScalarKey(10, 0)));
        var profile = new SourceParticleSizeState(scalar, true, List.of(
                new SourceParticleSizeState.VectorKey(new SourceParticleSizeState.Size(.5f, 2, 3), 0)), NONE);
        assertEquals(new SourceParticleSizeState.Size(50, 160, 180), profile.update(BASE, CURRENT, 0, 1));
        assertEquals(new SourceParticleSizeState.Size(0, 0, 0), profile.update(BASE, CURRENT, 0, 0));
        assertEquals(new SourceParticleSizeState.Size(0, 0, 0), profile.update(BASE, CURRENT, .5f, 1));
    }
    @Test void inverseUsesAbsoluteAgeEvenWithoutKeys() {
        var profile = new SourceParticleSizeState(new SourceParticleSizeState.Scalar(true, true, 0, List.of()), false, List.of(), NONE);
        assertEquals(new SourceParticleSizeState.Size(50, 40, 30), profile.update(BASE, CURRENT, 1, 4));
    }
    @Test void scalarBeyondLastDefaultsOneAndEffectOnlyWriterAccumulates() {
        var scalar = new SourceParticleSizeState.Scalar(true, false, 0, List.of(new SourceParticleSizeState.ScalarKey(2, .5f)));
        assertEquals(BASE, new SourceParticleSizeState(scalar, false, List.of(), NONE).update(BASE, CURRENT, .75f, 1));
        var effect = new SourceParticleSizeState(NONE, false, List.of(), scalar);
        var once = effect.update(BASE, CURRENT, .5f, 1);
        assertEquals(new SourceParticleSizeState.Size(22, 26, 34), once);
        assertEquals(new SourceParticleSizeState.Size(44, 52, 68), effect.update(BASE, once, .5f, 1));
    }
    @Test void exactZeroKeyTimeIsNotAnEpsilonWindow() {
        var scalar = new SourceParticleSizeState.Scalar(true, false, 0, List.of(
                new SourceParticleSizeState.ScalarKey(2, 0), new SourceParticleSizeState.ScalarKey(4, .00001f)));
        var state = new SourceParticleSizeState(scalar, false, List.of(), NONE);
        assertEquals(new SourceParticleSizeState.Size(200, 160, 120), state.update(BASE, CURRENT, 0, 1));
        assertEquals(new SourceParticleSizeState.Size(300, 240, 180), state.update(BASE, CURRENT, .000005f, 1));
    }
}
