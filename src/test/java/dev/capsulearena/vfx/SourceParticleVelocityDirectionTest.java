package dev.capsulearena.vfx;

import dev.capsulearena.test.NativeParticleVelocityOracle;
import dev.capsulearena.test.NativeParticleRotationOracle;
import dev.capsulearena.vfx.SourceParticleVelocityDirection.Vector;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class SourceParticleVelocityDirectionTest {
    @Test void nativeRotationSourceGridUsesLiteralIdentityFrames() throws Exception {
        assertEquals(3456,NativeParticleRotationOracle.verify(Path.of("")).samples());
    }
    @Test void unknownRotationModesFailClosed() {
        assertThrows(IllegalArgumentException.class,() -> SourceParticleVelocityDirection.resolveRotationSource(4,Vector.ZERO));
        assertThrows(IllegalArgumentException.class,() -> ArenaEmitterDef.RotationSource.fromInt(4));
        assertEquals(3,ArenaEmitterDef.RotationSource.fromInt(3).value);
    }
    @Test void originalFullBirthGridMatchesDirectionKernel() throws Exception {
        var result=NativeParticleVelocityOracle.verify(Path.of(""));
        assertEquals(864,result.samples());System.out.println("native particle velocity "+result);
    }
    @Test void zeroDirectionOverwritesVelocityInBothReplicatedModes() {
        for(int mode:new int[]{1,2}) {
            var result=SourceParticleVelocityDirection.resolve(mode,1,Vector.ZERO,Vector.ZERO,new Vector(3,5,7),11,false,null);
            assertEquals(0,result.x(),0);assertEquals(0,result.y(),0);assertEquals(0,result.z(),0);
        }
    }
}
