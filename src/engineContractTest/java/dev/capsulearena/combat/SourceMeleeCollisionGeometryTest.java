package dev.capsulearena.combat;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Minecraft-typed geometry belongs to the engine lane, not the pure JVM lane. */
class SourceMeleeCollisionGeometryTest {
    @Test void activatedModelSphereUsesCopiedSceneScaleWithItsOwnLocalGeometry() {
        var root = new Vec3(2, 4, 6);
        // 10087 -> 10088: target-local radius7/center9, copied scene scale8.
        var copied = SourceMeleeCollision.resolveTargetUnitSphere(root, 8, 7, 9);
        var reinitialized = SourceMeleeCollision.resolveTargetUnitSphere(root, 6, 7, 9);
        assertEquals(1.4f, copied.radiusBlocks(), .000001f);
        assertEquals(1.8, copied.center().y - root.y, .000001);
        assertEquals(1.05f, reinitialized.radiusBlocks(), .000001f);
        var point = new SourceMeleeCollision.Sphere(root.add(0, 3.1, 0), 0);
        assertTrue(copied.intersects(point));
        assertFalse(reinitialized.intersects(point));
    }
}
