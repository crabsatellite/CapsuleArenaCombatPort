package dev.capsulearena.vfx;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SourceParticleColourStateTest {
    private static SourceParticleColourState state(int style,List<SourceParticleColourState.Key> keys){
        var one=new SourceParticleColourState.Colour(1,1,1,1);
        return new SourceParticleColourState(new SourceParticleColourState.Profile(true,style,0,keys,false,0,one,false,0,one));
    }
    @Test void oneIsTheLiteralByteNotNormalizedWhite(){
        var state=state(1,List.of(new SourceParticleColourState.Key(0,new SourceParticleColourState.Colour(1,1,1,1))));
        assertEquals(0x01010101,state.packed(0,1,1,1,1,1));
        assertEquals(0xffffffff,state.packed(.5f,1,1,1,1,1)); // no hold-last
        assertEquals(0xffffffff,state.packed(0,0,1,1,1,1)); // zero life ignores curve
    }
    @Test void rootAndMultiplierPackingUsesNativeLowByteNotClamp(){
        assertEquals(0xff803fbf,state(3,List.of()).packed(0,1,.5f,1.25f,.75f,1));
        assertEquals(0x3f9fefef,state(3,List.of()).packed(0,1,.5f,.75f,.75f,1.25f));
    }
    @Test void parserPreservesRawByteChannelsAndDoesNotGuessFromMagnitude()throws Exception{
        String parser=Files.readString(Path.of("src/main/java/dev/capsulearena/vfx/ZfxParser.java"));
        assertTrue(parser.contains("b.addSourceColorKeyframe(colorTimes[kfIdx]"));
        assertFalse(parser.contains("value > 1.0f"));
        String emitter=Files.readString(Path.of("src/main/java/dev/capsulearena/vfx/ArenaEmitter.java"));
        assertTrue(emitter.contains("sourceColourState.packed("));assertFalse(emitter.contains("private void applyFade("));
    }
}
