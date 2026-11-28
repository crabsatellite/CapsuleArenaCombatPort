package dev.capsulearena.combat;
import org.junit.jupiter.api.Test;
import dev.capsulearena.combat.SourceRangedAimRuntime.Vec3;
import static org.junit.jupiter.api.Assertions.*;
final class SourceFunnelCreatorAimTest {
    @Test void fullCameraBasisRejectsNonfiniteSkewAndWrongHandedness() {
        Vec3 f=new Vec3(0,0,1),r=new Vec3(-1,0,0),u=new Vec3(0,1,0);
        assertTrue(SourceFunnelCreatorAim.validCameraBasis(f,r,u));
        assertFalse(SourceFunnelCreatorAim.validCameraBasis(f,r.scale(-1),u));
        assertFalse(SourceFunnelCreatorAim.validCameraBasis(f,new Vec3(0,0,1),u));
        assertFalse(SourceFunnelCreatorAim.validCameraBasis(f,new Vec3(Double.NaN,0,0),u));
    }
    @Test void globalSourceCoordinateBoundaryRoundtripsWithoutBorrowingMeshZReflection() {
        var p=new Vec3(.5,1.25,-2);
        var s=SourceFunnelCreatorAim.point(p);assertEquals(-20,s.x());assertEquals(50,s.y());assertEquals(-80,s.z());
        assertEquals(p,SourceFunnelCreatorAim.point(s));
        assertEquals(new Vec3(-1,0,0),SourceFunnelCreatorAim.direction(SourceFunnelCreatorAim.direction(new Vec3(-1,0,0))));
    }
}
