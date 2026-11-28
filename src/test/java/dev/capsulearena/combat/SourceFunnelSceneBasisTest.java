package dev.capsulearena.combat;

import dev.capsulearena.combat.SourceRangedAimRuntime.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class SourceFunnelSceneBasisTest {
    @Test void bf51d0PreservesInputsAndRebuildsOnlyTheReflectedRight() {
        Vec3 forward = new Vec3(0, .5, 2), up = new Vec3(.2, 3, .4);
        var basis = SourceFunnelSceneBasis.supplied(forward, up);
        assertEquals(forward, basis.forward()); assertEquals(up, basis.secondary());
        assertEquals(up.cross(forward).normalize().scale(-1), basis.right());
        assertEquals(1, basis.right().length(), 1e-12);
    }
    @Test void rendererAndRayNodeCompositionShareTheSameAxisAndScaleBoundary() {
        var basis = SourceFunnelSceneBasis.lookAlong(new Vec3(1, .3, 2));
        var point = new Vec3(2, 3, 5); var scene = new Vec3(100, 20, -80);
        float rawScale = .2f;
        Vec3 ray = basis.modelPointToWorld(point, scene, rawScale);
        float[] matrix=basis.modelMatrix(rawScale / 40);
        for(int axis=0;axis<3;axis++) {
            double submitted=matrix[axis]*point.x()+matrix[4+axis]*point.y()-matrix[8+axis]*point.z();
            double expected=new double[]{ray.x()-scene.x(),ray.y()-scene.y(),ray.z()-scene.z()}[axis];
            assertEquals(expected,submitted,1e-7);
        }
        assertEquals(-1, SourceFunnelSceneBasis.lookAlong(new Vec3(0,0,1)).right().x(), 0);
        var straight=SourceFunnelSceneBasis.lookAlong(new Vec3(0,0,1));
        var node=straight.modelPointToWorld(new Vec3(2,3,5),Vec3.ZERO,1);
        assertEquals(2.0/40,node.x(),1e-7);assertEquals(3.0/40,node.y(),1e-7);
        assertEquals(-5.0/40,node.z(),1e-7,"native extra Y(pi) reverses nonzero forward node offsets");
    }
    @Test void verticalInputDoesNotInventAnAlternateCrossAxis() {
        var basis = SourceFunnelSceneBasis.lookAlong(new Vec3(0,1,0));
        assertEquals(0, basis.right().lengthSqr(),0); assertEquals(0, basis.secondary().lengthSqr(),0);
        assertEquals(new Vec3(0,1,0), basis.forward());
        assertThrows(IllegalArgumentException.class, () -> SourceFunnelSceneBasis.lookAlong(new Vec3(Double.NaN,0,1)));
    }
}
