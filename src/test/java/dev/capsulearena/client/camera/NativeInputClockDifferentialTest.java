package dev.capsulearena.client.camera;
import dev.capsulearena.test.NativeInputClockOracle;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
class NativeInputClockDifferentialTest {
    @Test void nativeForcedRateCachedReadsAndEveryClockFieldMatch() throws Exception {
        var result=NativeInputClockOracle.verify(Path.of("."));
        assertEquals(40,result.configSamples());assertEquals(96,result.cacheSamples());assertEquals(5120,result.clockSamples());
    }
}
