package dev.capsulearena.vfx;
import dev.capsulearena.test.NativeParticleSpaceOracle;import org.junit.jupiter.api.Test;import java.nio.file.Path;import static org.junit.jupiter.api.Assertions.*;
class SourceParticleSpatialStateTest {
    @Test void completeBirthUpdateAndDrawGrid()throws Exception{var r=NativeParticleSpaceOracle.verify(Path.of("."));assertEquals(27648,r.samples());System.out.println(r);}
    @Test void ownerAndDrawTranslationArePaired(){var w=SourceSpriteGeometry.identity();w[12]=10;var m=SourceParticleSpatialDraw.spriteMatrix(new SourceSpriteGeometry.V(4,0,0),w);assertEquals(6,m[12]);}
}
