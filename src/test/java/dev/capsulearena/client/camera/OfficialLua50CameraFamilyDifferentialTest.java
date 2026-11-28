package dev.capsulearena.client.camera;
import dev.capsulearena.test.OfficialLua50CameraFamilyOracle;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
class OfficialLua50CameraFamilyDifferentialTest {
 @Test void everyApiSequenceFamilyMatchesOfficialLuaAcrossBothViewpointsAndThreeSeconds() throws Exception {
  var result=OfficialLua50CameraFamilyOracle.verify(Path.of(""));
  assertEquals(101,result.families());assertEquals(593,result.weaponCoverage());assertEquals(202,result.cases());
  assertEquals(4394,result.traces());assertEquals(36360,result.sourceInvocations());assertTrue(result.maximumArgumentError()<=1e-5);
 }
}
