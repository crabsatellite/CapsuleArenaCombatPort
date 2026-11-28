package dev.capsulearena.client.animation;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.format.ZoaModParser;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class SourceCachedNodeWorldTest {
    @Test void restoringCachedWorldCopiesLiteralBitsWithoutSamplingOrChangingSqt() throws Exception {
        var model=new BakedArenaModel(ZoaModParser.parse(Files.readAllBytes(Path.of(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/2218.mod"))),"2218"));
        var binding=AnimationBinding.sourceModelLoadedPose(model);
        var sqt=binding.copyCurrentSourceSqtPose();var world=binding.copyCurrentWorldPose();
        world[0][12]=Float.intBitsToFloat(0x7fc01234);world[0][13]=-0f;
        binding.restoreCurrentWorldPose(world);
        assertEquals(0x7fc01234,Float.floatToRawIntBits(binding.getCorrectedWorldTM(0)[12]));
        assertEquals(0x80000000,Float.floatToRawIntBits(binding.getCorrectedWorldTM(0)[13]));
        world[0][12]=42;
        assertEquals(0x7fc01234,Float.floatToRawIntBits(binding.getCorrectedWorldTM(0)[12]));
        var after=binding.copyCurrentSourceSqtPose();
        for(int i=0;i<sqt.length;i++)assertArrayEquals(sqt[i],after[i]);
        var invalid=binding.copyCurrentWorldPose();invalid[0][12]=99;invalid[invalid.length-1]=new float[15];
        assertThrows(IllegalArgumentException.class,()->binding.restoreCurrentWorldPose(invalid));
        assertEquals(0x7fc01234,Float.floatToRawIntBits(binding.getCorrectedWorldTM(0)[12]));
        assertThrows(IllegalArgumentException.class,()->binding.restoreCurrentWorldPose(new float[0][]));
    }
}
