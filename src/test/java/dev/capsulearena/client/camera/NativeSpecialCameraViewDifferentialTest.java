package dev.capsulearena.client.camera;
import dev.capsulearena.test.NativeSpecialCameraViewOracle;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
class NativeSpecialCameraViewDifferentialTest {
 @Test void nativeEyeTargetDirectionYawPitchAndFovSequenceMatches() throws Exception {
  var result=NativeSpecialCameraViewOracle.verify(Path.of(""));assertEquals(14,result.states());
  assertTrue(result.maximumEyeError()<3e-4);assertTrue(result.maximumDirectionError()<3e-6);assertTrue(result.maximumInternalError()<3e-6);
 }
}
