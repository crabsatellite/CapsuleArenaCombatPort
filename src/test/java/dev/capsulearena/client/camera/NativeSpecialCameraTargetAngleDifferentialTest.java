package dev.capsulearena.client.camera;
import dev.capsulearena.test.NativeSpecialCameraTargetAngleOracle;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
class NativeSpecialCameraTargetAngleDifferentialTest {
 @Test void signedHorizontalAndLiteralSecondAngleMatchRealProducer() throws Exception {
  var result=NativeSpecialCameraTargetAngleOracle.verify(Path.of(""));assertEquals(9,result.cases());assertEquals(18,result.nativeRows());assertTrue(result.maximumError()<=2e-6);
 }
}
