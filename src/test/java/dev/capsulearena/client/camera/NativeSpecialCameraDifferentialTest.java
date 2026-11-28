package dev.capsulearena.client.camera;

import dev.capsulearena.test.NativeSpecialCameraOracle;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class NativeSpecialCameraDifferentialTest {
    @Test void allSixSettersAndRealUpdateSequenceMatchEveryNativeFloatBit() throws Exception {
        var result = NativeSpecialCameraOracle.verify(Path.of(""));
        assertEquals(14, result.states());
        assertEquals(196, result.exactFloatFields());
        assertEquals(0.0, result.maximumError());
    }
}
