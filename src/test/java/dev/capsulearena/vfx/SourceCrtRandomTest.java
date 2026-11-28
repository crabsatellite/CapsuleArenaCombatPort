package dev.capsulearena.vfx;
import org.junit.jupiter.api.Test;import static org.junit.jupiter.api.Assertions.*;import java.nio.file.Path;
class SourceCrtRandomTest {
 @Test void transitionMatchesVisualC(){var r=new SourceCrtRandom(1);assertEquals(41,r.nextInt15());assertEquals(18467,r.nextInt15());}
 @Test void fullNativeShapeAndRangeGrid()throws Exception{var r=dev.capsulearena.test.NativeParticleRngOracle.verify(Path.of("."));assertEquals(18432,r.samples());System.out.println(r);}
}
