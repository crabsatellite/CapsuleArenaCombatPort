package dev.capsulearena.client.camera;

import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import dev.capsulearena.test.NativeCameraInputOracle;
import static org.junit.jupiter.api.Assertions.*;

class NativeCameraInputDifferentialTest {
    @Test void actualNativeInputAndPitchWindowsAreBitExactAcrossBothX87Modes() throws Exception {
        var result=NativeCameraInputOracle.verify(Path.of(""));
        assertEquals(3072,result.inputSamples()); assertEquals(1024,result.pitchSamples());
    }

    @Test void nativeConstantsAreWidenedFloatValuesNotDoubleLiterals() {
        assertNotEquals(0.4,SourceCameraInputKernel.OLD_WEIGHT);
        assertNotEquals(0.6,SourceCameraInputKernel.NEW_WEIGHT);
        assertEquals((double)0.4f,SourceCameraInputKernel.OLD_WEIGHT);
        assertEquals((double)0.6f,SourceCameraInputKernel.NEW_WEIGHT);
    }

}
