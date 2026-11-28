package dev.capsulearena.vfx;
import dev.capsulearena.test.NativeMeshMatrixOracle;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
class SourceMeshParticleTransformTest {
    @Test void nativeMatrixGrid()throws Exception {assertEquals(19200,NativeMeshMatrixOracle.verify(Path.of(".")).liveMatrices());}
    @Test void nativeAnglesTruncateWithoutTurnConversion(){assertEquals(0,SourceMeshParticleTransform.angle(.99f,0,0));assertEquals(-1,SourceMeshParticleTransform.angle(-1.99f,0,0));assertEquals(65535,SourceMeshParticleTransform.angle(65535,0,0));}
    @Test void translationPrecedesScale(){var m=SourceMeshParticleTransform.matrix(false,new float[3],new float[3],0,new float[]{1,2,3},new float[]{2,3,5},null);assertEquals(2,m[12]);assertEquals(6,m[13]);assertEquals(15,m[14]);}
}
