package dev.capsulearena.combat;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class SourceFangDelayClockTest {
    @Test void turnKeepsSixtyDecrementsBeforeItsZeroEntryTransition() {
        int remaining=60;
        for(int i=0;i<60;i++){assertFalse(SourceFangSteering.turnTransitionDue(remaining));remaining--;}
        assertTrue(SourceFangSteering.turnTransitionDue(remaining));assertTrue(SourceFangSteering.turnTransitionDue(-1));
    }
}
