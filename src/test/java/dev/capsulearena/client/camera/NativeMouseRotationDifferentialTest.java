package dev.capsulearena.client.camera;
import dev.capsulearena.test.NativeMouseRotationOracle;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
class NativeMouseRotationDifferentialTest {
    @Test void nativeYawPitchBodyAxisAndComposedMouseCameraMatch() throws Exception {
        var result=NativeMouseRotationOracle.verify(Path.of("."));
        assertEquals(1920,result.rotations());assertEquals(640,result.references());
        assertTrue(result.maximumCameraError()<2e-4);
    }
}
