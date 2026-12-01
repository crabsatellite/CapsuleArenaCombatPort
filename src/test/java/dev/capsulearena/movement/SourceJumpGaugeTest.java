package dev.capsulearena.movement;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.entity.BoostSystem;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.capsulearena.movement.SourceJumpGaugeFrame.Phase.*;

class SourceJumpGaugeTest {
    @Test void waivedSecondJumpKeepsThe25PointGateAndStillLatchesOnce() {
        var ready = new SourceJumpGaugeBridge();
        assertTrue(ready.apply(f(1, GROUND_START), "10001", 0, true, false, true, 100).accepted());
        assertTrue(ready.apply(f(2, RELEASED), "10001", 0, false, false, true, 25).accepted());
        var free = ready.apply(f(3, SECOND_START), "10001", 0, true, false, true, 25, true);
        assertTrue(free.accepted());
        assertEquals(0, free.admissionCost());
        assertTrue(ready.apply(f(4, RELEASED), "10001", 0, false, false, true, 25).accepted());
        assertFalse(ready.apply(f(5, SECOND_START), "10001", 0, true, false, true, 25, true).accepted());

        var empty = new SourceJumpGaugeBridge();
        assertTrue(empty.apply(f(1, GROUND_START), "10001", 0, true, false, true, 100).accepted());
        assertTrue(empty.apply(f(2, RELEASED), "10001", 0, false, false, true, 24).accepted());
        assertFalse(empty.apply(f(3, SECOND_START), "10001", 0, true, false, true, 24, true).accepted());
    }

