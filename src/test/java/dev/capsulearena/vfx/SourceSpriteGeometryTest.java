package dev.capsulearena.vfx;
import dev.capsulearena.test.NativeSpriteVertexOracle;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
class SourceSpriteGeometryTest {
    @Test void fullCurrentExeVertexGridMatches()throws Exception{System.out.println(NativeSpriteVertexOracle.verify(Path.of("")));}
    @Test void cameraBillboardUsesSizeXOnBothFullHalfExtents(){
        var q=SourceSpriteGeometry.build(NativeSpriteVertexOracle.input(new String[]{"sprite","0","0","0","0","0","1","0","0","1"}));
        assertEquals(4,q.b().position().x()-q.a().position().x());assertEquals(4,q.c().position().y()-q.a().position().y());
    }
    @Test void zeroMotionDoesNotBecomeACameraBillboard(){
        var q=SourceSpriteGeometry.build(NativeSpriteVertexOracle.input(new String[]{"sprite","0","0","1","0","0","0","0","0","1"}));
        assertEquals(q.a().position(),q.b().position());assertEquals(q.a().position(),q.d().position());
    }
    @Test void sourceAtlasIsColumnMajorAndFractionalAlphaIsOrCombined(){
        var q=SourceSpriteGeometry.build(NativeSpriteVertexOracle.input(new String[]{"sprite","0","0","0","0","0","1","0","2","1"}));
        assertEquals(0,q.a().u());assertEquals(.75f,q.a().v());assertEquals(0xe77f33ef,q.a().argb());
    }
}
