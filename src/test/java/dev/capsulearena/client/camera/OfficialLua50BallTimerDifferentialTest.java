package dev.capsulearena.client.camera;
import dev.capsulearena.test.OfficialLua50BallTimerOracle;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
class OfficialLua50BallTimerDifferentialTest {
 @Test void officialLua250And500msTimerComboAndCustomBoundariesMatchJava() throws Exception {
  var result=OfficialLua50BallTimerOracle.verify(Path.of(""));assertEquals(48,result.stateEvents());
  assertEquals(20,result.deadlineEqualityEvents());assertEquals(22,result.deadlineChangeEvents());assertEquals(240,result.comparedFields());
 }
}
