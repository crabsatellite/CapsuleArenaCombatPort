package dev.capsulearena.client.camera;
import dev.capsulearena.test.OfficialLua50CameraProgramOracle;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
class OfficialLua50CameraRandomDomainDifferentialTest {
 @Test void everyProgramMatchesOfficialLuaAtBothFiniteRandomEndpoints() throws Exception {
  for(String policy:java.util.List.of("upper","lower","inner-low","inner-high")) {
   var result=OfficialLua50CameraProgramOracle.verify(Path.of(""),policy);
   assertEquals(policy,result.randomPolicy());assertEquals(593,result.programs());assertEquals(1186,result.cases());
   assertEquals(2,result.sourceErrorCases());assertEquals(29208,result.comparedTraces());assertTrue(result.maximumArgumentError()<=1e-5);
  }
 }
}
