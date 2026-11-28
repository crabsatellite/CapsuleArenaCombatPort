package dev.capsulearena.client.camera;
import dev.capsulearena.test.OfficialLua50CameraProgramOracle;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
class OfficialLua50CameraProgramDifferentialTest {
 @Test void everyAttributedProgramMatchesOfficialLuaOrTheTwoSourceNilBranches() throws Exception {
  var result=OfficialLua50CameraProgramOracle.verify(Path.of(""));assertEquals(593,result.programs());assertEquals(569,result.prototypes());
  assertEquals(1186,result.cases());assertEquals(1184,result.successfulCases());assertEquals(2,result.sourceErrorCases());
  assertEquals(29208,result.comparedTraces());assertTrue(result.maximumArgumentError()<=1e-5);
 }
}
