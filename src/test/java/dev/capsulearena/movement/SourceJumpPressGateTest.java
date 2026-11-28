package dev.capsulearena.movement;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.capsulearena.movement.SourceJumpPressGate.Decision.*;

class SourceJumpPressGateTest {
    @Test void sourceInputDistinguishesTheEntryThresholdFromDepletion() {
        assertFalse(SourceJumpPressGate.sampleOrdinarySpace(true, true, false, Math.nextDown(10.0f)));
        assertTrue(SourceJumpPressGate.sampleOrdinarySpace(true, true, false, 10.0f));
        assertTrue(SourceJumpPressGate.sampleOrdinarySpace(true, false, true, Math.nextUp(0.0f)));
        assertFalse(SourceJumpPressGate.sampleOrdinarySpace(true, false, true, 0.0f));
        assertFalse(SourceJumpPressGate.sampleOrdinarySpace(true, false, true, -0.25f));
        assertFalse(SourceJumpPressGate.sampleOrdinarySpace(true, false, false, 9.0f));
        assertTrue(SourceJumpPressGate.sampleOrdinarySpace(true, false, false, 10.0f));
        assertFalse(SourceJumpPressGate.sampleOrdinarySpace(false, false, true, 100.0f));
    }

    @Test void releaseAndDeniedRepressNeverRestoreHeldCurve() {
        assertEquals(RELEASED_GRAVITY, SourceJumpPressGate.decide(false,false,false,true));
        assertEquals(RELEASED_GRAVITY, SourceJumpPressGate.decide(true,true,true,true));
        assertEquals(RELEASED_GRAVITY, SourceJumpPressGate.decide(true,true,false,false));
    }
    @Test void gaugeIsPolledWhileHeldWithoutAnotherKeyDownEdge() {
        assertEquals(RELEASED_GRAVITY, SourceJumpPressGate.decide(true,true,false,false));
        assertEquals(SECOND_ADMISSION, SourceJumpPressGate.decide(true,true,false,true));
        assertEquals(HELD_CURVE, SourceJumpPressGate.decide(true,false,true,true));
    }
    @Test void allExplicitNativeBooleanCombinationsKeepTheirBranchPriority() {
        for (boolean held : new boolean[]{false,true})
            for (boolean released : new boolean[]{false,true})
                for (boolean used : new boolean[]{false,true})
                    for (boolean enough : new boolean[]{false,true}) {
                        var actual=SourceJumpPressGate.decide(held,released,used,enough);
                        if(!held) assertEquals(RELEASED_GRAVITY,actual);
                        else if(!released) assertEquals(HELD_CURVE,actual);
                        else if(!used&&enough) assertEquals(SECOND_ADMISSION,actual);
                        else assertEquals(RELEASED_GRAVITY,actual);
                    }
    }
    @Test void theReducedAttackBranchKeepsTheHeldCurveAndRefusesTheSecondJump() {
        assertEquals(HELD_CURVE, SourceJumpPressGate.decide(true,false,false,true,true));
        assertEquals(RELEASED_GRAVITY, SourceJumpPressGate.decide(true,true,false,true,true));
        assertEquals(RELEASED_GRAVITY, SourceJumpPressGate.decide(false,false,false,true,true));
        for (boolean held : new boolean[]{false,true})
            for (boolean released : new boolean[]{false,true})
                for (boolean used : new boolean[]{false,true})
                    for (boolean enough : new boolean[]{false,true})
                        assertEquals(SourceJumpPressGate.decide(held,released,used,enough),
                                SourceJumpPressGate.decide(held,released,used,enough,false));
    }
    @Test void suppliedOrdinaryNativeSequencesMatchEveryAdmissionAndDenial() throws Exception {
        int rows=0;
        for(String mode:new String[]{"027f","037f"}) {
            boolean released=false,used=false;int lastScenario=-1,priorCosts=0;
            for(String line:java.nio.file.Files.readAllLines(java.nio.file.Path.of(
                    ("build/native/"+ContentIdentity.researchPrefix()+"jump-repress-")+mode+".stdout.csv"))) {
                if(!line.startsWith("repress,"))continue;
                var r=line.split(",");int scenario=Integer.parseInt(r[1]);
                if(scenario==3)continue; // terrain1500 has distinct admission/reset.
                if(scenario!=lastScenario){released=used=false;priorCosts=0;lastScenario=scenario;}
                var decision=SourceJumpPressGate.decide(r[3].equals("1"),released,used,r[4].equals("1"));
                int costs=Integer.parseInt(r[12]);
                if(decision==SECOND_ADMISSION){assertEquals(priorCosts+1,costs);assertEquals("00000000",r[5]);}
                else assertEquals(priorCosts,costs);
                assertEquals(decision==RELEASED_GRAVITY,r[7].equals("1"));
                released=r[7].equals("1");used=r[8].equals("1");priorCosts=costs;rows++;
            }
        }
        assertEquals(180,rows);
    }
}
