package dev.capsulearena.combat;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import dev.capsulearena.test.NativeSniperInputOracle;
import static org.junit.jupiter.api.Assertions.*;
class NativeSniperInputDifferentialTest {
    @Test void keyboardAndScopeDecisionsMatchNativeExecution() throws Exception {
        assertEquals(168,NativeSniperInputOracle.verify(Path.of("")));
    }
    @Test void heldDoesNotBecomeAnotherPressAndFireGateFailureDoesNotFallThroughToExit() {
        assertEquals(2,SourceSniperControl.sampleKey(0,true));
        assertEquals(3,SourceSniperControl.sampleKey(2,true));
        assertFalse(SourceSniperControl.eligibleEdge(3,3,2));
        assertEquals(SourceSniperControl.Decision.NONE,SourceSniperControl.scopedUpdate(true,true,true,false));
    }
    @Test void sourceMoveStateExclusionsAreHurtKnockdownAndKnockUp() {
        for(int raw=0;raw<20;raw++)assertEquals(raw!=11&&raw!=12&&raw!=13,SourceSniperControl.movementAllowsScope(raw));
    }
}
