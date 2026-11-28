package dev.capsulearena.client.animation;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class PredictedCombatAnimationTest {
    @Test void confirmationIsDistinctFromAReplacementAndRejectsOtherActions() {
        var p=new PredictedCombatAnimation();p.request("2992",1,10,40);
        assertEquals(PredictedCombatAnimation.Result.PENDING,p.reconcile(1,"2991",false,14));
        assertEquals(PredictedCombatAnimation.Result.CONFIRMED,p.reconcile(2,"2992",true,15));
        assertFalse(p.active());p.request("2992",2,20,40);
        assertEquals(PredictedCombatAnimation.Result.REJECTED,p.reconcile(3,"hurt",false,21));
    }
    @Test void missingAcknowledgementExpiresRatherThanInventingAState() {
        var p=new PredictedCombatAnimation();p.request("2992",1,0,40);
        assertEquals(PredictedCombatAnimation.Result.REJECTED,p.reconcile(1,"2991",false,41));
        assertNull(p.animation());
    }
}
