package dev.capsulearena.vfx;

import dev.capsulearena.test.NativeSwordLightOracle;
import dev.combatcontent.kernel.RibbonTrail.Point;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class SourceSwordLightGeometryTest {
    @Test void actualDllPushAndUpdateBuffersMatchAcrossBothX87Modes() throws Exception {
        var result = NativeSwordLightOracle.verify(Path.of(""));
        assertEquals(1152, result.inputs());
        assertEquals(2304, result.snapshots());
        assertEquals(299892, result.vertices());
        System.out.println("native CSwordLight differential " + result);
    }

    @Test void subIntervalMotionDoesNotInventMinimumSubdivision() {
        var kernel = new SourceSwordLightGeometry(10, .85f, 0, -1, true);
        kernel.play();
        for (int i = 0; i < 10; i++) kernel.push(new Point(i, 0, 0), new Point(i, 45, 0));
        assertEquals(1, kernel.pairCount());
        assertEquals(2, kernel.tailVertexCount());
        assertFalse(kernel.renderable());
    }

    @Test void texturedFirstAppendUsesDeclaredAdapterUntilNextSourceUpdate() {
        var kernel = new SourceSwordLightGeometry(10, .85f, 0, -1, true);
        kernel.play();
        for (int i = 0; i < 4; i++) {
            kernel.update();
            kernel.push(new Point(i * 20, 0, 0), new Point(i * 20, 45, 0));
        }
        assertTrue(kernel.pairCount() > 0);
        assertEquals(kernel.pairCount(), kernel.sourceUndefinedUvPairCount());
        assertFalse(kernel.sourceDefinedUv(0));
        assertEquals(0.0f, kernel.pair(0).u());
        assertEquals(0.0f, kernel.pair(0).centerV());
        assertEquals(0.0f, kernel.pair(0).edgeV());

        kernel.update();
        assertEquals(0, kernel.sourceUndefinedUvPairCount());
        assertTrue(kernel.sourceDefinedUv(0));
        assertEquals(1.0f, kernel.pair(0).u());
        assertEquals(1.0f, kernel.pair(0).centerV());
        assertEquals(0.0f, kernel.pair(0).edgeV());

        // Play resets the visible count but not the native fixed storage.
        kernel.play();
        for (int i = 0; i < 4; i++) {
            kernel.update();
            kernel.push(new Point(i * 20, 5, 0), new Point(i * 20, 50, 0));
        }
        assertTrue(kernel.pairCount() > 0);
        assertEquals(0, kernel.sourceUndefinedUvPairCount());
    }
}
