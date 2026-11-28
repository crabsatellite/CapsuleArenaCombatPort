package dev.capsulearena.client.camera;
import dev.capsulearena.test.OfficialLua50BallCameraOracle;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
class OfficialLua50BallCameraDifferentialTest {
 @Test void officialLua50LocalAndTargetBranchesMatchJavaVmAndSession() throws Exception {
  var result=OfficialLua50BallCameraOracle.verify(Path.of(""));
  assertEquals(6,result.traces());assertEquals(2,result.sourcePrograms());assertTrue(result.maximumError()<=2e-7);
 }
}