    private SourceJumpGaugeFrame f(long sample,SourceJumpGaugeFrame.Phase phase){return new SourceJumpGaugeFrame(sample,"10001",0,phase);}
    @Test void groundAdmissionIsFreeRegardlessOfLaterVehiclePositionAndSecondIsExactOnce(){
        var b=new SourceJumpGaugeBridge();assertEquals(0,b.apply(f(1,GROUND_START),"10001",0,true,false,true,100).admissionCost());
        assertTrue(b.apply(f(2,HELD),"10001",0,true,false,true,90).accepted());
        assertTrue(b.apply(f(3,RELEASED),"10001",0,false,false,true,90).accepted());
        assertEquals(15,b.apply(f(4,SECOND_START),"10001",0,true,false,true,90).admissionCost());
        assertEquals(0,b.apply(f(4,SECOND_START),"10001",0,true,false,true,90).admissionCost());
        assertTrue(b.apply(f(5,RELEASED),"10001",0,false,false,true,70).accepted());
        assertTrue(b.apply(f(6,RELEASED),"10001",0,true,false,true,70).accepted());
        assertFalse(b.frame().consumerActive());
        assertFalse(b.apply(f(7,SECOND_START),"10001",0,true,false,true,70).accepted());
    }
    @Test void staleBindingUnknownProducerAndInsufficientGaugeCannotBorrowControl(){
        for(int variant=0;variant<4;variant++){
            var b=new SourceJumpGaugeBridge();b.apply(f(1,GROUND_START),"10001",0,true,false,true,100);
            b.apply(f(2,RELEASED),"10001",0,false,false,true,100);
            var r=b.apply(f(3,SECOND_START),variant==0?"10002":"10001",variant==1?1:0,true,false,variant!=2,variant==3?24:100);
            assertFalse(r.accepted());assertFalse(b.frame().available());assertEquals(0,r.admissionCost());
        }
        var b=new SourceJumpGaugeBridge();assertFalse(b.apply(f(1,HELD),"10001",0,true,false,true,100).accepted());
        b.reset();assertTrue(b.apply(f(1,GROUND_START),"10001",0,true,false,true,100).accepted());
    }
    @Test void ordinaryReleasedAirNeitherDrainsNorRegeneratesDespitePhysicalHeld(){
        var b=new BoostSystem();b.setBoostGauge(50);
        var budget=new SourceJumpGaugeBudget(.58333337f,.55f,false,false);
        for(int tick=0;tick<12;tick++)b.tick(false,true,true,false,budget);
        assertEquals(50,b.getBoostGauge(),0);
    }
    @Test void exactThreeSourceDebitsAndGroundRegenerationUseF32Stores(){
        var b=new BoostSystem();b.setBoostGauge(50);float cost=SourceJumpGaugeBudget.sourceDebit(0,20f/60f,0);
        float expected=50;for(int i=0;i<3;i++)expected-=cost;
        b.tick(false,true,true,false,new SourceJumpGaugeBudget(cost,.55f,true,false));
        assertEquals(Float.floatToIntBits(expected),Float.floatToIntBits(b.getBoostGauge()));
        for(int i=0;i<3;i++)expected+=.55f;
        b.tick(true,false,false,false,new SourceJumpGaugeBudget(cost,.55f,false,true));
        assertEquals(Float.floatToIntBits(expected),Float.floatToIntBits(b.getBoostGauge()));
    }
    @Test void everyRecordedNativeContinuousDebitMatchesRawMasteredTypeNotGrade() throws Exception {
        int rows=0;
        for(String mode:new String[]{"027f","037f"})for(String line:java.nio.file.Files.readAllLines(java.nio.file.Path.of(("build/native/"+ContentIdentity.researchPrefix()+"jump-gauge-")+mode+".stdout.csv"))){
            if(!line.startsWith("debit,"))continue;var r=line.split(",");if(!r[3].equals("00671FF4"))continue;
            int c=Integer.parseInt(r[1]),mastered=c/4,discount=(c/2)%2;
            int expected=(int)Long.parseLong(r[4],16);
            assertEquals(expected,Float.floatToRawIntBits(SourceJumpGaugeBudget.sourceDebit(mastered,20f/60f,discount==1?.2f:0)));rows++;
        }
        assertEquals(216,rows);
    }
    @Test void physicalInputAndOutputCommandsRemainDistinctAndFinite(){
        assertTrue(f(1,HELD).sameCommand(f(2,HELD)));assertFalse(f(1,HELD).sameCommand(f(2,RELEASED)));
        assertThrows(IllegalArgumentException.class,()->new SourceJumpGaugeFrame(0,"10001",0,HELD));
        assertThrows(IllegalArgumentException.class,()->new SourceJumpGaugeBudget(Float.NaN,0,true,false));
    }
    @Test void subTickSecondJumpWithReleasedInTickBillsExactOnceAndRejectsRepeatOrLowGauge(){
        var b=new SourceJumpGaugeBridge();
        assertTrue(b.apply(f(1,GROUND_START),"10001",0,true,false,true,100).accepted());
        assertFalse(b.apply(f(2,SECOND_START),"10001",0,true,false,true,100,false,false).accepted());
        var b2=new SourceJumpGaugeBridge();
        assertTrue(b2.apply(f(1,GROUND_START),"10001",0,true,false,true,100).accepted());
        var second=b2.apply(f(2,SECOND_START),"10001",0,true,false,true,80,false,true);
        assertTrue(second.accepted());
        assertEquals(15,second.admissionCost());
        assertTrue(b2.frame().consumerActive());
        assertFalse(b2.apply(f(3,SECOND_START),"10001",0,true,false,true,80,false,true).accepted());
        var low=new SourceJumpGaugeBridge();
        assertTrue(low.apply(f(1,GROUND_START),"10001",0,true,false,true,100).accepted());
        assertFalse(low.apply(f(2,SECOND_START),"10001",0,true,false,true,24.5f,false,true).accepted());
    }
    @Test void releasedFallCompatibilityStepDrainsZeroWhenHoverInputIsFalse(){
        var b=new BoostSystem();
        b.setBoostGauge(60.0f);
        b.tick(false,true,true,false);
        float beforeFall=b.getBoostGauge();
        assertTrue(b.isHovering());
        for(int tick=0;tick<10;tick++){
            b.tickCompatibilityTimers(false,false,true);
            for(int step=0;step<3;step++){
                b.advanceCompatibilityGaugeStep(false,true,false,null,true);
            }
        }
        assertEquals(beforeFall,b.getBoostGauge(),1.0e-5f);
    }
}
